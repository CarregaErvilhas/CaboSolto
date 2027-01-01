package com.ocarroeletrico.cabosolto

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import android.provider.Settings.EXTRA_CHANNEL_ID
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import com.ocarroeletrico.core.Alert
import com.ocarroeletrico.core.answerLinks
import com.ocarroeletrico.core.linksFor

object Alerts {
    const val CHANNEL_ALERTS = "alerts"
    const val CHANNEL_TRIP = "trip"
    private const val CHANNEL_UPDATES = "updates"
    private const val EXTRA_TAG = "tag"
    private const val ALERT_ID = 2
    private const val UPDATE_ID = 4

    fun createChannels(base: Context) {
        val context = Lang.wrap(base)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(listOf(
            // Silent from the start. After this only the person can change it, in Android's settings.
            NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(CHANNEL_TRIP, context.getString(R.string.channel_trip), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
            NotificationChannel(CHANNEL_UPDATES, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_LOW),
        ))
    }

    fun english(context: Context) = Lang.wrap(context).getString(R.string.lang) != "pt"

    fun allowed(context: Context): Boolean {
        val manager = NotificationManagerCompat.from(context)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ALERTS)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun soundSettings(context: Context): Intent = Intent(ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(EXTRA_CHANNEL_ID, CHANNEL_ALERTS)

    fun open(url: String) = Intent(Intent.ACTION_VIEW, url.toUri())

    fun navigate(lat: Double, lon: Double, name: String) =
        Intent(Intent.ACTION_VIEW, "geo:$lat,$lon?q=$lat,$lon(${Uri.encode(name)})".toUri())

    fun show(base: Context, alert: Alert) {
        val context = Lang.wrap(base)
        val p = alert.place
        val title = p.title(context)
        val text = "${alert.where(context)}. ${p.wants(context, alert.others)}"
        val now = System.currentTimeMillis()
        context.app.store.add(Given(p.id, title, (listOf(p.wants(context, alert.others)) + p.questions(context)).joinToString("\n"), p.photo, p.asks.map { it.id }, p.lat, p.lon, now))

        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return

        val links = linksFor(p.id, english(context))
        val b = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_bolt)
            .setColor(context.getColor(R.color.accent))
            .setContentTitle(title)
            .setContentText(text)
            .setWhen(now)
            .setAutoCancel(true)
            .setContentIntent(activity(context, open(links.page)))
        if (p.photo) b.addAction(0, context.getString(R.string.send_photo), activity(context, SendActivity.intent(context, p.id)))
        // Android shows three buttons at most: one for the first question. The app has them all.
        answerLinks(p.asks.map { it.id }, english(context)).firstOrNull()?.let { b.addAction(0, context.getString(R.string.answer), activity(context, open(it))) }
        b.addAction(0, context.getString(R.string.navigate), activity(context, navigate(p.lat, p.lon, title)))
        if (context.app.store.settings.value.car) forCar(context, b, p.id, title, text, now)
        else b.setStyle(NotificationCompat.BigTextStyle().bigText((listOf(text) + p.questions(context)).joinToString("\n")))
        NotificationManagerCompat.from(context).notify(p.id, ALERT_ID, b.build())
    }

    // Installed from outside the Play Store, Android Auto only shows this app's alerts if
    // they are messages, which must offer a reply and "mark as read". Both just mean "seen".
    private fun forCar(context: Context, b: NotificationCompat.Builder, id: String, title: String, text: String, now: Long) {
        val mascot = BitmapFactory.decodeResource(context.resources, R.drawable.mascot)
        val sender = Person.Builder().setName(title).setKey(id)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher)).build()
        val me = Person.Builder().setName(context.getString(R.string.you)).build()
        fun seen(mutable: Int, action: String) = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, SeenReceiver::class.java).setAction(action).setData("cabosolto:$id".toUri()).putExtra(EXTRA_TAG, id),
            PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )
        b.setLargeIcon(mascot)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setStyle(NotificationCompat.MessagingStyle(me).addMessage(text, now, sender))
            .addInvisibleAction(
                NotificationCompat.Action.Builder(R.drawable.ic_bolt, context.getString(R.string.reply), seen(mutableFlag, "reply"))
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                    .setShowsUserInterface(false)
                    .addRemoteInput(RemoteInput.Builder("reply").setLabel(context.getString(R.string.reply)).build())
                    .build())
            .addInvisibleAction(
                NotificationCompat.Action.Builder(R.drawable.ic_bolt, context.getString(R.string.mark_seen), seen(PendingIntent.FLAG_IMMUTABLE, "seen"))
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                    .setShowsUserInterface(false)
                    .build())
    }

    private val mutableFlag = if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0

    private fun activity(context: Context, intent: Intent) = PendingIntent.getActivity(
        context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** For who keeps "always" on and hardly opens the app. Not a message, so it stays out of the car's screen. False when it can't be shown. */
    fun announce(base: Context, version: String): Boolean {
        val context = Lang.wrap(base)
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(CHANNEL_UPDATES)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        return try {
            manager.notify(UPDATE_ID, NotificationCompat.Builder(context, CHANNEL_UPDATES)
                .setSmallIcon(R.drawable.ic_bolt)
                .setColor(context.getColor(R.color.accent))
                .setContentTitle(context.getString(R.string.update_title, version))
                .setContentText(context.getString(R.string.update_open))
                .setGroup("update")
                .setAutoCancel(true)
                .setContentIntent(activity(context, Intent(context, MainActivity::class.java)))
                .build())
            true
        } catch (_: SecurityException) {
            false // Notifications were turned off in the meantime.
        }
    }

    /** The person has answered, so the notification has nothing left to say. */
    fun hush(context: Context) = NotificationManagerCompat.from(context).cancel(UPDATE_ID)

    fun cancel(context: Context, intent: Intent) {
        intent.getStringExtra(EXTRA_TAG)?.let { NotificationManagerCompat.from(context).cancel(it, ALERT_ID) }
    }
}

/** "Seen", from the car. The alert stays in the app's list. */
class SeenReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Alerts.cancel(context, intent)
}
