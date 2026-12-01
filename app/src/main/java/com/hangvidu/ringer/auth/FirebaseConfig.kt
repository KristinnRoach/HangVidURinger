package com.hangvidu.ringer.auth

import android.annotation.SuppressLint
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

    @SuppressLint("DiscouragedApi")
    fun getWebClientId(context: Context): String? {
        val resId = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName,
        )
        if (resId == 0) return null
        return try {
            context.getString(resId).trim().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }
}
