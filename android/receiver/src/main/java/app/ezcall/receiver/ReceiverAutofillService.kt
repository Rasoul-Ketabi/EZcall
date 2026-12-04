@file:Suppress("DEPRECATION")

package app.ezcall.receiver

import android.app.Activity
import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import app.ezcall.android.PairKey
import java.util.UUID

internal data class RelayOtp(val code: String, val domain: String?)

internal fun relayOtp(message: ReceivedSms, now: Long): RelayOtp? {
    if (message.direction != "in" || message.date !in (now - 179_999)..(now + 30_000)) return null
    val last = message.body.lineSequence().filter(String::isNotBlank).lastOrNull()?.trim() ?: return null
    if (!last.startsWith("@")) return smsCode(message.body)?.let { RelayOtp(it, null) }
    val parts = last.split(Regex("""\s+"""))
    // A code for an embedded sign-in has two origins and requires Copy Code.
    if (parts.size != 2 || !parts[1].startsWith("#")) return null
    val host = parts[0].drop(1)
    val code = parts[1].drop(1)
    val dnsName = Regex("""(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\.)+[A-Za-z](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?""")
    if (host.length > 253 || !host.matches(dnsName) || !code.matches(Regex("[A-Za-z0-9]{4,10}")) ||
        code.none(Char::isDigit)) return null
    return RelayOtp(code, host.lowercase())
}

private data class OtpField(val id: AutofillId, val position: Int, val focused: Boolean, val webHost: String?)
private data class OtpTarget(val packageName: String, val ids: List<AutofillId>, val webHost: String?)

private fun AssistStructure.otpTarget(): OtpTarget? {
    val app = activityComponent?.packageName ?: return null
    for (index in 0 until windowNodeCount) {
        val fields = mutableListOf<OtpField>()
        val pending = ArrayDeque<Pair<AssistStructure.ViewNode, String?>>()
        pending.add(getWindowNodeAt(index).rootViewNode to null)
        while (pending.isNotEmpty()) {
            val (node, parentHost) = pending.removeLast()
            val host = node.webDomain?.lowercase() ?: parentHost
            val id = node.autofillId
            if (id != null && node.autofillType == View.AUTOFILL_TYPE_TEXT && node.isEnabled) {
                val hints = node.autofillHints.orEmpty()
                val single = "smsOTPCode" in hints || node.htmlInfo?.attributes?.any {
                    it.first.equals("autocomplete", ignoreCase = true) &&
                        it.second.trim().substringAfterLast(' ').equals("one-time-code", ignoreCase = true)
                } == true
                val position = if (single) 0 else hints.asSequence().mapNotNull { hint ->
                    if (hint.startsWith("smsOTPCode")) hint.removePrefix("smsOTPCode").toIntOrNull()?.takeIf { it in 1..8 }
                    else null
                }.firstOrNull()
                if (position != null) fields.add(OtpField(id, position, node.isFocused, host))
            }
            for (child in 0 until node.childCount) pending.add(node.getChildAt(child) to host)
        }
        val focused = fields.singleOrNull { it.focused } ?: continue
        if (focused.position == 0) return OtpTarget(app, listOf(focused.id), focused.webHost)
        val digits = fields.filter { it.position > 0 && it.webHost == focused.webHost }.sortedBy { it.position }
        if (digits.map { it.position } == (1..digits.size).toList()) {
            return OtpTarget(app, digits.map { it.id }, focused.webHost)
        }
    }
    return null
}

private fun Context.canFill(otp: RelayOtp, target: OtpTarget): Boolean {
    if (target.ids.size > 1 && otp.code.length != target.ids.size) return false
    val domain = otp.domain ?: return true
    if (Build.VERSION.SDK_INT < 31 || (target.webHost != null && target.webHost != domain)) return false
    val state = runCatching {
        getSystemService(DomainVerificationManager::class.java).getDomainVerificationUserState(target.packageName)
    }.getOrNull()
    // A view's claimed web domain alone does not establish who owns it.
    return state?.hostToStateMap?.get(domain) == DomainVerificationUserState.DOMAIN_STATE_VERIFIED
}

private fun Context.relayInbox(): ReceiverData? {
    if (!PairKey(this).exists()) return null
    return if (ReceiverService.current == null) ReceiverVault(this).load() else ReceiverState.data
}

private fun ReceiverData.eligibleOtp(message: ReceivedSms, now: Long): RelayOtp? {
    if (message.id in smsLocal.deleted || conversationKey(message.address, country) in smsLocal.blocked) return null
    return relayOtp(message, now)
}

private const val OTP_MESSAGE_ID = "app.ezcall.receiver.OTP_MESSAGE_ID"
private const val OTP_TARGET_APP = "app.ezcall.receiver.OTP_TARGET_APP"

class ReceiverAutofillService : AutofillService() {
    private val handler = Handler(Looper.getMainLooper())
    private var waiting: (() -> Unit)? = null
    private val endWait = Runnable { clearWait() }

