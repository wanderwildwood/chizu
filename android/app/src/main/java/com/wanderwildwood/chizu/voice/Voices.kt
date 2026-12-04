package com.wanderwildwood.chizu.voice

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.util.Locale

/**
 * The voices Atlas can speak directions with.
 *
 * A voice is not part of the app: it is fetched when it is chosen and kept in the app's own files,
 * so the directions are spoken with no network afterwards. Each voice is a Piper model in the
 * package sherpa-onnx publishes (the model, its tokens and the eSpeak NG data that turns words into
 * sounds). The list is assets/voices.json, made by android/voice-catalog/make-catalog.py: only
 * voices whose recordings anyone may pass on, in a language Atlas has spoken directions for.
 */
class Voice(
    /** The package's name; also the voice's folder in the app's files. */
    @JvmField val id: String,
    @JvmField val locale: Locale,
    /** The speaker's name, shown as it is in every language. */
    @JvmField val speaker: String,
    /** Piper's quality: x low, low, medium or high. */
    @JvmField val quality: String,
    @JvmField val url: String,
    @JvmField val sha256: String,
    @JvmField val bytes: Long,
    /** A few seconds of the voice, an MP3 on Hugging Face, to listen to before the download; may be empty. */
    @JvmField val sample: String,
    @JvmField val license: String,
)

object Voices {
    private const val FOLDER = "voice"
    private const val PREFS = "atlas.voice"
    private const val CHOSEN = "chosen." // + language, the voice id

    // An English voice is offered first to a phone in English: the voice chosen for Atlas (12-03).
    private const val FIRST_ENGLISH = "vits-piper-en_US-kristin-medium"

    @Volatile private var all: List<Voice>? = null

    @JvmStatic
    fun all(context: Context): List<Voice> {
        all?.let { return it }
        val text = context.applicationContext.assets.open("voices.json").use { it.readBytes().decodeToString() }
        val array = JSONArray(text)
        val list = (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Voice(
                id = o.getString("id"),
                locale = Locale.forLanguageTag(o.getString("lang")),
                speaker = o.getString("speaker"),
                quality = o.optString("quality"),
                url = o.getString("url"),
                sha256 = o.getString("sha256"),
                bytes = o.getLong("bytes"),
                sample = o.optString("sample"),
                license = o.optString("license"),
            )
        }
        all = list
        return list
    }

    @JvmStatic
    fun byId(context: Context, id: String?): Voice? = all(context).firstOrNull { it.id == id }

    @JvmStatic
    fun root(context: Context): File = File(context.filesDir, FOLDER)

    @JvmStatic
    fun folder(context: Context, voice: Voice): File = File(root(context), voice.id)

    /** The model file in a voice's folder (its name is not always the package's, e.g. ã in a name). */
    @JvmStatic
    fun model(context: Context, voice: Voice): File? =
        folder(context, voice).listFiles { f -> f.name.endsWith(".onnx") }?.firstOrNull()

    /** A voice is on the phone when its folder is: the folder is only named so after a whole, checked unpack. */
    @JvmStatic
    fun isOnPhone(context: Context, voice: Voice): Boolean =
        model(context, voice) != null && File(folder(context, voice), "tokens.txt").isFile

    /**
     * The voices on the phone. Android asks the speech service about every language it knows, some
     * hundreds of times in a row and on the app's main thread, so this looks at the folders once and
     * keeps the answer until a voice comes or goes ([forget]).
     */
    @Volatile private var onPhone: List<Voice>? = null

    @JvmStatic
    fun onPhone(context: Context): List<Voice> {
        onPhone?.let { return it }
        val list = all(context).filter { isOnPhone(context, it) }
        onPhone = list
        return list
    }

    /** Called when a voice is added or removed. */
    @JvmStatic
    fun forget() {
        onPhone = null
    }

    /** The voice Atlas offers first to a phone set to [locale]: one of its language and country, or else English. */
    @JvmStatic
    fun offered(context: Context, locale: Locale): Voice {
        val list = all(context)
        val sameLanguage = list.filter { it.locale.language == normal(locale.language) }
        val pick = sameLanguage.filter { it.locale.country == locale.country }.ifEmpty { sameLanguage }
        return pick.firstOrNull { it.id == FIRST_ENGLISH }
            ?: pick.firstOrNull { it.quality == "medium" }
            ?: pick.firstOrNull()
            ?: list.first { it.id == FIRST_ENGLISH }
    }

    /** The voice picked for a language when it is on the phone, else the first of that language on the phone. */
    @JvmStatic
    fun chosen(context: Context, language: String): Voice? {
        val here = onPhone(context).filter { it.locale.language == normal(language) }
        val id = prefs(context).getString(CHOSEN + normal(language), null)
        return here.firstOrNull { it.id == id } ?: here.firstOrNull()
    }

    @JvmStatic
    fun choose(context: Context, voice: Voice) {
        prefs(context).edit().putString(CHOSEN + voice.locale.language, voice.id).apply()
    }

    /**
     * The voice that speaks a language and country as a speech service is asked for them (three
     * letters each): the one picked for the language if it fits the country (or none was asked
     * for), else one on the phone of that country, else the picked one, else any of the language.
     */
    @JvmStatic
    fun find(context: Context, iso3Language: String?, iso3Country: String?): Voice? {
        val sameLanguage = onPhone(context).filter { iso3(it.locale) == iso3Language }
        if (sameLanguage.isEmpty()) return null
        val picked = chosen(context, sameLanguage.first().locale.language)
        if (picked != null && (iso3Country.isNullOrEmpty() || iso3Country(picked.locale) == iso3Country)) return picked
        return sameLanguage.firstOrNull { iso3Country(it.locale) == iso3Country } ?: picked ?: sameLanguage.first()
    }

    @JvmStatic
    fun iso3(locale: Locale): String = try { locale.isO3Language } catch (e: Exception) { locale.language }

    @JvmStatic
    fun iso3Country(locale: Locale): String = try { locale.isO3Country } catch (e: Exception) { locale.country }

    @JvmStatic
    fun megabytes(voice: Voice): Int = ((voice.bytes + 500_000L) / 1_000_000L).toInt()

    /** "Kristin, English (United States)" in the phone's language. */
    @JvmStatic
    fun name(voice: Voice): String = voice.speaker + ", " + voice.locale.getDisplayName(Locale.getDefault())

    @JvmStatic
    fun remove(context: Context, voice: Voice) {
        folder(context, voice).deleteRecursively()
        forget()
        File(File(context.cacheDir, FOLDER), voice.id).deleteRecursively()
    }

    // Old Java codes ("iw", "in") and Norwegian: the list says nb, a phone may say no.
    private fun normal(language: String): String = when (language) {
        "no" -> "nb"
        "iw" -> "he"
        "in" -> "id"
        else -> language
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
