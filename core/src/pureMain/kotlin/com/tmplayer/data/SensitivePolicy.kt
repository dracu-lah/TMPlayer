package com.tmplayer.data

/**
 * The account's own 18+ choice at Telegram (TDLib options, read only: this app never sets them).
 * [ignores] is `ignore_sensitive_content_restrictions`; [canIgnore] is
 * `can_ignore_sensitive_content_restrictions`, false when Telegram's account settings control it.
 */
data class AccountSensitive(val ignores: Boolean, val canIgnore: Boolean) {
    companion object {
        const val IGNORE_OPTION = "ignore_sensitive_content_restrictions"
        const val CAN_IGNORE_OPTION = "can_ignore_sensitive_content_restrictions"
        val BLURRED = AccountSensitive(ignores = false, canIgnore = false)
    }
}

/** The one place that decides whether an 18+ item is drawn as it is (LG6/LG7). */
object SensitivePolicy {

    /**
     * True when [item] is drawn unblurred: it is not 18+, or the app setting [showSetting] is on
     * AND the Telegram account allows it ([accountAllows], the `ignore_*` option). Otherwise it
     * stays blurred until a tap.
     */
    fun reveal(item: MediaItem, showSetting: Boolean, accountAllows: Boolean): Boolean =
        !item.sensitive || (showSetting && accountAllows)

    fun reveal(item: MediaItem, showSetting: Boolean, account: AccountSensitive): Boolean =
        reveal(item, showSetting, account.ignores)

    /** Whether the setting's row says Telegram's account controls it (en.json `show_sensitive_account`). */
    fun controlledByAccount(account: AccountSensitive): Boolean = !account.canIgnore
}
