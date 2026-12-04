package com.wanderwildwood.chizu.voice

import android.content.Context
import java.io.File
import java.util.Locale

/**
 * The voices Atlas can speak directions with.
 *
 * A voice is not part of the app: it is fetched once, when voice directions are first switched on,
 * and kept in the app's own files, so the directions are spoken with no network afterwards. Each
 * voice is a Piper model in the package sherpa-onnx publishes (the model, its tokens and the
 * eSpeak NG data that turns words into sounds). Only voices whose recordings may be passed on
 * freely are listed; another language is one more line here.
 */
class Voice(
    /** Folder name inside the package and in the app's files. */
    @JvmField val id: String,
    @JvmField val locale: Locale,
    /** The speaker's name, shown as it is in every language. */
    @JvmField val speaker: String,
    @JvmField val model: String,
    @JvmField val url: String,
    @JvmField val sha256: String,
    @JvmField val bytes: Long,
)

object Voices {
    private const val FOLDER = "voice"

    @JvmField
    val ALL: List<Voice> = listOf(
        // Kristin: one LibriVox reader, public-domain recordings.
        Voice(
            id = "vits-piper-en_US-kristin-medium",
            locale = Locale.US,
            speaker = "Kristin",
            model = "en_US-kristin-medium.onnx",
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-kristin-medium.tar.bz2",
            sha256 = "c2206f572df2956c50b1ae3367eebce3853c663e890cba8048cd62b1e4dbe6c7",
            bytes = 67_259_230L,
        ),
    )

    @JvmStatic
    fun root(context: Context): File = File(context.filesDir, FOLDER)

    @JvmStatic
    fun folder(context: Context, voice: Voice): File = File(root(context), voice.id)

    /** A voice is on the phone when its folder is: the folder is only named so after a whole, checked unpack. */
    @JvmStatic
    fun isOnPhone(context: Context, voice: Voice): Boolean = File(folder(context, voice), voice.model).isFile

    @JvmStatic
    fun onPhone(context: Context): List<Voice> = ALL.filter { isOnPhone(context, it) }

    /** The voice Atlas offers a phone set to [locale]: its language's, or else the first. */
    @JvmStatic
    fun offered(locale: Locale): Voice =
        ALL.firstOrNull { it.locale.language == locale.language && it.locale.country == locale.country }
            ?: ALL.firstOrNull { it.locale.language == locale.language }
            ?: ALL.first()

    /** The voice on the phone for a language and country as a speech service is asked for them (three letters each). */
    @JvmStatic
    fun find(context: Context, iso3Language: String?, iso3Country: String?): Voice? {
        val sameLanguage = onPhone(context).filter { iso3(it.locale) == iso3Language }
        return sameLanguage.firstOrNull { iso3Country(it.locale) == iso3Country } ?: sameLanguage.firstOrNull()
    }

    @JvmStatic
    fun iso3(locale: Locale): String = try { locale.isO3Language } catch (e: Exception) { locale.language }

    @JvmStatic
    fun iso3Country(locale: Locale): String = try { locale.isO3Country } catch (e: Exception) { locale.country }

    @JvmStatic
    fun megabytes(voice: Voice): Int = ((voice.bytes + 500_000L) / 1_000_000L).toInt()

    @JvmStatic
    fun remove(context: Context, voice: Voice) {
        folder(context, voice).deleteRecursively()
        File(context.cacheDir, FOLDER).deleteRecursively()
    }
}
