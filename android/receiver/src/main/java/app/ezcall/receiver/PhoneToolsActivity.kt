package app.ezcall.receiver

import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.R as M
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.json.JSONArray
import org.json.JSONObject

internal class PhoneToolsActivity : AppCompatActivity() {
    private val state get() = ReceiverState
    private lateinit var content: LinearLayout
    private var rendered: List<Any?>? = null
    private var keypadEntryHandled = false
    private val keypadEntry get() = intent.getStringExtra(KEYPAD_CODE)
    private val busy get() = state.phoneToolsPending || state.networkPending

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        keypadEntryHandled = savedInstanceState?.getBoolean("keypadEntryHandled") == true
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = column().apply { setBackgroundColor(tone(M.attr.colorSurface)) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val side = dp(((resources.configuration.screenWidthDp - 600) / 2).coerceAtLeast(0))
            view.setPadding(bars.left + side, bars.top, bars.right + side, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        root.addView(MaterialToolbar(this).apply {
            setTitle(if (keypadEntry == null) R.string.ez_tools_title else R.string.ez_tools_ussd)
            setNavigationIcon(R.drawable.receiver_back)
            setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description)
            setNavigationOnClickListener { finish() }
        })
        content = column().apply { setPaddingRelative(dp(16), 0, dp(16), dp(24)) }
        root.addView(ScrollView(this).apply { addView(content); isFillViewport = true })
        setContentView(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("keypadEntryHandled", keypadEntryHandled)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        state.listeners.add(::render)
        render()
    }

    override fun onPostResume() {
        super.onPostResume()
        presentRingingCall()
    }

    override fun onStop() {
        state.listeners.remove(::render)
        super.onStop()
    }

    private fun render() {
        presentRingingCall()
        val status = state.phoneTools
        val signature = listOf(state.connected, state.senderStatusSeen, status?.toString(), state.phoneToolOutcome,
            state.carrierSession, state.carrierText, busy)
        if (signature == rendered) return
        rendered = signature
        content.removeAllViews()
        if (state.phoneToolsPending) note(getString(R.string.ez_tools_working), live = true)
        else state.phoneToolOutcome?.let { note(getString(outcome(it)), live = true) }
        if (!state.connected || status == null) {
            note(getString(when {
                !state.connected -> R.string.ez_tools_connect
                state.senderStatusSeen -> R.string.ez_tools_update
                else -> R.string.ez_tools_working
            }))
            return
        }
        val lines = status.optJSONArray("lines").objects()
        if (keypadEntry != null) {
            if (status.optBoolean("phone_allowed")) carrierSection(status, lines)
            else note(getString(R.string.ez_tools_phone_opt_in))
            return
        }
        heading(R.string.ez_tools_link)
        if (!status.optBoolean("radio_allowed")) note(getString(R.string.ez_tools_radios_opt_in))
        else {
            if (lines.isEmpty()) note(getString(R.string.ez_tools_no_sims))
            if (!status.optBoolean("radio_ready") && !state.phoneToolsPending) note(getString(R.string.ez_tools_radio_setup))
            for (line in lines) lineStatus(status, line)
            val dataSim = (status.opt("data_sim") as? Int)
            val dataLabel = lines.firstOrNull { it.optInt("id") == dataSim }?.optString("label")
            addRow(getString(R.string.ez_tools_data_sim), dataLabel ?: getString(R.string.ez_tools_unknown),
                if (status.optBoolean("can_data_sim")) { {
                    choose(R.string.ez_tools_data_sim, lines.map { it.optString("label") }) { index ->
                        val target = lines[index]
                        if (target.optInt("id") != dataSim) confirm(getString(R.string.ez_tools_data_sim),
                            "data_sim", JSONObject().put("sim", target.optInt("id")))
                    }
                } } else null)
            switchRow(R.string.ez_tools_bluetooth_tether, status.opt("bt_tether") as? Boolean, "bt_tether")
            switchRow(R.string.ez_tools_airplane, status.opt("airplane") as? Boolean, "airplane")
        }
        heading(R.string.ez_tools_handset)
        if (!status.optBoolean("phone_allowed")) {
            note(getString(R.string.ez_tools_phone_opt_in))
            return
        }
        if (status.optBoolean("find")) {
            val finding = status.optBoolean("finding")
            addRow(getString(if (finding) R.string.ez_tools_stop_find else R.string.ez_tools_find),
                getString(if (finding) R.string.ez_tools_finding else R.string.ez_tools_find_help)) {
                command("find", JSONObject().put("enabled", !finding))
            }
        }
        val modes = status.optJSONArray("ringer_modes").values().filterIsInstance<String>()
        addRow(getString(R.string.ez_tools_ringer), status.optString("ringer").takeIf(String::isNotBlank)?.let(::modeLabel)
            ?: getString(R.string.ez_tools_unknown), if (modes.isNotEmpty()) { {
            choose(R.string.ez_tools_ringer, modes.map(::modeLabel)) { index ->
                command("ringer", JSONObject().put("mode", modes[index]))
            }
        } } else null)
        carrierSection(status, lines)
    }

    private fun carrierSection(status: JSONObject, lines: List<JSONObject>) {
        val ussdLines = lines.filter { it.optBoolean("ussd") }
        val typed = keypadEntry?.let { normalizedCode(it, reply = false) }
        if (!keypadEntryHandled && !busy && typed != null && state.carrierSession == null) {
            val preferred = intent.getIntExtra(KEYPAD_SIM, -1)
            val line = ussdLines.firstOrNull { it.optInt("id") == preferred } ?: ussdLines.singleOrNull()
            if (line != null) {
                keypadEntryHandled = true
                content.post { if (!isFinishing && !busy && state.connected) sendCode(line, typed, line.optBoolean("menu")) }
            }
        }
        if (ussdLines.isEmpty()) note(getString(if (status.optBoolean("ussd_permission"))
            R.string.ez_tools_no_sims else R.string.ez_tools_permission))
        if (state.carrierSession == null && ussdLines.isNotEmpty()) {
            addRow(getString(R.string.ez_tools_ussd), getString(R.string.ez_tools_ussd_help)) {
                choose(R.string.ez_tools_sim, ussdLines.map { it.optString("label") }) { index ->
                    val line = ussdLines[index]
                    val sendCode: (Boolean) -> Unit = { interactive ->
                        enterCode(if (interactive) R.string.ez_tools_menu else R.string.ez_tools_one_shot,
                            initial = keypadEntry.orEmpty()) { code -> sendCode(line, code, interactive) }
                    }
                    if (line.optBoolean("menu")) choose(R.string.ez_tools_ussd,
                        listOf(getString(R.string.ez_tools_one_shot), getString(R.string.ez_tools_menu))) { sendCode(it == 1) }
                    else sendCode(false)
                }
            }
            if (ussdLines.none { it.optBoolean("menu") }) note(getString(R.string.ez_tools_menu_setup))
        }
        state.carrierText?.let { text ->
            heading(R.string.ez_tools_carrier_answer)
            note(text, selectable = true)
        }
        state.carrierSession?.let { session ->
            addRow(getString(R.string.ez_tools_reply), null) {
                enterCode(R.string.ez_tools_reply, reply = true) { text ->
                    command("ussd_reply", JSONObject().put("session", session).put("text", text))
                }
            }
            addRow(getString(R.string.ez_tools_cancel_menu), null) {
                command("ussd_cancel", JSONObject().put("session", session))
            }
        }
    }

    private fun sendCode(line: JSONObject, code: String, interactive: Boolean) {
        command("ussd_send", JSONObject().put("sim", line.optInt("id"))
            .put("text", code).put("interactive", interactive))
    }

    private fun lineStatus(status: JSONObject, line: JSONObject) {
        val id = line.optInt("id")
        val signal = (line.opt("signal") as? Int)?.takeIf { it in 0..4 }
            ?.let { getString(R.string.ez_tools_signal, it) } ?: getString(R.string.ez_tools_signal_unknown)
        val network = getString(networkLabel(line.optInt("network")))
        val maximum = (line.opt("maximum") as? Int)?.let { getString(R.string.ez_tools_maximum, it) }
        val data = getString(R.string.ez_tools_data_sim).takeIf { status.opt("data_sim") == id }
        val choices = line.optJSONArray("choices").values().filterIsInstance<Int>().filter { it in 2..5 }
        addRow(line.optString("label"), listOfNotNull(signal, network, maximum, data).joinToString("\n"),
            if (choices.size > 1) { {
                choose(R.string.ez_tools_network_type, choices.map { getString(R.string.ez_tools_generation, it) }) { index ->
                    if (choices[index] != line.optInt("maximum")) confirm(getString(R.string.ez_tools_network_type),
                        "network_type", JSONObject().put("sim", id).put("value", choices[index]))
                }
            } } else null)
    }

    private fun switchRow(title: Int, enabled: Boolean?, action: String) {
        if (enabled == null) return addRow(getString(title), getString(R.string.ez_tools_unknown), null)
        card {
            addView(LinearLayout(this@PhoneToolsActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                val control = MaterialSwitch(context).apply {
                    isChecked = enabled
                    isEnabled = !busy
                    minimumHeight = dp(48)
                    contentDescription = getString(title)
                    setOnClickListener {
                        isChecked = enabled
                        confirm(getString(title), action, JSONObject().put("enabled", !enabled))
                    }
                }
                addView(label(getString(title)).apply {
                    setTextAppearance(R.style.TextAppearance_ezcall_LabelLarge)
                    setTextColor(tone(M.attr.colorOnSurface))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setOnClickListener { if (control.isEnabled) control.performClick() }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(control, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) })
            })
        }
    }

    private fun confirm(title: String, action: String, args: JSONObject) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(
            if (action == "airplane" && args.optBoolean("enabled")) R.string.ez_tools_confirm_airplane
            else R.string.ez_tools_confirm_radio)
            .setNegativeButton(R.string.ez_cancel, null)
            .setPositiveButton(R.string.ez_continue) { _, _ -> command(action, args.put("confirmed", true)) }
            .show()
    }

