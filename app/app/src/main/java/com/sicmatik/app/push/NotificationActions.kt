package com.sicmatik.app.push

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sicmatik.app.SicmatikApp
import com.sicmatik.app.domain.LogType
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The buttons under a notification: log it, be sure about it, or take it back. */
class NotificationActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SicmatikApp
        val finished = goAsync()
        app.scope.launch {
            try {
                handle(app, intent)
                // Android may stop the app right after this, so get it saved and sent first.
                withTimeoutOrNull(8_000) { app.repository.sync() }
            } finally {
                finished.finish()
            }
        }
    }

    private suspend fun handle(app: SicmatikApp, intent: Intent) {
        val repository = app.repository
        repository.awaitReady()
        val tag = intent.getStringExtra(TAG) ?: return
        if (intent.getBooleanExtra(CANCEL, false)) {
            Notifications.remove(app, tag)
            return
        }
        val undo = intent.getStringExtra(UNDO)
        if (undo != null) {
            repository.change(undo) { it.copy(deleted = true) }
            Notifications.remove(app, tag)
            return
        }
        val crew = repository.crew.value ?: return
        val player = crew.members.find { it.id == (intent.getStringExtra(PLAYER) ?: crew.me) } ?: return
        val type = LogType.of(intent.getStringExtra(TYPE).orEmpty())
        val earlier = if (intent.getBooleanExtra(SURE, false)) null else repository.earlier(type, player)
        if (earlier != null) {
            Notifications.askAgain(app, tag, player, earlier, loggedBy = crew.find(earlier.log.byId)?.takeIf { it.id != crew.me }?.name)
            return
        }
        val entry = repository.add(type, player.id)
        Notifications.showLogged(app, tag, player, entry)
    }

    companion object {
        private const val TAG = "tag"
        private const val TYPE = "type"
        private const val PLAYER = "player"
        private const val UNDO = "undo"
        private const val SURE = "sure"
        private const val CANCEL = "cancel"

        /** For [playerId], or for whoever owns this phone. It asks before logging a repeat, unless you are [sure]. */
        fun log(context: Context, tag: String, type: LogType, playerId: String?, sure: Boolean = false): PendingIntent =
            pending(context, "log/$tag/${type.wire}" + if (sure) "/sure" else "") {
                putExtra(TAG, tag).putExtra(TYPE, type.wire).putExtra(PLAYER, playerId).putExtra(SURE, sure)
            }

        fun cancel(context: Context, tag: String): PendingIntent = pending(context, "cancel/$tag") { putExtra(TAG, tag).putExtra(CANCEL, true) }

        fun undo(context: Context, tag: String, logId: String): PendingIntent =
            pending(context, "undo/$tag") { putExtra(TAG, tag).putExtra(UNDO, logId) }

        /** Android tells these apart by the action, not by the extras. */
        private fun pending(context: Context, action: String, extras: Intent.() -> Unit) = PendingIntent.getBroadcast(
            context, 0, Intent(context, NotificationActions::class.java).setAction(action).apply(extras),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
