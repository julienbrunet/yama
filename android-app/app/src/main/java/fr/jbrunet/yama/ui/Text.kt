package fr.jbrunet.yama.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import fr.jbrunet.yama.R
import fr.jbrunet.yama.domain.WeatherAlertHorizon
import fr.jbrunet.yama.domain.WeatherAlertType
import fr.jbrunet.yama.data.repository.LoadStage
import fr.jbrunet.yama.data.repository.StaleReason
import fr.jbrunet.yama.domain.ForecastSource
import fr.jbrunet.yama.domain.WeatherCondition
import fr.jbrunet.yama.ui.map.RainLevel
import fr.jbrunet.yama.ui.theme.ThemeMode
import fr.jbrunet.yama.ui.theme.ThemeStyle
import android.text.format.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
import java.util.Locale

/**
 * Text built outside the UI (view models, workers) and resolved in the user's language when shown.
 * Arguments that are themselves [UiText] are resolved too.
 */
data class UiText(@StringRes val id: Int, val args: List<Any> = emptyList()) {
    constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())

    fun resolve(context: Context): String =
        context.getString(id, *args.map { if (it is UiText) it.resolve(context) else it }.toTypedArray())
}

@Composable
fun UiText.resolve(): String {
    LocalConfiguration.current // re-read when the language changes
    return resolve(LocalContext.current)
}

/** Language used for dates and numbers. */
@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** Formats [time] with a localised pattern from the resources (e.g. [R.string.date_long_pattern]). */
fun Context.formatDate(@StringRes pattern: Int, time: TemporalAccessor, locale: Locale = resources.configuration.locales[0]): String =
    DateTimeFormatter.ofPattern(getString(pattern), locale).format(time).replaceFirstChar { it.titlecase(locale) }

@get:StringRes
val WeatherCondition.labelRes: Int
    get() = when (this) {
        WeatherCondition.CLEAR -> R.string.condition_clear
        WeatherCondition.PARTLY_CLOUDY -> R.string.condition_partly_cloudy
        WeatherCondition.CLOUDY -> R.string.condition_cloudy
        WeatherCondition.FOG -> R.string.condition_fog
        WeatherCondition.DRIZZLE -> R.string.condition_drizzle
        WeatherCondition.RAIN -> R.string.condition_rain
        WeatherCondition.SNOW -> R.string.condition_snow
        WeatherCondition.STORM -> R.string.condition_storm
    }

@get:StringRes
val StaleReason.labelRes: Int
    get() = when (this) {
        StaleReason.NO_NETWORK -> R.string.stale_no_network
        StaleReason.RATE_LIMITED -> R.string.stale_rate_limited
        StaleReason.ERROR -> R.string.stale_error
    }

@get:StringRes
val ForecastSource.labelRes: Int
    get() = when (this) {
        ForecastSource.OPEN_METEO -> R.string.source_open_meteo
        ForecastSource.AROME_PI -> R.string.source_arome_pi
    }

@get:StringRes
val LoadStage.labelRes: Int
    get() = when (this) {
        LoadStage.METEO_FRANCE -> R.string.stage_meteo_france
        LoadStage.OPEN_METEO -> R.string.stage_open_meteo
        LoadStage.PREPARING -> R.string.stage_preparing
    }

/** Legend label under the key rain levels, null for the others. */
@get:StringRes
val RainLevel.labelRes: Int?
    get() = when (this) {
        RainLevel.VERY_LIGHT -> R.string.rain_level_light
        RainLevel.MODERATE -> R.string.rain_level_moderate
        RainLevel.HEAVY -> R.string.rain_level_heavy
        RainLevel.EXTREME -> R.string.rain_level_intense
        RainLevel.LIGHT, RainLevel.VERY_HEAVY -> null
    }

@get:StringRes
val ThemeMode.labelRes: Int
    get() = when (this) {
        ThemeMode.SYSTEM -> R.string.theme_mode_system
        ThemeMode.DARK -> R.string.theme_mode_dark
        ThemeMode.LIGHT -> R.string.theme_mode_light
    }

@get:StringRes
val ThemeStyle.labelRes: Int
    get() = when (this) {
        ThemeStyle.SLATE -> R.string.theme_style_slate
        ThemeStyle.SKY -> R.string.theme_style_sky
        ThemeStyle.PASTEL -> R.string.theme_style_pastel
        ThemeStyle.AURORA -> R.string.theme_style_aurora
        ThemeStyle.NATURE -> R.string.theme_style_nature
    }

val WeatherAlertType.labelRes: Int
    get() = when (this) {
        WeatherAlertType.RAIN -> R.string.alert_rain
        WeatherAlertType.GUSTS -> R.string.alert_gusts
        WeatherAlertType.COLD -> R.string.alert_cold
        WeatherAlertType.HEAT -> R.string.alert_heat
    }

val WeatherAlertType.amountRes: Int
    get() = when (this) {
        WeatherAlertType.RAIN -> R.string.alert_mm
        WeatherAlertType.GUSTS -> R.string.alert_kmh
        WeatherAlertType.COLD, WeatherAlertType.HEAT -> R.string.alert_celsius
    }

val WeatherAlertHorizon.labelRes: Int
    get() = when (this) {
        WeatherAlertHorizon.NEXT_HOUR -> R.string.alert_next_hour
        WeatherAlertHorizon.TONIGHT -> R.string.alert_tonight
        WeatherAlertHorizon.TOMORROW -> R.string.alert_tomorrow
        WeatherAlertHorizon.NEXT_WEEK -> R.string.alert_next_week
    }

/** Safe ISO parsing for display: a malformed cached/API value must never crash a screen. */
fun parseLocalDateTimeOrNull(value: String?): LocalDateTime? =
    value?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

fun parseLocalDateOrNull(value: String?): LocalDate? =
    value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/**
 * Local time respecting the device 12/24-hour setting (not only the language):
 * "19:45" in 24-hour mode, "7:45 PM" in 12-hour mode.
 */
fun Context.formatLocalTime(time: LocalDateTime, locale: Locale = resources.configuration.locales[0]): String {
    val pattern = if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a"
    return DateTimeFormatter.ofPattern(pattern, locale).format(time)
}

fun Context.formatLocalTime(time: LocalTime, locale: Locale = resources.configuration.locales[0]): String {
    val pattern = if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a"
    return DateTimeFormatter.ofPattern(pattern, locale).format(time)
}

fun Context.formatIsoTime(value: String?, locale: Locale = resources.configuration.locales[0]): String =
    parseLocalDateTimeOrNull(value)?.let { formatLocalTime(it, locale) }
        ?: value?.substringAfter('T', value)?.take(5).orEmpty()

/** Hour only, for hourly columns and widgets: "19:00" / "7 PM" (compact: "19" / "7 PM"). */
fun Context.formatIsoHour(value: String?, compact: Boolean = false, locale: Locale = resources.configuration.locales[0]): String {
    val time = parseLocalDateTimeOrNull(value) ?: return value?.substringAfter('T', value)?.take(2).orEmpty()
    val pattern = when {
        DateFormat.is24HourFormat(this) -> if (compact) "HH" else "HH:00"
        else -> "h a"
    }
    return DateTimeFormatter.ofPattern(pattern, locale).format(time)
}

fun Context.formatInstantTime(
    instant: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = resources.configuration.locales[0],
): String = formatLocalTime(LocalDateTime.ofInstant(instant, zone), locale)
