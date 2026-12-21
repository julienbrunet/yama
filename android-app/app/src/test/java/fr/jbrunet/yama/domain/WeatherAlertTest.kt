package fr.jbrunet.yama.domain

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class WeatherAlertTest {
    private val paris = ZoneId.of("Europe/Paris")

    @Test
    fun tomorrowUsesThePlacesCalendarIncludingDaylightSaving() {
        val window = WeatherAlertHorizon.TOMORROW.window(Instant.parse("2026-10-24T12:00:00Z"), paris)
        assertEquals(Instant.parse("2026-10-24T22:00:00Z").epochSecond, window.start)
        assertEquals(25 * 3600L, window.end - window.start)
    }

    @Test
    fun nightKeepsItsIdentityAfterMidnight() {
        val before = WeatherAlertHorizon.TONIGHT.window(Instant.parse("2026-11-24T22:00:00Z"), paris)
        val after = WeatherAlertHorizon.TONIGHT.window(Instant.parse("2026-11-25T03:00:00Z"), paris)
        assertEquals(before, after)
    }

    @Test
    fun rainSumsOnlyOverlappingIntervalsAndRequiresCoverage() {
        val rule = WeatherAlertRule("r", WeatherAlertType.RAIN, 5.0, WeatherAlertHorizon.NEXT_HOUR)
        val window = AlertWindow(450, 4050)
        val samples = (1L..5L).map { AlertSample(it * 900, 900, 2.0, null, null) }
        assertEquals(8.0, rule.evaluate(window, 450, samples)?.value)
        assertNull(rule.evaluate(window, 450, samples.dropLast(2)))
    }

    @Test
    fun changedForecastDoesNotRepeatAnAlertForTheSameDay() {
        val rule = WeatherAlertRule("t", WeatherAlertType.COLD, 0.0, WeatherAlertHorizon.TOMORROW)
        val window = AlertWindow(86400, 172800)
        val hit = rule.evaluate(window, 0, listOf(AlertSample(90000, 3600, null, null, -2.0)))!!
        assertTrue(SentWeatherAlert(window.start, window.end).matches(rule, hit))
        assertFalse(SentWeatherAlert(0, 86400).matches(rule, hit))
    }

    @Test
    fun aMovingShowerStillMatchesThePreviouslyAnnouncedEpisode() {
        val rule = WeatherAlertRule("r", WeatherAlertType.RAIN, 5.0, WeatherAlertHorizon.NEXT_HOUR)
        val previous = SentWeatherAlert(3600, 4500)
        assertTrue(previous.matches(rule, WeatherAlertMatch(AlertWindow(4800, 8400), 5400, 8.0, 5400, 6300)))
        assertFalse(previous.matches(rule, WeatherAlertMatch(AlertWindow(8000, 11600), 8100, 4.5, 8100, 9000)))
    }

    @Test
    fun quietHoursWrapPastMidnightByDefault() {
        val quiet = QuietHours()
        assertTrue(quiet.enabled)
        assertTrue(quiet.contains(LocalTime.of(22, 0)))
        assertTrue(quiet.contains(LocalTime.of(23, 59)))
        assertTrue(quiet.contains(LocalTime.of(0, 30)))
        assertTrue(quiet.contains(LocalTime.of(6, 59)))
        assertFalse(quiet.contains(LocalTime.of(7, 0)))
        assertFalse(quiet.contains(LocalTime.of(12, 0)))
        assertFalse(quiet.contains(LocalTime.of(21, 59)))
        assertFalse(quiet.copy(enabled = false).contains(LocalTime.of(23, 0)))
        // Same-day window and degenerate window.
        val lunch = QuietHours(true, 12 * 60, 14 * 60)
        assertTrue(lunch.contains(LocalTime.of(13, 0)))
        assertFalse(lunch.contains(LocalTime.of(14, 0)))
        assertFalse(QuietHours(true, 600, 600).contains(LocalTime.of(10, 0)))
    }

    @Test
    fun gustsColdAndHeatUseTheirExtremeAndStrictThreshold() {
        val window = AlertWindow(0, 86400)
        val samples = listOf(
            AlertSample(3600, 3600, null, 55.0, 30.0),
            AlertSample(7200, 3600, null, 72.0, 34.0),
            AlertSample(10800, 3600, null, null, null),
        )
        val gusts = WeatherAlertRule("g", WeatherAlertType.GUSTS, 60.0, WeatherAlertHorizon.TOMORROW)
        assertEquals(72.0, gusts.evaluate(window, 0, samples)?.value)
        assertNull(gusts.copy(threshold = 72.0).evaluate(window, 0, samples)) // strict: equal does not fire
        val heat = WeatherAlertRule("h", WeatherAlertType.HEAT, 32.0, WeatherAlertHorizon.TOMORROW)
        assertEquals(34.0, heat.evaluate(window, 0, samples)?.value)
        val coldSamples = listOf(AlertSample(3600, 3600, null, null, -3.0), AlertSample(7200, 3600, null, null, 1.0))
        val cold = WeatherAlertRule("c", WeatherAlertType.COLD, 0.0, WeatherAlertHorizon.TOMORROW)
        assertEquals(-3.0, cold.evaluate(window, 0, coldSamples)?.value)
        assertNull(cold.copy(threshold = -3.0).evaluate(window, 0, coldSamples))
    }

    @Test
    fun nextWeekWindowIsNextMondayToSunday() {
        // Wednesday 2026-12-23 in Paris.
        val window = WeatherAlertHorizon.NEXT_WEEK.window(Instant.parse("2026-12-23T12:00:00Z"), paris)
        assertEquals(Instant.parse("2026-12-27T23:00:00Z").epochSecond, window.start) // Monday 28th 00:00 Paris
        assertEquals(7 * 86400L, window.end - window.start)
    }

    @Test
    fun forecastDaysFollowTheHorizon() {
        assertEquals(1, alertForecastDays(setOf(WeatherAlertHorizon.NEXT_HOUR)))
        assertEquals(2, alertForecastDays(setOf(WeatherAlertHorizon.NEXT_HOUR, WeatherAlertHorizon.TOMORROW)))
        assertEquals(14, alertForecastDays(setOf(WeatherAlertHorizon.TONIGHT, WeatherAlertHorizon.NEXT_WEEK)))
    }
}
