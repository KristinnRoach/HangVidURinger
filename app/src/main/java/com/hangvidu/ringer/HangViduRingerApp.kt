package com.hangvidu.ringer

import android.app.Application
import com.hangvidu.ringer.auth.AppCheckInitializer
import com.hangvidu.ringer.auth.TokenSyncManager
import com.hangvidu.ringer.call.CallNotificationChannels

class HangViduRingerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppCheckInitializer.install(this)
        CallNotificationChannels.ensureCreated(this)
        TokenSyncManager.loadPersistedState(this)
    }
}
