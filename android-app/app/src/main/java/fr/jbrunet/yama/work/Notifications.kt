package fr.jbrunet.yama.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.jbrunet.yama.MainActivity
import fr.jbrunet.yama.R
import fr.jbrunet.yama.domain.Place
import fr.jbrunet.yama.domain.WeatherAlertMatch
import fr.jbrunet.yama.domain.WeatherAlertRule
import fr.jbrunet.yama.domain.WeatherAlertType
import fr.jbrunet.yama.ui.amountRes
import fr.jbrunet.yama.ui.labelRes
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

object Notifications {
    private const val CHANNEL_RAIN = "rain"
    private const val CHANNEL_UPDATE = "update"
    private const val ID_RAIN = 1
    private const val ID_UPDATE = 2
    private const val ID_SUMMARY = 3
    private const val GROUP_ALERTS = "weather_alerts"
    const val EXTRA_RULE_ID = "alert_rule_id"
    const val EXTRA_PLACE_NAME = "alert_place_name"
    const val EXTRA_PLACE_LAT = "alert_place_lat"
    const val EXTRA_PLACE_LON = "alert_place_lon"
    const val EXTRA_PLACE_DETAIL = "alert_place_detail"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RAIN, context.getString(R.string.channel_rain), NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATE, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun canPostWeather(context: Context): Boolean = canPost(context) &&
        context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL_RAIN)
            ?.importance != NotificationManager.IMPORTANCE_NONE

    /** Cancels the displayed notification of a rule (disabled, deleted or edited rule). */
    fun cancelWeather(context: Context, ruleId: String) {
        NotificationManagerCompat.from(context).cancel(ruleId, ID_RAIN)
    }

    internal fun weather(context: Context, rule: WeatherAlertRule, place: Place, hit: WeatherAlertMatch, zone: ZoneId): Boolean {
        val locale = context.resources.configuration.locales[0]
        val value = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 }.format(hit.value)
        val amount = context.getString(rule.type.amountRes, value)
        val time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale).withZone(zone)
            .format(Instant.ofEpochSecond(hit.time))
        val textRes = when (rule.type) {
            WeatherAlertType.RAIN -> R.string.alert_notification_rain
            WeatherAlertType.GUSTS -> R.string.alert_notification_gusts
            WeatherAlertType.COLD -> R.string.alert_notification_cold
            WeatherAlertType.HEAT -> R.string.alert_notification_heat
        }
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .setData(Uri.parse("yama://alert/${rule.id}"))
            .putExtra(MainActivity.EXTRA_SCREEN, "alerts")
            .putExtra(EXTRA_RULE_ID, rule.id)
        // A saved place is selected on the home screen when the alert is opened.
        rule.place?.let {
            open.putExtra(EXTRA_PLACE_NAME, it.name)
                .putExtra(EXTRA_PLACE_LAT, it.latitude)
                .putExtra(EXTRA_PLACE_LON, it.longitude)
                .putExtra(EXTRA_PLACE_DETAIL, it.detail)
        }
        return post(
            context, CHANNEL_RAIN, ID_RAIN,
            context.getString(R.string.alert_notification_title, context.getString(rule.type.labelRes), place.name),
            context.getString(textRes, amount, time),
            tag = rule.id,
            openIntent = open,
            requestCode = rule.id.hashCode(),
            group = GROUP_ALERTS,
            dismissTag = rule.id,
            whenMillis = hit.time * 1000,
        )
    }

    /** Group summary shown when several rules fire in the same check. */
    fun weatherSummary(context: Context, count: Int) {
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .setData(Uri.parse("yama://alerts"))
            .putExtra(MainActivity.EXTRA_SCREEN, "alerts")
        post(
            context, CHANNEL_RAIN, ID_SUMMARY,
            context.getString(R.string.channel_rain),
            context.getString(R.string.alert_notification_summary, count),
            tag = "summary",
            openIntent = open,
            requestCode = ID_SUMMARY,
            group = GROUP_ALERTS,
            groupSummary = true,
        )
    }

    /** Test notification from the alerts screen, to check permission/channel setup. */
    fun test(context: Context): Boolean {
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .setData(Uri.parse("yama://alerts-test"))
            .putExtra(MainActivity.EXTRA_SCREEN, "alerts")
        return post(
            context, CHANNEL_RAIN, ID_SUMMARY,
            context.getString(R.string.alert_test_title),
            context.getString(R.string.alert_test_text),
            tag = "test",
            openIntent = open,
            requestCode = 42,
        )
    }

    fun update(context: Context, version: String) =
        post(
            context, CHANNEL_UPDATE, ID_UPDATE,
            context.getString(R.string.notification_update_title),
            context.getString(R.string.notification_update_text, version),
        )

    private fun canPost(context: Context): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    private fun post(
        context: Context,
        channel: String,
        id: Int,
        title: String,
        text: String,
        tag: String? = null,
        openIntent: Intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
        requestCode: Int = 0,
        group: String? = null,
        groupSummary: Boolean = false,
        dismissTag: String? = null,
        whenMillis: Long? = null,
    ): Boolean {
        if (!canPost(context)) return false
        val open = PendingIntent.getActivity(
            context, requestCode, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
        group?.let { builder.setGroup(it).setGroupSummary(groupSummary) }
        whenMillis?.let { builder.setWhen(it).setShowWhen(true) }
        dismissTag?.let { dismiss ->
            val dismissIntent = PendingIntent.getBroadcast(
                context, dismiss.hashCode(),
                Intent(context, DismissNotificationReceiver::class.java)
                    .setData(Uri.parse("yama://dismiss/$dismiss"))
                    .putExtra(DismissNotificationReceiver.EXTRA_TAG, dismiss)
                    .putExtra(DismissNotificationReceiver.EXTRA_ID, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, context.getString(R.string.alert_dismiss), dismissIntent)
        }
        NotificationManagerCompat.from(context).notify(tag, id, builder.build())
        return true
    }
}

/** "Dismiss" action of a weather alert notification. */
class DismissNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NotificationManagerCompat.from(context).cancel(
            intent.getStringExtra(EXTRA_TAG),
            intent.getIntExtra(EXTRA_ID, 1),
        )
    }

    companion object {
        const val EXTRA_TAG = "tag"
        const val EXTRA_ID = "id"
    }
}
