package com.wanderwildwood.chizu.voice

import android.media.AudioAttributes
import android.media.MediaPlayer

/**
 * Plays a voice's sample before it is downloaded: a few seconds of the voice reading a sentence
 * in its language, an MP3 of some 100 KB streamed from the Piper project on Hugging Face. Nothing
 * is kept. One sample at a time; a second press, or leaving the page, stops it.
 */
object VoiceSample {
    interface Listener {
        fun onSampleState(voice: Voice, playing: Boolean, failed: Boolean)
    }

    private var player: MediaPlayer? = null
    private var playing: Voice? = null

    @JvmStatic
    fun playing(): Voice? = playing

    @JvmStatic
    fun play(voice: Voice, listener: Listener) {
        stop()
        if (voice.sample.isEmpty()) {
            listener.onSampleState(voice, playing = false, failed = true)
            return
        }
        val p = MediaPlayer()
        player = p
        playing = voice
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            p.setDataSource(voice.sample)
            p.setOnPreparedListener { it.start() }
            p.setOnCompletionListener {
                stop()
                listener.onSampleState(voice, playing = false, failed = false)
            }
            p.setOnErrorListener { _, _, _ ->
                stop()
                listener.onSampleState(voice, playing = false, failed = true)
                true
            }
            p.prepareAsync()
            listener.onSampleState(voice, playing = true, failed = false)
        } catch (e: Exception) {
            stop()
            listener.onSampleState(voice, playing = false, failed = true)
        }
    }

    @JvmStatic
    fun stop() {
        player?.let {
            try {
                it.reset()
            } catch (e: Exception) {
            }
            it.release()
        }
        player = null
        playing = null
    }
}