    private fun command(action: String, args: JSONObject) {
        if (!busy) ReceiverService.current?.usePhoneTool(action, args)
    }

    private fun choose(title: Int, choices: List<String>, choose: (Int) -> Unit) {
        MaterialAlertDialogBuilder(this).setTitle(title).setItems(choices.toTypedArray()) { _, index -> choose(index) }
            .setNegativeButton(R.string.ez_cancel, null).show()
    }

    private fun enterCode(title: Int, reply: Boolean = false, initial: String = "", send: (String) -> Unit) {
        val field = TextInputLayout(this, null, M.attr.textInputOutlinedStyle).apply {
            hint = getString(if (reply) R.string.ez_tools_reply else R.string.ez_tools_ussd)
        }
        val input = TextInputEditText(field.context).apply {
            inputType = InputType.TYPE_CLASS_PHONE
            textDirection = View.TEXT_DIRECTION_LTR
            filters = arrayOf(InputFilter.LengthFilter(32))
            setSingleLine()
            isSaveEnabled = false
            setText(initial)
            setSelection(text?.length ?: 0)
        }
        field.addView(input)
        val dialog = MaterialAlertDialogBuilder(this).setTitle(title)
            .setMessage(if (reply) R.string.ez_tools_reply_help else R.string.ez_tools_send_help)
            .setView(column().apply { setPaddingRelative(dp(24), dp(8), dp(24), 0); addView(field) })
            .setNegativeButton(R.string.ez_cancel, null).setPositiveButton(R.string.ez_tools_send, null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = normalizedCode(input.text.toString(), reply)
            if (text == null) {
                field.error = getString(R.string.ez_tools_invalid)
            } else {
                send(text)
                dialog.dismiss()
            }
        }
    }

