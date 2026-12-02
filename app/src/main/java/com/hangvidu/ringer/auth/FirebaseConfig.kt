package com.hangvidu.ringer.auth

import android.content.Context
import com.google.firebase.FirebaseApp
import com.hangvidu.ringer.BuildConfig

object FirebaseConfig {
    fun hasGoogleServicesAtBuild(): Boolean = BuildConfig.HAS_GOOGLE_SERVICES

    fun isConfigured(context: Context): Boolean {
        val appContext = context.applicationContext
        if (FirebaseApp.getApps(appContext).isNotEmpty()) {
            return true
        }
        return try {
            FirebaseApp.initializeApp(appContext) != null
        } catch (_: Exception) {
            false
        }
    }
}
