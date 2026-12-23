package com.sicmatik.app.push

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.sicmatik.app.MainActivity
import com.sicmatik.app.R
import com.sicmatik.app.domain.LogType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Turns the server's bare facts into text, in the phone's own language. */
object Notifications {
    private const val LOGS = "logs"
    private const val OVERTAKES = "overtakes"
    private const val RESULTS = "results"
    private const val ID = 1 // the tag tells notifications apart

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(LOGS to R.string.channel_logs, OVERTAKES to R.string.channel_overtakes, RESULTS to R.string.channel_results)
                .map { (id, name) -> NotificationChannel(id, context.getString(name), NotificationManager.IMPORTANCE_DEFAULT) },
        )
    }

    fun show(context: Context, data: Map<String, String>) {
        when (data["event"]) {
            "log" -> logged(context, data)
            "results" -> results(context, data)
        }
    }

    fun remove(context: Context, logId: String) = NotificationManagerCompat.from(context).cancel(logId, ID)

    private fun logged(context: Context, data: Map<String, String>) {
        val type = LogType.of(data["type"].orEmpty())
        val at = data["at"]?.toLongOrNull() ?: return
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
            .withLocale(context.resources.configuration.locales[0])
            .format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))
        val passed = data["overtaken"] == "1"
        post(
            context, tag = data["log"] ?: return, channel = if (passed) OVERTAKES else LOGS,
            title = context.getString(if (type == LogType.Shit) R.string.did_shit else R.string.did_piss, data["name"].orEmpty()),
            text = listOfNotNull(context.getString(R.string.push_passed).takeIf { passed }, time, "+${type.points}").joinToString(" · "),
            at = at,
        )
    }

    private fun results(context: Context, data: Map<String, String>) {
        val points = data["points"]?.toIntOrNull() ?: 0
        fun holder(key: String) = data[key].orEmpty().ifEmpty { "–" }
        post(
            context, tag = "results", channel = RESULTS,
            title = context.getString(R.string.push_winner, data["winner"].orEmpty()),
            text = context.getString(
                R.string.push_crowns, context.resources.getQuantityString(R.plurals.points_short, points, points), holder("shit"), holder("piss"),
            ),
            at = System.currentTimeMillis(),
        )
    }

    @SuppressLint("MissingPermission") // checked by areNotificationsEnabled
    private fun post(context: Context, tag: String, channel: String, title: String, text: String, at: Long) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            tag, ID,
            NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_poop_solid)
                .setColor(context.getColor(R.color.poop))
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setWhen(at)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build(),
        )
    }
}
