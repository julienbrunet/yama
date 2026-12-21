package fr.jbrunet.yama.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import fr.jbrunet.yama.R
import fr.jbrunet.yama.data.repository.LocalForecast
import fr.jbrunet.yama.domain.WeatherCondition
import fr.jbrunet.yama.domain.minutesUntilRain
import fr.jbrunet.yama.ui.labelRes
import fr.jbrunet.yama.ui.map.RainLevel
import fr.jbrunet.yama.ui.theme.SlatePalette
import fr.jbrunet.yama.ui.theme.DarkSlate
import fr.jbrunet.yama.ui.theme.LightSlate
import fr.jbrunet.yama.domain.HourlyForecast
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.AndroidRemoteViews
import java.time.LocalDate
import java.time.format.TextStyle as JavaTextStyle
import kotlin.math.roundToInt

/**
 * Colours of a widget: the background follows the widget setting (Auto = app theme, Light, Dark)
 * and the text, in Auto, contrasts with that background.
 */
private const val MIN_VISIBLE_ALPHA = 1f / 255f

class WidgetColors(appPalette: SlatePalette, style: WidgetStyle = WidgetStyle()) {
    private val base = when (style.background) {
        WidgetBgColor.AUTO -> appPalette
        WidgetBgColor.LIGHT -> LightSlate
        WidgetBgColor.DARK -> DarkSlate
    }
    private val text = when (style.text) {
        WidgetTextColor.AUTO -> Triple(base.primary, base.secondary, base.muted)
        WidgetTextColor.LIGHT -> WidgetTextPalettes.light
        WidgetTextColor.DARK -> WidgetTextPalettes.dark
    }
    // A background with alpha exactly 0 is drawn as fully opaque by some launchers/hosts
    // (RemoteViews optimises a fully transparent drawable away instead of keeping it invisible-but-present);
    // a hair of alpha keeps it genuinely transparent everywhere.
    val background = base.background.copy(alpha = style.opacity.alpha.coerceAtLeast(MIN_VISIBLE_ALPHA))
    val tile = base.tile
    val primaryColor = text.first
    val secondaryColor = text.second
    val primary = ColorProvider(text.first)
    val secondary = ColorProvider(text.second)
    val muted = ColorProvider(text.third)
    val rainColor = when (style.text) {
        WidgetTextColor.AUTO -> base.rain
        WidgetTextColor.LIGHT -> WidgetTextPalettes.lightRain
        WidgetTextColor.DARK -> WidgetTextPalettes.darkRain
    }
    val rain = ColorProvider(rainColor)
    val track = if (style.opacity == WidgetOpacity.OPAQUE) base.tileHighlight else text.third.copy(alpha = 0.35f)
}

fun WeatherCondition.widgetIcon(): Int = when (this) {
    WeatherCondition.CLEAR -> R.drawable.ic_w_sun
    WeatherCondition.PARTLY_CLOUDY -> R.drawable.ic_w_partly
    WeatherCondition.CLOUDY -> R.drawable.ic_w_cloud
    WeatherCondition.FOG -> R.drawable.ic_w_fog
    WeatherCondition.DRIZZLE -> R.drawable.ic_w_drizzle
    WeatherCondition.RAIN -> R.drawable.ic_w_rain
    WeatherCondition.SNOW -> R.drawable.ic_w_snow
    WeatherCondition.STORM -> R.drawable.ic_w_storm
}

@Composable
private fun Icon(res: Int, color: ColorProvider, size: Dp, description: String? = null) =
    Image(ImageProvider(res), description, GlanceModifier.size(size), colorFilter = ColorFilter.tint(color))

/** Common rounded background; tapping opens the app. Compact content, vertically centred. */
@Composable
fun WidgetFrame(
    c: WidgetColors,
    onClick: Action,
    padding: Dp = 14.dp,
    /** At the top by default (the content stays where the widget was placed); centred for one-line widgets. */
    alignment: Alignment = Alignment.TopStart,
    content: @Composable () -> Unit,
) {
    Box(
        GlanceModifier.fillMaxSize().background(c.background).cornerRadius(22.dp).padding(padding).clickable(onClick),
        contentAlignment = alignment,
    ) { content() }
}

@Composable
fun EmptyContent(c: WidgetColors) =
    Text(LocalContext.current.getString(R.string.widget_empty), style = TextStyle(color = c.secondary, fontSize = 13.sp))

