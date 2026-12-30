package com.wanderwildwood.chizu

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi

/**
 * Whether a Google Maps link pressed in another app opens in Atlas. Only Android's own settings can
 * say so, one address at a time; Atlas shows how it stands and opens that page.
 */
object TappedLinks {
    /** The addresses in the manifest that hold Google Maps links. */
    private val HOSTS = setOf("maps.app.goo.gl", "maps.google.com", "www.google.com", "google.com", "goo.gl")

    /** Before Android 12 there is no such page: Android asks at the first link instead. */
    @JvmStatic
    fun hasPage(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    @JvmStatic
    @RequiresApi(Build.VERSION_CODES.S)
    fun isOn(context: Context): Boolean = try {
        val state = context.getSystemService(DomainVerificationManager::class.java)
            ?.getDomainVerificationUserState(context.packageName)
        state != null && state.isLinkHandlingAllowed &&
            state.hostToStateMap.any { (host, how) -> host in HOSTS && how != DomainVerificationUserState.DOMAIN_STATE_NONE }
    } catch (_: Exception) {
        false
    }

    @JvmStatic
    @RequiresApi(Build.VERSION_CODES.S)
    fun openPage(context: Context) {
        val app = Uri.parse("package:${context.packageName}")
        try {
            context.startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, app))
        } catch (_: ActivityNotFoundException) {
            // A phone without that page has the same choice inside the app's own info page.
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
        }
    }
}
