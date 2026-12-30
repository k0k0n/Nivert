package app.nivert.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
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

    private fun count(vararg keys: String): String {
        DesktopCalculatorState.input("C")
        keys.forEach(DesktopCalculatorState::input)
        return DesktopCalculatorState.lastResult
    }

    @Test fun calculatorCountsPercents() {
        assertEquals("220", count("2", "0", "0", "+", "1", "0", "%"))
        assertEquals("0.5", count("5", "0", "%"))
        assertEquals("procent bez liczby nic nie znaczy", "200", count("2", "0", "0", "+", "%"))
        assertEquals("cyfra po procencie się nie dopisuje", "0.05", count("5", "%", "7"))
        assertEquals("12", count("1", "0", "%", "×", "1", "2", "0"))
    }

    @Test fun calculatorStartsAnewAfterEquals() {
        assertEquals("7", count("2", "+", "3", "=", "7"))
        assertEquals("znak liczy dalej od wyniku", "9", count("2", "+", "3", "=", "+", "4"))
        assertEquals("1.25", count("1", ".", "2", ".", "5"))
        assertEquals("1", count("1", "2", "⌫"))
        DesktopCalculatorState.input("C")
    }

    private val screen = Rect(0f, 0f, 1000f, 2000f)

    @Test fun photoGrowsFromTheCroppedFrameToTheWhole() {
        val photo = Size(400f, 300f)
        val frame = Rect(100f, 100f, 300f, 300f)
        val cropped = photoRect(photo, frame, covers = true)
        assertTrue("ramka jest pełna", cropped.left <= frame.left && cropped.top <= frame.top && cropped.right >= frame.right && cropped.bottom >= frame.bottom)
        assertEquals(Rect(0f, 625f, 1000f, 1375f), photoRect(photo, screen, covers = false))
    }

    @Test fun zoomedPhotoStaysOnTheScreen() {
        val zoom = PhotoZoom().apply { measured(Size(1000f, 750f), screen.size) }
        zoom.by(0.5f, Offset(300f, 0f), screen.center)
        assertEquals("nie mniejsze niż całe", 1f, zoom.scale, 0f)
        assertEquals("całe się nie rusza", Offset.Zero, zoom.move)
        zoom.by(2f, Offset(9_000f, 9_000f), screen.center)
        assertEquals(Offset(500f, 0f), zoom.move)
        zoom.by(100f, Offset.Zero, screen.center)
        assertEquals(PhotoZoom.MOST, zoom.scale, 0f)
    }

    @Test fun frameTakesOverThePhotoFromTheFullScreen() {
        val turn = PhotoTurn(0L).apply { changed("a", 0L) }
        turn.show("a")
        assertNull("to samo zdjęcie nie zmienia się drugi raz", turn.asked)
        turn.show("b")
        assertEquals("b", turn.asked)
        assertEquals(1, turn.indexIn(listOf("a", "b")))
    }
}
