package com.tmplayer.ios

import com.tmplayer.data.TelegramLinks
import com.tmplayer.ui.browse.LinkRequests

/**
 * iOS opened the app with [address]. A Telegram link in it goes to the link flow, which the shell
 * picks up once signed in and unlocked, as Android's VIEW intent does (MainActivity); anything
 * else is ignored.
 */
fun openAppAddress(address: String) {
    TelegramLinks.fromAppAddress(address)?.let(LinkRequests::ask)
}
