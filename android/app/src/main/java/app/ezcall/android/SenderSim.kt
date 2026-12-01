package app.ezcall.android

import android.Manifest.permission
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

@SuppressLint("MissingPermission")
internal class SenderSim(context: Context) {
    private val preferences = context.getSharedPreferences("sender_sim", Context.MODE_PRIVATE)
    val configured = SimRoutes.subscriptionID(preferences.getInt("subscription", -1))
    private val subscriptions = if (context.hasPermission(permission.READ_PHONE_STATE)) runCatching {
        context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList.orEmpty()
    }.getOrDefault(emptyList()) else emptyList()

    private val telecom = context.getSystemService(TelecomManager::class.java)
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val systemSms = runCatching { SubscriptionManager.getDefaultSmsSubscriptionId() }
        .getOrNull()?.let(SimRoutes::subscriptionID)
    private val accounts = if (Build.VERSION.SDK_INT < 30 || subscriptions.isEmpty()) emptyMap() else runCatching {
        telecom.callCapablePhoneAccounts.mapNotNull { handle ->
            runCatching { telephony.getSubscriptionId(handle) }.getOrNull()
                ?.let(SimRoutes::subscriptionID)?.let { it to handle }
        }.toMap()
    }.getOrDefault(emptyMap())

    val routes = SimRoutes(
        subscriptions.sortedBy { it.simSlotIndex }.mapNotNull {
            val id = SimRoutes.subscriptionID(it.subscriptionId) ?: return@mapNotNull null
            val slot = it.simSlotIndex + 1
            val name = it.displayName?.toString().orEmpty().trim().take(48)
            val label = context.ezcallContext().getString(R.string.ez_sim_slot, slot)
            SimLine(id, if (name.isBlank() || name.equals(label, ignoreCase = true)) label else "$label · $name", id in accounts)
        },
        runCatching { telecom.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL) }.getOrNull()
            ?.let { account -> accounts.entries.firstOrNull { it.value == account }?.key },
        systemSms.takeIf { id -> subscriptions.any { it.subscriptionId == id } },
        configured
    )

    @Suppress("DEPRECATION")
    private fun modemCount() = if (Build.VERSION.SDK_INT >= 30) telephony.activeModemCount else telephony.phoneCount

    fun hasMultipleModems() = runCatching {
        (if (Build.VERSION.SDK_INT >= 30) telephony.supportedModemCount else modemCount()) > 1
    }.getOrDefault(false)

    fun setDefault(id: Int?) {
        preferences.edit().putInt("subscription", id ?: -1).apply()
    }

    fun callAccount(id: Int): PhoneAccountHandle? = accounts[id]

    fun resolve(request: Any?, calls: Boolean): Int? {
        val target = if (request == null) routes.default(calls) else requireNotNull(SimRoutes.subscriptionID(request))
        if (target != null) {
            require(routes.available(calls).any { it.id == target })
            return target
        }
        require(routes.available(calls).size <= 1)
        if (calls || subscriptions.isNotEmpty()) return null
        return systemSms.also {
            require(it != null || runCatching { modemCount() <= 1 }.getOrDefault(true))
        }
    }
}
