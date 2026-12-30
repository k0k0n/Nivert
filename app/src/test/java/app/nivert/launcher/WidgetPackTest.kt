package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pl")
class WidgetPackTest {
    private val rates = CurrencyRates(mapOf("PLN" to 1.0, "EUR" to 4.0, "USD" to 2.0, "NOK" to 0.4, "SEK" to 0.4, "JPY" to 0.02), "2026-12-30")

    @Test fun retiredWidgetsStayButAreNotOffered() {
        for (gone in listOf(WidgetType.LOCATION_COMPASS_WIDE, WidgetType.SYSTEM_MONITOR_SMALL, WidgetType.OWN)) assertFalse(gone.name, gone in OFFERED_WIDGETS)
        assertTrue(WidgetType.SYSTEM_MONITOR_WIDE in OFFERED_WIDGETS)
        assertTrue(defaultTodayWidgets().all { it.builtInType in OFFERED_WIDGETS })
        val kept = LauncherState(listOf(HomeItem(id = "k", page = 0, col = 0, row = 0, widgetType = WidgetType.LOCATION_COMPASS_WIDE)), emptyList(), 1)
        assertEquals(WidgetType.LOCATION_COMPASS_WIDE, LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(kept, includeNativeWidgetIds = true, includeCustomFiles = true))!!.items.single().widgetType)
    }

    @Test fun chosenCurrenciesAreSaved() {
        val state = LauncherState(emptyList(), emptyList(), 1, currencies = listOf("NOK", "EUR"))
        assertEquals(listOf("NOK", "EUR"), LauncherStateCodec.decodeOrNull(LauncherStateCodec.encode(state, includeNativeWidgetIds = true, includeCustomFiles = true))!!.currencies)
        assertEquals(listOf("EUR", "USD"), CurrencyList.clean(listOf("eur", " EUR", "", "x1", "usd")))
        assertEquals(CurrencyList.MOST, CurrencyList.clean(('A'..'Z').map { "AA$it" }).size)
    }

    @Test fun currencyListKeepsItsOrderAndNeverEndsUpEmpty() {
        assertEquals(CurrencyHub.shownCodes("PLN", 5), CurrencyList.shown(emptyList(), "PLN"))
        assertEquals(listOf("NOK"), CurrencyList.shown(listOf("PLN", "NOK"), "PLN"))
        assertEquals(listOf("USD", "EUR"), CurrencyList.higher(listOf("EUR", "USD"), "USD"))
        assertEquals(listOf("EUR", "USD"), CurrencyList.higher(listOf("EUR", "USD"), "EUR"))
        assertEquals(listOf("EUR"), CurrencyList.without(listOf("EUR"), "EUR"))
        assertEquals(listOf("EUR", "NOK"), CurrencyList.with(listOf("EUR"), "NOK"))
    }

    @Test fun converterCountsBothWays() {
        assertEquals(400.0, CurrencyHub.convert(100.0, "EUR", "PLN", rates)!!, 1e-9)
        assertEquals(25.0, CurrencyHub.convert(100.0, "PLN", "EUR", rates)!!, 1e-9)
        assertEquals(2.0, CurrencyHub.convert(1.0, "EUR", "USD", rates)!!, 1e-9)
        assertNull("zgrubne kursy nie udają dzisiejszych", CurrencyHub.convert(1.0, "EUR", "PLN", rates.copy(date = null)))
        assertNull(CurrencyHub.convert(1.0, "EUR", "XXX", rates))
    }

    @Test fun typedAmountsAreCleaned() {
        assertEquals("12,5", CurrencyHub.cleanAmount("12,5"))
        assertEquals("12.53", CurrencyHub.cleanAmount("12.5.3 zł"))
        assertEquals(12.5, CurrencyHub.numberOf("12,5"), 0.0)
        assertEquals(0.0, CurrencyHub.numberOf(","), 0.0)
        assertEquals("0,0250", CurrencyHub.amount(0.025))
        assertEquals("1234,50", CurrencyHub.amount(1234.5, grouped = false))
    }

    @Test fun currenciesAreFoundByNameAndCode() {
        assertEquals(setOf("NOK", "SEK"), CurrencyHub.toAdd("koron", emptyList(), rates).toSet())
        assertEquals(listOf("JPY"), CurrencyHub.toAdd("jp", emptyList(), rates))
        assertFalse("EUR" in CurrencyHub.toAdd("", listOf("EUR"), rates))
    }

    @Test fun clearingHidesTheAppAtOnce() {
        val field = NotificationHub::class.java.getDeclaredField("_notifications").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val list = field.get(NotificationHub) as kotlinx.coroutines.flow.MutableStateFlow<Map<String, LiveTileData>>
        list.value = mapOf("a" to LiveTileData(1, "A"), "b" to LiveTileData(1, "B"))
        NotificationHub.forget("a")
        assertEquals(setOf("b"), NotificationHub.notifications.value.keys)
        list.value = emptyMap()
    }

    @Test fun pouredWaterIsTime() {
        for (m in 1..TimerLevel.FULL_MIN) assertEquals(m, TimerLevel.minutes(TimerLevel.of(m.toFloat())))
        assertEquals(1, TimerLevel.minutes(0f))
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        TimerHub.setMode(context, TimerMode.TIMER)
        TimerHub.setMinutes(context, 12)
        assertEquals(720, TimerHub.state.value.remainingSeconds)
        assertEquals(TimerLevel.of(12f), TimerHub.level(), 0.001f)
        TimerHub.setMode(context, TimerMode.POMODORO)
        TimerHub.setMinutes(context, 3)
        assertEquals("pomodoro ma swój czas", 25 * 60, TimerHub.state.value.remainingSeconds)
        TimerHub.setMode(context, TimerMode.TIMER)
    }
}
