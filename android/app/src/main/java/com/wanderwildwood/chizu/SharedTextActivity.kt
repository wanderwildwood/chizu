package com.wanderwildwood.chizu

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import app.organicmaps.SplashActivity
import java.util.UUID

/**
 * Where text shared to Atlas comes in, and a Google Maps link pressed in another app. Shows nothing: it hands the text on to Atlas and is gone.
 *
 * Android tells one share from the next by everything but the text. With Atlas opened by a share,
 * the next one would look the same, and Atlas would come forward without being given it. Each
 * share therefore goes on under an identifier of its own. SharedPlace reads it once the map is up.
 */
class SharedTextActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = if (intent?.action == Intent.ACTION_VIEW) intent.dataString else intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (text != null) {
            startActivity(
                Intent(this, SplashActivity::class.java)
                    .setAction(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .setIdentifier(UUID.randomUUID().toString())
                    .putExtra(Intent.EXTRA_TEXT, text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        finish()
    }
}
