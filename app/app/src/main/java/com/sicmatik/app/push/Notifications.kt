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
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reminders
import com.sicmatik.app.domain.Repeats
import com.sicmatik.app.ui.profile.ReportReason
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Turns the server's bare facts into text, in the phone's own language. */
object Notifications {
    private const val LOGS = "logs"
    private const val OVERTAKES = "overtakes"
    private const val RESULTS = "results"
    private const val REMINDERS = "reminders"
    private const val PETS = "pets"
    private const val GROUP = "group"
    private const val POKES = "pokes"
    private const val REPORTS = "reports"
    private const val ID = 1 // the tag tells notifications apart
    private const val ANSWER_MILLIS = 15_000L

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                LOGS to R.string.channel_logs, OVERTAKES to R.string.channel_overtakes, RESULTS to R.string.channel_results,
                REMINDERS to R.string.channel_reminders, PETS to R.string.channel_pets, POKES to R.string.channel_pokes,
                GROUP to R.string.channel_group,
            )
                .map { (id, name) -> NotificationChannel(id, context.getString(name), NotificationManager.IMPORTANCE_DEFAULT) },
        )
    }

    /** Every pet has a reminder of its own. */
    fun petTag(playerId: String) = "pet-$playerId"

    /** [zone] is the group's, and [shatToday] is about whoever owns this phone. */
    fun show(context: Context, data: Map<String, String>, zone: ZoneId, shatToday: Boolean = false, now: Long = System.currentTimeMillis()) {
        fun news(tag: String, title: String, text: String) = post(context, tag, GROUP, title, text, now)
        val by = data["by"].orEmpty()
        when (data["event"]) {
            "log" -> logged(context, data)
            "results" -> results(context, data)
            "reminder" -> reminder(context, data, zone, now)
            "pet" -> pet(context, data, now)
            "poke" -> post(
                context, tag = POKES, channel = POKES,
                title = context.getString(R.string.push_poked, data["name"].orEmpty()),
                text = context.getString(if (shatToday) R.string.push_poked_again else R.string.push_poked_text),
                at = now, silent = data["silent"] == "1", actions = logActions(context, POKES),
            )
            "joined" -> news(
                "joined-${data["player"]}", context.getString(R.string.push_joined, data["name"].orEmpty()), context.getString(R.string.push_joined_text),
            )
            "removed" -> news(
                "removed-${data["name"]}", context.getString(R.string.push_removed, data["name"].orEmpty()), context.getString(R.string.push_removed_text, by),
            )
            "report" -> {
                // Only for whoever looks after the app, so nobody else ever sees this channel.
                context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                    NotificationChannel(REPORTS, context.getString(R.string.channel_reports), NotificationManager.IMPORTANCE_DEFAULT),
                )
                post(
                    context, "report-$now", REPORTS, context.getString(R.string.push_report, data["name"].orEmpty()),
                    context.getString(ReportReason.of(data["reason"]).label), now,
                )
            }
            "expelled" -> news("expelled", context.getString(R.string.push_expelled), context.getString(R.string.push_expelled_text, by))
        }
    }

    fun remove(context: Context, logId: String) = NotificationManagerCompat.from(context).cancel(logId, ID)

    /** You are in the app now, so these have done their job. */
    fun clearReminders(context: Context) {
        for (shown in context.getSystemService(NotificationManager::class.java).activeNotifications) {
            if (shown.notification.channelId in listOf(REMINDERS, PETS, POKES)) shown.tag?.let { remove(context, it) }
        }
    }

    /** Takes the place of the notification whose button was used. */
    fun showLogged(context: Context, tag: String, player: Player, entry: LogEntry) = post(
        context, tag, channel = if (player.isPet) PETS else tag,
        title = context.getString(if (entry.type == LogType.Shit) R.string.did_shit else R.string.did_piss, player.name),
        text = "+" + context.resources.getQuantityString(R.plurals.points_short, entry.type.points, entry.type.points),
        at = entry.at, silent = true, timeout = ANSWER_MILLIS,
        actions = listOf(context.getString(R.string.undo) to NotificationActions.undo(context, tag, entry.id)),
    )

    /** Also in its place, when that would repeat another log. Nothing is logged without an answer. */
    fun askAgain(context: Context, tag: String, player: Player, earlier: Repeats.Earlier, loggedBy: String?) = post(
        context, tag, channel = if (player.isPet) PETS else tag,
        title = context.getString(R.string.repeat_title, context.resources.getQuantityString(R.plurals.minutes_long, earlier.minutes, earlier.minutes)),
        text = when {
            !player.isPet -> context.resources.getStringArray(if (earlier.log.type == LogType.Shit) R.array.repeat_shit else R.array.repeat_piss).random()
            loggedBy == null -> context.getString(R.string.repeat_pet_you)
            else -> context.getString(R.string.repeat_pet, loggedBy)
        },
        at = System.currentTimeMillis(), silent = true, timeout = ANSWER_MILLIS,
        actions = listOf(
            context.getString(R.string.log_it) to NotificationActions.log(context, tag, earlier.log.type, player.id, sure = true),
            context.getString(R.string.cancel) to NotificationActions.cancel(context, tag),
        ),
    )

    private fun logActions(context: Context, tag: String) = listOf(
        context.getString(R.string.i_shit) to NotificationActions.log(context, tag, LogType.Shit, null),
        context.getString(R.string.i_pissed) to NotificationActions.log(context, tag, LogType.Piss, null),
    )

    private fun reminder(context: Context, data: Map<String, String>, zone: ZoneId, now: Long) {
        val r = context.resources
        fun number(key: String) = data[key]?.toIntOrNull() ?: 0
        val (streak, gap, shits) = Triple(number("streak"), number("gap"), number("shits"))
        val rival = data["rival"].orEmpty()
        val hours = Reminders.hoursLeft(now, zone).let { r.getQuantityString(R.plurals.hours, it, it) }
        val points = r.getQuantityString(R.plurals.points_short, gap, gap)
        val (title, text) = when (data["kind"]) {
            "forgot" -> context.getString(R.string.remind_forgot) to listOfNotNull(
                context.getString(R.string.remind_forgot_text),
                r.getQuantityString(R.plurals.remind_streak_ends, streak, streak).takeIf { streak >= 2 },
            ).joinToString(" ")
            "streak" -> r.getQuantityString(R.plurals.remind_streak, streak, streak, hours) to context.getString(R.string.remind_streak_text)
            "empty" -> context.getString(R.string.remind_empty) to context.getString(R.string.remind_empty_text)
            "chase" -> context.getString(R.string.remind_week, hours) to
                context.getString(R.string.remind_chase, points, rival) + " " + r.getQuantityString(R.plurals.remind_chase_shits, shits, shits)
            "tied" -> context.getString(R.string.remind_week, hours) to context.getString(R.string.remind_tied, rival)
            "defend" -> context.getString(R.string.remind_week, hours) to context.getString(R.string.remind_defend, points, rival)
            else -> return
        }
        post(context, REMINDERS, REMINDERS, title, text, now, actions = logActions(context, REMINDERS))
    }

    private fun pet(context: Context, data: Map<String, String>, now: Long) {
        val name = data["name"].orEmpty()
        val player = data["player"] ?: return
        val at = data["at"]?.toLongOrNull() ?: return
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val yesterday = day != Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = if (yesterday) "${context.getString(R.string.yesterday)} ${clock(context, at)}" else clock(context, at)
        post(
            context, petTag(player), PETS,
            title = context.getString(R.string.remind_pet, name),
            text = context.getString(if (data["type"] == LogType.Shit.wire) R.string.remind_pet_shit else R.string.remind_pet_piss, time),
            at = now,
            actions = listOf(LogType.Shit to R.string.did_shit, LogType.Piss to R.string.did_piss)
                .map { (type, label) -> context.getString(label, name) to NotificationActions.log(context, petTag(player), type, player) },
        )
    }

    private fun clock(context: Context, at: Long): String = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        .withLocale(context.resources.configuration.locales[0])
        .format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))

    private fun logged(context: Context, data: Map<String, String>) {
        val type = LogType.of(data["type"].orEmpty())
        val at = data["at"]?.toLongOrNull() ?: return
        val time = clock(context, at)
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
    private fun post(
        context: Context, tag: String, channel: String, title: String, text: String, at: Long,
        silent: Boolean = false, timeout: Long = 0, actions: List<Pair<String, PendingIntent>> = emptyList(),
    ) {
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
                .setSilent(silent)
                .apply {
                    if (timeout > 0) setTimeoutAfter(timeout)
                    for ((label, action) in actions) addAction(0, label, action)
                }
                .build(),
        )
    }
}
