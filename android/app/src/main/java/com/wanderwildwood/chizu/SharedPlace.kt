package com.wanderwildwood.chizu

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import app.organicmaps.MwmActivity
import app.organicmaps.R
import app.organicmaps.intent.Factory
import app.organicmaps.intent.IntentProcessor
import com.wanderwildwood.chizu.ui.DarkAlertDialogBuilder
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * A place shared to Atlas as text: a Google Maps link, a geo: link, or an address in words.
 *
 * Everything the text itself says is read on the phone. A short Google link says nothing by itself:
 * Atlas asks before it looks the first one up. The lookup is one request to Google's short-link
 * server, whose answer is the long link; the long link is read on the phone and never opened.
 */
class SharedPlace : IntentProcessor {
    override fun process(intent: Intent, activity: MwmActivity): Boolean {
        if (intent.action != Intent.ACTION_SEND || intent.hasExtra(Intent.EXTRA_STREAM)) return false
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return false
        show(activity, MapsLink.read(text))
        return true
    }

    private fun show(activity: MwmActivity, found: MapsLink.Found?) {
        if (found is MapsLink.Short) return lookUp(activity, found.url)
        val link = found?.let(MapsLink::atlasLink) ?: return say(activity, R.string.shared_place_none)
        if (!Factory.UrlProcessor().process(Intent(Intent.ACTION_VIEW, Uri.parse(link)), activity))
            say(activity, R.string.shared_place_none)
    }

    private fun lookUp(activity: MwmActivity, url: String) {
        if (isOn(activity)) return fetch(activity, url)
        DarkAlertDialogBuilder(activity, R.style.MwmTheme_M3_AlertDialog)
            .setTitle(R.string.google_links_ask_title)
            .setMessage(R.string.google_links_ask_body)
            .setPositiveButton(R.string.google_links_use) { _, _ ->
                setOn(activity, true)
                fetch(activity, url)
            }
            .setNegativeButton(R.string.online_address_not_now, null)
            .show()
    }

    private fun fetch(activity: MwmActivity, url: String) {
        Thread {
            var answered = true
            val found = try {
                longLink(url)?.let(MapsLink::readWeb)
            } catch (e: IOException) {
                answered = false
                null
            }
            Handler(Looper.getMainLooper()).post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                when {
                    !answered -> say(activity, R.string.google_links_failed)
                    // A short link that leads to another is not followed round.
                    found is MapsLink.Short -> say(activity, R.string.shared_place_none)
                    else -> show(activity, found)
                }
            }
        }.start()
    }

    /** Where the short link leads, from the answer's Location line; null when it leads nowhere. */
    private fun longLink(url: String): String? =
        client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { answer ->
            if (answer.code >= 500) throw IOException("HTTP ${answer.code}")
            answer.header("Location")
        }

    private fun say(activity: MwmActivity, words: Int) {
        DarkAlertDialogBuilder(activity, R.style.MwmTheme_M3_AlertDialog)
            .setMessage(words)
            .setPositiveButton(R.string.close, null)
            .show()
    }

    companion object {
        private const val PREFS = "atlas.online"
        private const val KEY_ON = "google.links.on"
        private const val USER_AGENT = "Atlas (com.wanderwildwood.chizu; https://github.com/wanderwildwood/chizu)"

        private val client by lazy {
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
        }

        private fun prefs(context: Context) =
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        @JvmStatic
        fun isOn(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false)

        @JvmStatic
        fun setOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ON, on).apply()
    }
}
