package com.tmplayer.ui.about

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ProfileUnlock
import com.tmplayer.data.SupportReminder
import com.tmplayer.ui.sponsor.kidsLockReading

/**
 * Whether About may show its support group: the build asks for support, the kids lock is off and
 * the profile has no PIN. A lock or PIN not read yet counts as on, so nothing that pays shows
 * before it is known ([pinProfile] null is unread).
 */
fun supportGroupShown(enabled: Boolean, allowed: Set<Long>?, lockLoaded: Boolean, pinProfile: Boolean?): Boolean =
    enabled && !kidsLockReading(allowed, lockLoaded) && pinProfile == false

/** [supportGroupShown] for this screen, kept in step with the stored lock and the profile. */
@Composable
fun rememberSupportGroupShown(): Boolean {
    val allowed by ChatGate.allowed.collectAsState()
    val loaded by ChatGate.loaded.collectAsState()
    val pin by remember { ProfileUnlock.activeHasPin() }.collectAsState(initial = null)
    return supportGroupShown(SupportReminder.enabled, allowed, loaded, pin)
}
