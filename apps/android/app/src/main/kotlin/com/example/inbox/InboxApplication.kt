package com.example.inbox

import android.app.Application
import com.example.inbox.media.AttachmentCache
import com.example.inbox.push.LocalAlerts
import com.example.inbox.rules.Connectivity
import com.example.inbox.storage.DeviceCache

class InboxApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AttachmentCache.install(this)
        DeviceCache.install(this)
        Connectivity.install(this)
        LocalAlerts.install(this)
    }
}