/** Older than this, widget data is labelled with its update time instead of looking live. */
private const val STALE_AFTER_MS = 35 * 60_000L

internal fun isStale(data: LocalForecast, nowMillis: Long = System.currentTimeMillis()): Boolean =
    nowMillis - data.fetchedAtMillis > STALE_AFTER_MS

private fun rainText(context: Context, data: LocalForecast): String {
    // A "rain in 20 min" computed from hours-old steps would be a lie.
    if (System.currentTimeMillis() - data.fetchedAtMillis > 2 * 60 * 60_000L) {
        return context.getString(R.string.widget_stale)
    }
    val steps = data.forecast.nextPrecipitation
    val minutes = minutesUntilRain(steps)
    return when {
        steps.firstOrNull()?.let { it.millimeters >= 0.1 } == true -> context.getString(R.string.widget_raining)
        minutes != null -> context.getString(R.string.widget_rain_in, minutes)
        else -> context.getString(R.string.widget_no_rain)
    }
}

/**
 * Date (small) + time (large), always up to date: Android TextClock inserted in the widget,
 * independent of the refreshes (every 15 min).
 */
@Composable
private fun Clock(c: WidgetColors, timeSize: Float = 28f, width: Dp = 104.dp) {
    // Fixed-width box aligned to the right: an inserted Android view (AndroidRemoteViews)
    // does not combine well with Glance weights.
    Box(GlanceModifier.width(width), contentAlignment = Alignment.CenterEnd) { ClockViews(c, timeSize) }
}

@Composable
private fun ClockViews(c: WidgetColors, timeSize: Float) {
    val context = LocalContext.current
    val views = RemoteViews(context.packageName, R.layout.widget_clock).apply {
        setTextColor(R.id.clock_date, c.secondaryColor.toArgb())
        setTextColor(R.id.clock_time, c.primaryColor.toArgb())
        setTextViewTextSize(R.id.clock_time, TypedValue.COMPLEX_UNIT_SP, timeSize)
    }
    AndroidRemoteViews(views)
}

