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
        repository.awaitReady()
        val crewZone = repository.crew.value?.group?.zone ?: return@runBlocking // signed out: this is about someone who isn't here
        val aboutLogs = data["event"] == "log"
        // With the app open you already see it happen.
        val watching = repository.live.value && aboutLogs
        if (data["show"] == "1" && aboutLogs && !watching) Notifications.show(this@PushService, data, crewZone)
        if (data["event"] == "gone") data["log"]?.let { Notifications.remove(this@PushService, it) }
        // Fetch the change itself, which also refreshes the widget. Android allows about 20 seconds here.
        withTimeoutOrNull(10_000) { repository.sync() }

        val logs = repository.logs.value.values
        val crew = repository.crew.value ?: return@runBlocking
        val now = System.currentTimeMillis()
        val (mine, zone) = crew.mine(logs) to crew.group.zone
        if (data["show"] == "1" && !aboutLogs && Reminders.stillTrue(data, logs, mine, zone, now)) {
            Notifications.show(this@PushService, data, zone, shatToday = Reminders.shatToday(mine, zone, now))
        }
        // Someone just took that pet out.
        if (aboutLogs) data["player"]?.let { Notifications.remove(this@PushService, Notifications.petTag(it)) }
    }
}