    private fun heading(title: Int) = content.addView(TextView(this).apply {
        setText(title)
        setTextAppearance(R.style.TextAppearance_ezcall_TitleMedium)
        setTextColor(tone(androidx.appcompat.R.attr.colorPrimary))
        setPaddingRelative(0, dp(20), 0, dp(8))
        isAccessibilityHeading = true
    })

    private fun note(text: String, live: Boolean = false, selectable: Boolean = false) =
        content.addView(label(text).apply {
            setPaddingRelative(0, dp(6), 0, dp(8))
            if (live) accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            if (selectable) {
                setTextIsSelectable(true)
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            }
        })

    private fun addRow(title: String, detail: String?, click: (() -> Unit)?) {
        card {
            if (click == null) addView(label(title).apply {
                setTextAppearance(R.style.TextAppearance_ezcall_LabelLarge)
                setTextColor(tone(M.attr.colorOnSurface))
            }) else addView(MaterialButton(context, null, M.attr.materialButtonOutlinedStyle).apply {
                text = title
                isAllCaps = false
                minimumHeight = dp(48)
                isEnabled = !busy
                setOnClickListener { click() }
            })
            if (!detail.isNullOrBlank()) addView(label(detail))
        }
    }

    private fun card(content: LinearLayout.() -> Unit) {
        this.content.addView(MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor(tone(M.attr.colorSurfaceContainerLow))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            addView(column().apply {
                setPaddingRelative(dp(16), dp(6), dp(16), dp(10))
                content()
            })
        })
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setTextAppearance(R.style.TextAppearance_ezcall_BodyMedium)
        setTextColor(tone(M.attr.colorOnSurfaceVariant))
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun tone(attr: Int) = MaterialColors.getColor(if (::content.isInitialized) content else window.decorView, attr)
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun JSONArray?.values() = if (this == null) emptyList() else (0 until minOf(length(), 8)).map { opt(it) }
    private fun JSONArray?.objects() = values().filterIsInstance<JSONObject>()