    override fun onFillRequest(request: FillRequest, signal: CancellationSignal, callback: FillCallback) {
        clearWait()
        val target = request.fillContexts.lastOrNull()?.structure?.otpTarget()
        if (target == null || !PairKey(this).exists() || signal.isCanceled) {
            callback.onSuccess(null)
            return
        }
        val ready = response(request, target)
        if (ready != null || Build.VERSION.SDK_INT < 33) {
            callback.onSuccess(ready)
            return
        }
        val sender = request.delayedFillIntentSender
        if (sender == null) {
            callback.onSuccess(null)
            return
        }

        val listener: () -> Unit = listener@{
            if (signal.isCanceled) { clearWait(); return@listener }
            val delayed = response(request, target) ?: return@listener
            clearWait()
            runCatching {
                sender.sendIntent(this, 0, Intent().putExtra(EXTRA_FILL_RESPONSE, delayed), null, null)
            }
        }
        waiting = listener
        ReceiverState.listeners.add(listener)
        handler.postDelayed(endWait, 90_000)
        signal.setOnCancelListener { handler.post { if (waiting === listener) clearWait() } }
        callback.onSuccess(FillResponse.Builder().setFlags(FillResponse.FLAG_DELAY_FILL).build())
    }

    private fun response(request: FillRequest, target: OtpTarget): FillResponse? {
        val data = relayInbox() ?: return null
        val now = System.currentTimeMillis()
        val matches = data.messages.asSequence().takeWhile { it.date > now - 180_000 }.filter { sms ->
            data.eligibleOtp(sms, now)?.let { canFill(it, target) } == true
        }.take(3).toList()
        if (matches.isEmpty()) return null
        return FillResponse.Builder().apply {
            for ((index, sms) in matches.withIndex()) {
                val label = getString(R.string.r_sms_autofill_use, data.name(sms.address, getString(R.string.r_unknown)))
                val menu = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                    setTextViewText(android.R.id.text1, label)
                }
                val builder = Dataset.Builder(menu)
                val inline = if (Build.VERSION.SDK_INT >= 30) inlinePresentation(request, index, label) else null
                for (id in target.ids) {
                    if (Build.VERSION.SDK_INT >= 30 && inline != null) builder.setValue(id, null, menu, inline)
                    else builder.setValue(id, null)
                }
                val intent = Intent(this@ReceiverAutofillService, ReceiverOtpFillActivity::class.java).apply {
                    identifier = UUID.randomUUID().toString()
                    putExtra(OTP_MESSAGE_ID, sms.id)
                    putExtra(OTP_TARGET_APP, target.packageName)
                }
                val flags = PendingIntent.FLAG_ONE_SHOT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                builder.setAuthentication(PendingIntent.getActivity(this@ReceiverAutofillService, 0, intent, flags).intentSender)
                addDataset(builder.build())
            }
        }.build()
    }

    @androidx.annotation.RequiresApi(30)
    private fun inlinePresentation(request: FillRequest, index: Int, label: String): InlinePresentation? {
        val inline = request.inlineSuggestionsRequest ?: return null
        if (index >= inline.maxSuggestionCount) return null
        val spec = inline.inlinePresentationSpecs.getOrNull(index) ?: inline.inlinePresentationSpecs.lastOrNull() ?: return null
        if (UiVersions.INLINE_UI_VERSION_1 !in UiVersions.getVersions(spec.style)) return null
        val attribution = PendingIntent.getActivity(this, 0, Intent(this, ReceiverActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val content: UiVersions.Content = InlineSuggestionUi.newContentBuilder(attribution).setTitle(label).build()
        return InlinePresentation(content.slice, spec, false)
    }

    private fun clearWait() {
        waiting?.let(ReceiverState.listeners::remove)
        waiting = null
        handler.removeCallbacks(endWait)
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) = callback.onSuccess()

    override fun onDestroy() {
        clearWait()
        super.onDestroy()
    }
}

class ReceiverOtpFillActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val structure = intent.getParcelableExtra<AssistStructure>(AutofillManager.EXTRA_ASSIST_STRUCTURE)
        val target = structure?.otpTarget()
        val data = relayInbox()
        val message = data?.messages?.firstOrNull { it.id == intent.getStringExtra(OTP_MESSAGE_ID) }
        val otp = if (data != null && message != null) data.eligibleOtp(message, System.currentTimeMillis()) else null
        if (target != null && otp != null && target.packageName == intent.getStringExtra(OTP_TARGET_APP) &&
            canFill(otp, target)) {
            val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                setTextViewText(android.R.id.text1, getString(R.string.r_sms_autofill))
            }
            val result = Dataset.Builder(presentation).apply {
                for ((index, id) in target.ids.withIndex()) {
                    val text = if (target.ids.size == 1) otp.code else otp.code[index].toString()
                    setValue(id, AutofillValue.forText(text))
                }
            }.build()
            setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, result))
        }
        finish()
    }
}
