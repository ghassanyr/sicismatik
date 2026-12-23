package com.sicmatik.app.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.sicmatik.app.SicmatikApp
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

class PushService : FirebaseMessagingService() {
    private val repository get() = (application as SicmatikApp).repository

    override fun onNewToken(token: String) = repository.setPushToken(token)

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        // With the app open you already see it happen.
        val watching = repository.live.value && data["event"] == "log"
        if (data["show"] == "1" && !watching) Notifications.show(this, data)
        if (data["event"] == "gone") data["log"]?.let { Notifications.remove(this, it) }
        // Fetch the change itself, which also refreshes the widget. Android allows about 20 seconds here.
        runBlocking { withTimeoutOrNull(10_000) { repository.sync() } }
    }
}
