package com.example.inbox.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.inbox.MainActivity
import com.example.inbox.R
import com.example.inbox.api.Conversation
import com.example.inbox.api.Session
import com.example.inbox.localization.Strings
import com.example.inbox.rules.Conversations
import com.example.inbox.rules.LocalAlertRules

/**
 * Sound and a banner while the app is open, the way the web inbox does it.
 *
 * The inbox polls; when a poll brings a conversation that now needs a person
 * a notification is shown on the channel pushes use. It carries the
 * conversation id, so tapping it opens the thread through the same route a
 * push does. Nothing here needs a push service: it is the phone notifying
 * itself.
 */
object LocalAlerts {
    private var context: Context? = null
    private val rules = LocalAlertRules()

    fun install(context: Context) {
        this.context = context.applicationContext
    }

    fun reset() = rules.reset()

    fun observe(rows: List<Conversation>, session: Session, openConversationId: String?) {
        for (row in rules.observe(rows, session.userId, openConversationId)) notify(row, session)
    }

    private fun notify(row: Conversation, session: Session) {
        val context = context ?: return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val s = Strings.current
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(InboxMessagingService.CHANNEL, s.inbox.title, NotificationManager.IMPORTANCE_HIGH))
        val identifier = "inbox-${row.id}-${row.lastInboundAt ?: ""}"
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(NotificationRouter.EXTRA_PREFIX + "conversation_id", row.id)
            .putExtra(NotificationRouter.EXTRA_PREFIX + "client_id", session.clientId)
            .putExtra("notification_tap_id", identifier)
        val pending = PendingIntent.getActivity(context, identifier.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val body = row.preview.ifEmpty { s.list.noMessages }
        val notification = NotificationCompat.Builder(context, InboxMessagingService.CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(Conversations.name(row))
            .setSubText(session.branding.clientName.ifEmpty { null })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
            .build()
        // The id a push for this conversation uses, so the two replace each other instead of stacking.
        runCatching { manager.notify(row.id.hashCode(), notification) }
    }
}
