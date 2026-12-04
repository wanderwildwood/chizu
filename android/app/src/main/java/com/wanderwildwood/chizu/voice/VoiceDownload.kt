package com.wanderwildwood.chizu.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.organicmaps.sdk.sound.TtsPlayer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Fetches a voice: one request for the package, nothing about the phone or the person in it.
 *
 * The package is checked against the sum written in [Voices] before any of it is unpacked, and is
 * unpacked beside its final place and renamed last, so a voice is either whole on the phone or not
 * there. One voice at a time; the work goes on when the settings page is left, and stops with the app.
 */
object VoiceDownload {
    interface Listener {
        /** [percent] from 0 to 100 while the package comes in, -1 while it is checked and unpacked. */
        fun onProgress(voice: Voice, percent: Int)
        fun onDone(voice: Voice, ok: Boolean)
    }

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var running: Voice? = null
    @Volatile private var cancelled = false
    @Volatile private var percent = 0
    @Volatile private var failed: Voice? = null
    private val listeners = LinkedHashSet<Listener>()

    @JvmStatic
    fun running(): Voice? = running

    @JvmStatic
    fun percent(): Int = percent

    /** The last voice whose download did not finish, until another starts. */
    @JvmStatic
    fun failed(): Voice? = failed

    /** The pages that show the progress add themselves while they are on the screen. Called on the main thread. */
    @JvmStatic
    fun listen(l: Listener) {
        listeners.add(l)
    }

    @JvmStatic
    fun unlisten(l: Listener) {
        listeners.remove(l)
    }

    @JvmStatic
    fun cancel() {
        cancelled = true
    }

    @JvmStatic
    fun start(context: Context, voice: Voice) {
        if (running != null) return
        running = voice
        failed = null
        cancelled = false
        percent = 0
        val app = context.applicationContext
        Thread({
            val ok = try {
                fetch(app, voice)
            } catch (e: Exception) {
                false
            }
            main.post {
                running = null
                if (ok) {
                    // A voice just fetched is the one wanted: it speaks its language from now on,
                    // and voice instructions are switched on in that language.
                    Voices.choose(app, voice)
                    TtsPlayer.INSTANCE.reload(voice.locale)
                } else if (!cancelled) {
                    failed = voice
                }
                listeners.toList().forEach { it.onDone(voice, ok) }
            }
        }, "voice-download").start()
    }

    private fun report(voice: Voice, value: Int) {
        if (value == percent) return
        percent = value
        main.post { listeners.toList().forEach { it.onProgress(voice, value) } }
    }

    private fun fetch(context: Context, voice: Voice): Boolean {
        val root = Voices.root(context)
        root.mkdirs()
        val pack = File(root, voice.id + ".download")
        val part = File(root, voice.id + ".part")
        try {
            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
            val digest = MessageDigest.getInstance("SHA-256")
            client.newCall(Request.Builder().url(voice.url).build()).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) return false
                var got = 0L
                val buffer = ByteArray(64 * 1024)
                body.byteStream().use { input ->
                    pack.outputStream().use { output ->
                        while (true) {
                            if (cancelled) return false
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            got += n
                            report(voice, (got * 100 / voice.bytes).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
            val sum = digest.digest().joinToString("") { "%02x".format(it) }
            if (sum != voice.sha256) return false

            report(voice, -1)
            part.deleteRecursively()
            part.mkdirs()
            val prefix = voice.id + "/"
            val home = part.canonicalPath + File.separator
            TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(pack.inputStream()))).use { tar ->
                while (true) {
                    if (cancelled) return false
                    val entry = tar.nextEntry ?: break
                    val name = entry.name.removePrefix("./").removePrefix(prefix)
                    if (name.isEmpty()) continue
                    val out = File(part, name)
                    // Nothing in the package may land outside the voice's own folder.
                    if (!out.canonicalPath.startsWith(home)) return false
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else if (entry.isFile) {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { tar.copyTo(it) }
                    }
                }
            }
            if (part.listFiles { f -> f.name.endsWith(".onnx") }.isNullOrEmpty() || !File(part, "tokens.txt").isFile) return false
            val folder = Voices.folder(context, voice)
            folder.deleteRecursively()
            val moved = part.renameTo(folder)
            Voices.forget()
            return moved
        } finally {
            pack.delete()
            part.deleteRecursively()
        }
    }
}
