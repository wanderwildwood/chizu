package com.wanderwildwood.chizu.voice

import android.media.AudioFormat
import android.os.Handler
import android.os.Looper
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * Atlas's own speech engine, for a phone that has none: it speaks the turn directions with a voice
 * from [Voices], on the phone, with no network.
 *
 * Only Atlas talks to it (the service is not exported); the directions player asks for it by the
 * app's package name. A voice is loaded when the first sentence is asked for and stays loaded
 * while the service lives. A sentence takes a moment to make, and the same ones come round again
 * ("Turn right"), so each made sentence is kept in the cache folder and played from there next time.
 */
class VoiceService : TextToSpeechService() {
    private var engine: OfflineTts? = null
    private var engineVoice: Voice? = null
    private var language = arrayOf("eng", "USA", "")

    @Volatile private var stopped = false

    // A loaded voice holds some 300 MB. It is let go after a quiet quarter of an hour and loaded
    // again when next asked for (a trip's start asks, with an empty sentence).
    private val main = Handler(Looper.getMainLooper())
    private val letGo = Runnable { release() }

    @Synchronized
    private fun release() {
        engine?.release()
        engine = null
        engineVoice = null
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val voice = Voices.find(this, lang, country) ?: return TextToSpeech.LANG_NOT_SUPPORTED
        return if (Voices.iso3Country(voice.locale) == country) TextToSpeech.LANG_COUNTRY_AVAILABLE
        else TextToSpeech.LANG_AVAILABLE
    }

    override fun onGetLanguage(): Array<String> = language

