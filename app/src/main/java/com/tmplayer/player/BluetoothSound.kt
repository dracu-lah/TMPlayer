package com.tmplayer.player

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

/** Whether sound can go out over Bluetooth now. When Android does not say, the answer is yes: the long buffer. */
internal fun bluetoothSound(context: Context): Boolean = runCatching {
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
    }
}.getOrDefault(true)