    private fun modeLabel(mode: String) = getString(when (mode) {
        "normal" -> R.string.ez_tools_normal
        "vibrate" -> R.string.ez_tools_vibrate
        "silent" -> R.string.ez_tools_silent
        else -> R.string.ez_tools_unknown
    })

    private fun networkLabel(type: Int) = when (type) {
        1, 2, 4, 7, 11, 16 -> R.string.ez_tools_2g
        3, 5, 6, 8, 9, 10, 12, 14, 15, 17 -> R.string.ez_tools_3g
        13, 19 -> R.string.ez_tools_4g
        20 -> R.string.ez_tools_5g
        18 -> R.string.ez_tools_iwlan
        else -> R.string.ez_tools_network_unknown
    }

    private fun outcome(value: String) = when (value) {
        "ok" -> R.string.ez_tools_done
        "unsupported" -> R.string.ez_tools_unsupported
        "invalid" -> R.string.ez_tools_invalid
        "busy" -> R.string.ez_tools_busy
        "expired", "different_screen" -> R.string.ez_tools_expired
        "carrier_failed" -> R.string.ez_tools_carrier_failed
        "carrier_unavailable" -> R.string.ez_tools_carrier_unavailable
        "menu_setup" -> R.string.ez_tools_menu_setup
        "alarm_muted" -> R.string.ez_tools_alarm_muted
        "alarm_dnd" -> R.string.ez_tools_alarm_dnd
        else -> R.string.ez_tools_unconfirmed
    }
    companion object {
        const val KEYPAD_CODE = "carrier_code"
        const val KEYPAD_SIM = "carrier_sim"
        private val code = Regex("[*#][0-9*#]{1,30}#")
        private val replyCode = Regex("[0-9*#]{1,32}")

        fun isCarrierCode(value: String): Boolean {
            val trimmed = value.trim()
            return trimmed.endsWith('#') && (trimmed.startsWith('*') || trimmed.startsWith('#'))
        }

        private fun normalizedCode(input: String, reply: Boolean): String? {
            val normalized = input.trim().map { char ->
                char.digitToIntOrNull()?.digitToChar() ?: char
            }.joinToString("")
            return normalized.takeIf((if (reply) replyCode else code)::matches)
        }
    }

}