/** Icon + temperature + place. */
@Composable
private fun CurrentBlock(data: LocalForecast, c: WidgetColors, big: Boolean) {
    val cur = data.forecast.current
    val condition = WeatherCondition.fromWmo(cur.weatherCode)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(condition.widgetIcon(), c.primary, if (big) 34.dp else 28.dp, LocalContext.current.getString(condition.labelRes))
        Spacer(GlanceModifier.width(10.dp))
        Column {
            Text(
                "${cur.temperature.roundToInt()}°",
                style = TextStyle(color = c.primary, fontSize = if (big) 30.sp else 26.sp, fontWeight = FontWeight.Normal),
            )
            Text(data.place.name, style = TextStyle(color = c.secondary, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            if (isStale(data)) {
                val locale = LocalContext.current.resources.configuration.locales[0]
                val zone = runCatching { java.time.ZoneId.of(data.forecast.timezone) }
                    .getOrDefault(java.time.ZoneId.systemDefault())
                val time = java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)
                    .withLocale(locale).withZone(zone)
                    .format(java.time.Instant.ofEpochMilli(data.fetchedAtMillis))
                Text(
                    LocalContext.current.getString(R.string.widget_updated, time),
                    style = TextStyle(color = c.muted, fontSize = 11.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

/** Common header: current weather on the left, date + time on the right. */
@Composable
private fun Header(data: LocalForecast, c: WidgetColors) {
    val narrow = LocalSize.current.width < 300.dp
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        CurrentBlock(data, c, big = true)
        Spacer(GlanceModifier.defaultWeight())
        if (narrow) Clock(c, timeSize = 22f, width = 76.dp) else Clock(c)
    }
}

/** Mini (2 × 1): icon, temperature, place. */
@Composable
fun MiniContent(data: LocalForecast, c: WidgetColors) = CurrentBlock(data, c, big = false)

/** Rain (4 × 1): temperature, rain over the next 2 h as bars, time. */
@Composable
fun RainContent(data: LocalForecast, c: WidgetColors) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        CurrentBlock(data, c, big = false)
        Spacer(GlanceModifier.width(14.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(rainText(LocalContext.current, data), style = TextStyle(color = c.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.height(6.dp))
            RainBars(data, c, maxHeight = 22)
        }
        if (LocalSize.current.width >= 300.dp) {
            Spacer(GlanceModifier.width(8.dp))
            Clock(c, timeSize = 22f, width = 72.dp)
        }
    }
}

@Composable
private fun RainBars(data: LocalForecast, c: WidgetColors, maxHeight: Int) {
    val steps = data.forecast.nextPrecipitation
    val max = (steps.maxOfOrNull { it.millimeters } ?: 0.0).coerceAtLeast(1.0)
    Row(GlanceModifier.fillMaxWidth().height(maxHeight.dp), verticalAlignment = Alignment.Bottom) {
        // Glance limits a row to 10 children: the spacing is a padding, not a Spacer.
        steps.take(10).forEach { step ->
            val h = ((step.millimeters / max) * maxHeight).roundToInt().coerceIn(3, maxHeight)
            Box(GlanceModifier.defaultWeight().padding(horizontal = 1.5.dp), contentAlignment = Alignment.BottomCenter) {
                Box(
                    GlanceModifier.fillMaxWidth().height(h.dp).cornerRadius(3.dp)
                        .background(if (step.millimeters > 0) c.rainColor else c.track),
                ) {}
            }
        }
    }
}

/** An hourly column: hour, icon, temperature, chance of rain (bold text, text colours). */
@Composable
private fun HourColumn(h: HourlyForecast, c: WidgetColors, modifier: GlanceModifier, compact: Boolean) {
    val context = LocalContext.current
    val condition = WeatherCondition.fromWmo(h.weatherCode)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            context.formatWidgetHour(h.time, compact),
            style = TextStyle(color = c.secondary, fontSize = if (compact) 13.sp else 14.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(2.dp))
        Icon(condition.widgetIcon(), c.primary, if (compact) 20.dp else 26.dp, context.getString(condition.labelRes))
        Spacer(GlanceModifier.height(2.dp))
        Text("${h.temperature.roundToInt()}°", style = TextStyle(color = c.primary, fontSize = if (compact) 15.sp else 17.sp, fontWeight = FontWeight.Bold))
        Text(
            if (compact) "${h.precipitationProbability}" else "${h.precipitationProbability} %",
            style = TextStyle(color = c.secondary, fontSize = if (compact) 12.sp else 13.sp, fontWeight = FontWeight.Bold),
        )
    }
}

/** Day (4 × 2): header + next 6 hours, compact. */
@Composable
fun DayContent(data: LocalForecast, c: WidgetColors) {
    val count = when {
        LocalSize.current.width < 260.dp -> 4
        LocalSize.current.width < 330.dp -> 5
        else -> 6
    }
    Column(GlanceModifier.fillMaxWidth()) {
        Header(data, c)
        Spacer(GlanceModifier.height(6.dp))
        Row(GlanceModifier.fillMaxWidth()) {
            data.forecast.hours.take(count).forEach { HourColumn(it, c, GlanceModifier.defaultWeight(), compact = false) }
        }
    }
}

/**
 * 12 hours (4 × 2) on one line. Glance limits a row to 10 children: two half-rows of 6.
 * Narrow columns: hour without “h”, chance of rain without “%”.
 */
@Composable
fun TwelveHoursContent(data: LocalForecast, c: WidgetColors) {
    val hours = data.forecast.hours.take(if (LocalSize.current.width < 300.dp) 6 else 12)
    Column(GlanceModifier.fillMaxWidth()) {
        Header(data, c)
        Spacer(GlanceModifier.height(6.dp))
        Row(GlanceModifier.fillMaxWidth()) {
            hours.chunked(6).forEach { half ->
                Row(GlanceModifier.defaultWeight()) {
                    half.forEach { HourColumn(it, c, GlanceModifier.defaultWeight(), compact = true) }
                }
            }
        }
    }
}

/** Week (4 × 3): header + 5 days. */
@Composable
fun WeekContent(data: LocalForecast, c: WidgetColors) {
    val locale = LocalContext.current.resources.configuration.locales[0]
    Column(GlanceModifier.fillMaxWidth()) {
        Header(data, c)
        Spacer(GlanceModifier.height(8.dp))
        data.forecast.days.filter { it.date >= data.forecast.current.time.take(10) }
            .take(when { LocalSize.current.height < 210.dp -> 3; LocalSize.current.height < 260.dp -> 4; else -> 5 })
            .forEach { d ->
            Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    runCatching { LocalDate.parse(d.date) }.getOrNull()?.dayOfWeek
                        ?.getDisplayName(JavaTextStyle.SHORT, locale)
                        ?.replaceFirstChar { it.uppercase(locale) } ?: d.date,
                    style = TextStyle(color = c.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    modifier = GlanceModifier.width(46.dp),
                )
                Icon(WeatherCondition.fromWmo(d.weatherCode).widgetIcon(), c.primary, 18.dp, LocalContext.current.getString(WeatherCondition.fromWmo(d.weatherCode).labelRes))
                Spacer(GlanceModifier.defaultWeight())
                if (d.precipitationSum > 0) {
                    Text(
                        "%.1f mm".format(locale, d.precipitationSum),
                        style = TextStyle(color = c.secondary, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    )
                    Spacer(GlanceModifier.width(10.dp))
                }
                Text("${d.tempMin.roundToInt()}°", style = TextStyle(color = c.secondary, fontSize = 13.sp, fontWeight = FontWeight.Medium))
                Spacer(GlanceModifier.width(8.dp))
                Text("${d.tempMax.roundToInt()}°", style = TextStyle(color = c.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold))
            }
        }
    }
}

/** Rain map: pre-computed image, intensity scale and caption. */
@Composable
fun MapContent(image: Bitmap?, label: String?, c: WidgetColors) {
    val context = LocalContext.current
    Column(GlanceModifier.fillMaxSize()) {
        Box(GlanceModifier.defaultWeight().fillMaxWidth().cornerRadius(16.dp).background(c.tile)) {
            if (image != null) {
                Image(ImageProvider(image), context.getString(R.string.rain_map), GlanceModifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text(
                    context.getString(R.string.widget_map_preparing),
                    style = TextStyle(color = c.secondary, fontSize = 13.sp),
                    modifier = GlanceModifier.padding(12.dp),
                )
            }
        }
        if (image != null) {
            Spacer(GlanceModifier.height(6.dp))
            WidgetRainLegend(c)
        }
        Spacer(GlanceModifier.height(6.dp))
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(R.drawable.ic_w_drop, c.rain, 14.dp)
            Spacer(GlanceModifier.width(4.dp))
            Text(label ?: context.getString(R.string.widget_map_rain), style = TextStyle(color = c.secondary, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        }
    }
}

private val widgetRainLegendBitmap by lazy {
    val bitmap = Bitmap.createBitmap(256, 6, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 256f, 0f, RainLevel.entries.map { it.color }.toIntArray(), null, Shader.TileMode.CLAMP)
    }
    Canvas(bitmap).drawRoundRect(0f, 0f, 256f, 6f, 3f, 3f, paint)
    bitmap
}

@Composable
private fun WidgetRainLegend(c: WidgetColors) {
    Image(
        ImageProvider(widgetRainLegendBitmap),
        contentDescription = LocalContext.current.getString(R.string.accessibility_rain_legend),
        modifier = GlanceModifier.fillMaxWidth().height(6.dp),
        contentScale = ContentScale.FillBounds,
    )
    Row(GlanceModifier.fillMaxWidth()) {
        val labels = RainLevel.entries.mapNotNull { it.labelRes }
        labels.forEachIndexed { index, label ->
            val alignment = when (index) {
                0 -> TextAlign.Start
                labels.lastIndex -> TextAlign.End
                else -> TextAlign.Center
            }
            Text(
                LocalContext.current.getString(label),
                modifier = GlanceModifier.defaultWeight(),
                style = TextStyle(color = c.secondary, fontSize = 10.sp, textAlign = alignment),
                maxLines = 1,
            )
        }
    }
}

/** Widget hour respecting the device 12/24-hour setting: "19h"/"19" or "7 PM". */
private fun Context.formatWidgetHour(isoTime: String, compact: Boolean): String {
    val hour = isoTime.substringAfter('T', isoTime).take(2).toIntOrNull() ?: return isoTime.take(2)
    return if (android.text.format.DateFormat.is24HourFormat(this)) {
        if (compact) "%02d".format(hour) else getString(R.string.widget_hour, "%02d".format(hour))
    } else {
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        "$h12 ${if (hour < 12) "AM" else "PM"}"
    }
}
