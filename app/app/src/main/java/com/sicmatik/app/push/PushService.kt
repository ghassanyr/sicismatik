package com.sicmatik.app.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.sicmatik.app.SicmatikApp
import com.sicmatik.app.domain.Reminders
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

class PushService : FirebaseMessagingService() {
    private val repository get() = (application as SicmatikApp).repository

    override fun onNewToken(token: String) = repository.setPushToken(token)

    override fun onMessageReceived(message: RemoteMessage) = runBlocking {
        val data = message.data
        val aboutLogs = data["event"] == "log"
        // With the app open you already see it happen.
        val watching = repository.live.value && aboutLogs
        if (data["show"] == "1" && aboutLogs && !watching) Notifications.show(this@PushService, data)
        if (data["event"] == "gone") data["log"]?.let { Notifications.remove(this@PushService, it) }
        // Fetch the change itself, which also refreshes the widget. Android allows about 20 seconds here.
        withTimeoutOrNull(10_000) { repository.sync() }

        val logs = repository.logs.value.values
        val now = System.currentTimeMillis()
        if (data["show"] == "1" && !aboutLogs && Reminders.stillTrue(data, logs, repository.me.value, now)) {
            Notifications.show(this@PushService, data, shatToday = Reminders.shatToday(logs, repository.me.value, now))
        }
        // Someone just took the dog out.
        if (aboutLogs && repository.players.value.any { it.id == data["player"] && it.isDog }) {
            Notifications.remove(this@PushService, Notifications.DOG)
        }
    }
}
