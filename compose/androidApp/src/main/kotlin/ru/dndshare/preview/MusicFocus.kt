package ru.dndshare.preview

import android.content.*
import android.media.*
import android.os.Build

/** One focus request is shared across the two channels during a crossfade. */
internal class MusicFocus(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val channels = mutableSetOf<AndroidChannel>()
    private var acquired = false
    private var registered = false
    val attributes: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { state ->
            if (state==AudioManager.AUDIOFOCUS_LOSS || state==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                state==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) interrupt()
        }.build()
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context?,intent: Intent?) {
            if (intent?.action==AudioManager.ACTION_AUDIO_BECOMING_NOISY) interrupt()
        }
    }

    private fun interrupt() {
        channels.toList().forEach { it.pause() }
    }

    fun acquire(channel: AndroidChannel): Boolean {
        if (channel in channels) return true
        if (!acquired) {
            if (audio?.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
            acquired=true
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT>=33) context.registerReceiver(unplugged,filter,Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(unplugged,filter)
            registered=true
        }
        channels.add(channel)
        return true
    }

    fun release(channel: AndroidChannel) {
        channels.remove(channel)
        if (channels.isNotEmpty()) return
        if (acquired) {
            acquired=false
            audio?.abandonAudioFocusRequest(request)
        }
        if (registered) {
            registered=false
            context.unregisterReceiver(unplugged)
        }
    }
}
