package no.carlheftye.tilbud

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

object PushNotifications {
    val topics = linkedMapOf("Tilbud" to "chcc_offers", "Nyheter" to "chcc_news", "Info" to "chcc_info")
    fun prefs(c: Context) = c.getSharedPreferences("chcc_push", Context.MODE_PRIVATE)
    fun allowed(c: Context) = NotificationManagerCompat.from(c).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    fun channels(c: Context) {
        val manager = c.getSystemService(NotificationManager::class.java)
        topics.forEach { (category, topic) -> manager.createNotificationChannel(NotificationChannel(topic, category, NotificationManager.IMPORTANCE_DEFAULT)) }
    }
    fun sync(c: Context) {
        val p = prefs(c)
        val enabled = p.getBoolean("enabled", false) && allowed(c)
        if (!enabled && !p.getBoolean("ever_enabled", false)) return
        val f = FirebaseMessaging.getInstance()
        if (enabled) { p.edit().putBoolean("ever_enabled", true).apply(); f.isAutoInitEnabled = true }
        topics.forEach { (category, topic) ->
            val task = if (enabled && p.getBoolean(category, false)) f.subscribeToTopic(topic) else f.unsubscribeFromTopic(topic)
            task.addOnFailureListener { android.util.Log.w("CHCC-Push", "Topic sync pending: $topic", it) }
        }
    }
    fun show(c: Context, category: String, title: String, body: String, id: String) {
        val p = prefs(c)
        val channel = topics[category] ?: return
        if (!allowed(c) || !p.getBoolean("enabled", false) || !p.getBoolean(category, false)) return
        channels(c)
        val intent = Intent(c, MainActivity::class.java).putExtra("category", category).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(c, id.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(c, channel).setSmallIcon(R.drawable.ic_chcc_notification)
            .setContentTitle(title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending).setAutoCancel(true).build()
        try { NotificationManagerCompat.from(c).notify(id.hashCode(), notification) } catch (_: SecurityException) { }
    }
}
class NotificationService : FirebaseMessagingService() {
    override fun onNewToken(token: String) { PushNotifications.sync(this) }
    override fun onMessageReceived(message: RemoteMessage) {
        val d = message.data
        PushNotifications.show(this, d["category"] ?: return, d["title"] ?: return, d["body"] ?: "", d["id"] ?: message.messageId ?: return)
    }
}