    // Android's own answer asks about each of the hundreds of languages it knows; the voices on the
    // phone are the whole answer. Android names a voice by its language tag, "en-US", or "en" when
    // only the language matches, so both are listed.
    override fun onGetVoices(): List<android.speech.tts.Voice> =
        Voices.onPhone(this).flatMap { listOf(it.locale.toLanguageTag(), it.locale.language) }.distinct().map {
            android.speech.tts.Voice(
                it, java.util.Locale.forLanguageTag(it), android.speech.tts.Voice.QUALITY_NORMAL,
                android.speech.tts.Voice.LATENCY_NORMAL, false, emptySet(),
            )
        }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val result = onIsLanguageAvailable(lang, country, variant)
        if (result >= TextToSpeech.LANG_AVAILABLE) language = arrayOf(lang ?: "", country ?: "", "")
        return result
    }

    override fun onStop() {
        stopped = true
    }

    override fun onDestroy() {
        main.removeCallbacks(letGo)
        release()
        super.onDestroy()
    }

    @Synchronized
    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        main.removeCallbacks(letGo)
        main.postDelayed(letGo, IDLE_MS)
        val voice = Voices.find(this, request.language, request.country)
        if (voice == null) {
            callback.error(TextToSpeech.ERROR_NOT_INSTALLED_YET)
            return
        }
        val text = request.charSequenceText?.toString()?.trim().orEmpty()
        val speed = (request.speechRate / 100f).coerceIn(0.5f, 2f)
        try {
            val kept = keptFile(voice, text, speed)
            if (text.isNotEmpty() && kept.isFile) {
                val bytes = kept.readBytes()
                callback.start(sampleRateOf(kept, voice), AudioFormat.ENCODING_PCM_16BIT, 1)
                write(callback, bytes)
                callback.done()
                kept.setLastModified(System.currentTimeMillis())
                return
            }

            val tts = engineFor(voice)
            val rate = tts.sampleRate()
            callback.start(rate, AudioFormat.ENCODING_PCM_16BIT, 1)
            if (text.isEmpty()) {
                callback.done()
                return
            }
            val began = System.currentTimeMillis()
            val all = ByteArrayOutputStream()
            // Writing a piece waits while it plays, so only the time to the first piece says how late a sentence starts.
            var firstAfter = -1L
            // An object, not a lambda: the library's native code looks the method up by its exact
            // name and types, invoke(float[]): Integer, which a compiled lambda does not carry.
            val each = object : Function1<FloatArray, Int> {
                override fun invoke(samples: FloatArray): Int {
                    if (stopped) return 0
                    if (firstAfter < 0) firstAfter = System.currentTimeMillis() - began
                    val bytes = pcm16(samples)
                    all.write(bytes, 0, bytes.size)
                    write(callback, bytes)
                    return if (stopped) 0 else 1
                }
            }
            tts.generateWithCallback(text = text, sid = 0, speed = speed, callback = each)
            if (stopped) return
            callback.done()
            Log.i(TAG, "made ${all.size() / 2 * 1000L / rate} ms of speech, the first sound after $firstAfter ms")
            keep(kept, rate, all.toByteArray())
        } catch (e: Throwable) {
            Log.e(TAG, "could not speak", e)
            callback.error(TextToSpeech.ERROR_SYNTHESIS)
        }
    }

    private fun engineFor(voice: Voice): OfflineTts {
        engine?.let { if (engineVoice === voice) return it }
        engine?.release()
        engine = null
        val folder = Voices.folder(this, voice)
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = (Voices.model(this, voice) ?: throw IllegalStateException("no model")).path,
                    tokens = File(folder, "tokens.txt").path,
                    dataDir = File(folder, "espeak-ng-data").path,
                ),
                numThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4),
                debug = false,
                provider = "cpu",
            ),
        )
        val began = System.currentTimeMillis()
        val made = OfflineTts(config = config)
        Log.i(TAG, "voice ${voice.id} loaded in ${System.currentTimeMillis() - began} ms")
        engine = made
        engineVoice = voice
        return made
    }

    private fun write(callback: SynthesisCallback, bytes: ByteArray) {
        val most = callback.maxBufferSize.coerceAtLeast(2) and 1.inv()
        var at = 0
        while (at < bytes.size && !stopped) {
            val n = minOf(most, bytes.size - at)
            if (callback.audioAvailable(bytes, at, n) != TextToSpeech.SUCCESS) return
            at += n
        }
    }

    private fun pcm16(samples: FloatArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = (samples[i] * 32767f).toInt().coerceIn(-32768, 32767)
            out[2 * i] = (v and 0xff).toByte()
            out[2 * i + 1] = ((v shr 8) and 0xff).toByte()
        }
        return out
    }

    // Made sentences: cache/voice/<voice>/<rate>-<sum of the words and speed>.pcm, the sound's rate in the name.

    private fun keptFolder(voice: Voice) = File(File(cacheDir, "voice"), voice.id)

    private fun keptFile(voice: Voice, text: String, speed: Float): File {
        val sum = MessageDigest.getInstance("SHA-256").digest("$speed|$text".toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)
        val folder = keptFolder(voice)
        return folder.listFiles { f -> f.name.endsWith("-$sum.pcm") }?.firstOrNull() ?: File(folder, "0-$sum.pcm")
    }

    private fun sampleRateOf(kept: File, voice: Voice): Int =
        kept.name.substringBefore('-').toIntOrNull()?.takeIf { it > 0 } ?: engineFor(voice).sampleRate()

    private fun keep(file: File, rate: Int, bytes: ByteArray) {
        try {
            val folder = file.parentFile ?: return
            folder.mkdirs()
            val named = File(folder, "$rate-" + file.name.substringAfter('-'))
            val part = File(folder, named.name + ".part")
            part.writeBytes(bytes)
            part.renameTo(named)
            // The oldest sentences go when the folder is over its size.
            val files = folder.listFiles { f -> f.name.endsWith(".pcm") }?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (f in files) {
                if (total <= KEPT_BYTES) break
                total -= f.length()
                f.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "sentence not kept", e)
        }
    }

    private companion object {
        const val TAG = "VoiceService"
        const val KEPT_BYTES = 24L * 1024 * 1024
        const val IDLE_MS = 15L * 60 * 1000
    }
}
