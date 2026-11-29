package com.example.data.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val APP_CHECK_TAG = "VidoraAppCheck"

/**
 * Configures Firebase App Check before any Firebase AI Logic or Firestore call.
 * Must be invoked as the first step inside MainActivity.onCreate() right after super.onCreate().
 */
fun configureAppCheck(context: Context, intent: Intent? = null) {
    val firebaseApp = FirebaseApp.initializeApp(context) ?: FirebaseApp.getInstance()
    val appCheck = FirebaseAppCheck.getInstance(firebaseApp)

    if (BuildConfig.DEBUG) {
        val debugToken = intent?.getStringExtra("FIREBASE_APPCHECK_DEBUG_TOKEN")
        if (!debugToken.isNullOrBlank()) {
            val persistenceKey = firebaseApp.persistenceKey
            val prefs = context.getSharedPreferences(
                "com.google.firebase.appcheck.debug.store.$persistenceKey",
                Context.MODE_PRIVATE,
            )
            // Synchronous commit() is required so the secret is flushed before installing the factory.
            prefs.edit()
                .putString("com.google.firebase.appcheck.debug.DEBUG_SECRET", debugToken)
                .commit()
        }
        appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    } else {
        val resId = context.resources.getIdentifier("recaptcha_site_key", "string", context.packageName)
        if (resId != 0) {
            val siteKey = context.getString(resId)
            if (siteKey.isNotBlank()) {
                appCheck.installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey),
                )
            } else {
                Log.w(APP_CHECK_TAG, "recaptcha_site_key resource is blank; skipping App Check release factory")
            }
        } else {
            Log.w(APP_CHECK_TAG, "recaptcha_site_key resource not found; skipping App Check release factory")
        }
    }
}
