package com.tmplayer.data

import android.content.Context
import android.telephony.TelephonyManager
import java.util.Locale

/**
 * Where the device thinks it is, for when Telegram will not say.
 *
 * The SIM is asked before the network: a phone roaming abroad still holds the account
 * registered at home, which is the number being typed. The locale is the last resort and the
 * weakest of the three, since it says what language somebody reads rather than where they are.
 * None of them needs a permission, and none needs Telegram's country list: each answer is checked
 * against [DialCodes], so a blank or odd SIM value falls through to the next source.
 */
object DeviceCountry {
    fun code(context: Context): String {
        val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val locale = Locale.getDefault().country
        val candidates = listOf(telephony?.simCountryIso.orEmpty(), telephony?.networkCountryIso.orEmpty(), locale)
        return candidates.map { it.trim().uppercase(Locale.ROOT) }.firstOrNull { DialCodes.forIso(it) != null }
            ?: locale.uppercase(Locale.ROOT)
    }

    /**
     * Which way to support TMPlayer comes first here (see [SupportRegion]): India by the language's
     * region or the SIM's country, else Buy Me a Coffee. No permission, nothing sent anywhere.
     */
    fun supportOrder(context: Context): SupportRegion.Order {
        val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        return SupportRegion.order(Locale.getDefault().country, runCatching { telephony?.simCountryIso }.getOrNull())
    }
}
