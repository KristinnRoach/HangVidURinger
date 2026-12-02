package com.hangvidu.ringer.auth

import android.content.Context
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

object AppCheckInitializer {
    fun install(context: Context) {
        if (!FirebaseConfig.hasGoogleServicesAtBuild() || !FirebaseConfig.isConfigured(context)) {
            return
        }
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            PlayIntegrityAppCheckProviderFactory.getInstance()
        )
    }
}
