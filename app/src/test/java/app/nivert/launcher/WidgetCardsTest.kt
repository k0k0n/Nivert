package app.nivert.launcher

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Kalendarz telefonu z trzema wydarzeniami. Podaje kolumny w tej kolejności, o którą ktoś poprosił. */
class FakeCalendar : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor {
        val (from, to) = uri.pathSegments.takeLast(2).map { it.toLong() }
        val cursor = MatrixCursor(columns)
        for (row in rows) if (row.getValue("begin") as Long <= to && row.getValue("end") as Long >= from) cursor.addRow(columns!!.map { row[it] })
        return cursor
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0

    companion object {
        var rows: List<Map<String, Any?>> = emptyList()

        fun row(id: Long, title: String, begin: Long, end: Long, allDay: Boolean = false, place: String? = null) = mapOf(
            "event_id" to id, "title" to title, "begin" to begin, "end" to end, "allDay" to (if (allDay) 1 else 0), "eventLocation" to place, "displayColor" to 0xFF3F51B5.toInt()
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pl")
class WidgetCardsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone: ZoneId = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.now()
    private fun ms(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()

    @Before
    fun clean() {
        for (name in listOf("nivert_tasks", "nivert_steps_prefs_v1")) context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun calendarCardKnowsEveryDayOfTheMonth() = runBlocking {
        Robolectric.setupContentProvider(FakeCalendar::class.java, "com.android.calendar")
        val night = today.atTime(22, 0)
        val holiday = today.plusDays(2)
        FakeCalendar.rows = listOf(
            FakeCalendar.row(1, "Nocny pociąg", ms(night), ms(night.plusHours(4)), place = "Dworzec"),
            FakeCalendar.row(2, "Urlop", holiday.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), holiday.plusDays(2).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), allDay = true),
            FakeCalendar.row(3, "  ", ms(night), ms(night))
        )
        assertTrue("bez zgody nic", CalendarHub.between(context, today, today.plusDays(9)).isEmpty())
        shadowOf(context as Application).grantPermissions(Manifest.permission.READ_CALENDAR)
        val days = CalendarHub.between(context, today, today.plusDays(9))
        assertEquals(setOf(today, today.plusDays(1), holiday, holiday.plusDays(1)), days.keys)
        val train = days.getValue(today).single()
        assertEquals("Dworzec", train.place)
        assertEquals("od 22:00", CalendarDays.hours(train, today, zone))
        assertEquals("do 02:00", CalendarDays.hours(train, today.plusDays(1), zone))
        assertEquals("Cały dzień", CalendarDays.hours(days.getValue(holiday).single(), holiday, zone))

        CalendarHub.refreshEvents(context)
        assertEquals(listOf("Nocny pociąg", "Urlop"), CalendarHub.events.value.map { it.title })
        assertEquals(listOf("Nocny pociąg"), CalendarHub.todayEvents.value.map { it.title })
        assertTrue(today in CalendarHub.eventDays.value)

        CalendarHub.addEvent(context, holiday)
        val sent = shadowOf(context as Application).nextStartedActivity
        assertEquals(Intent.ACTION_INSERT, sent.action)
        assertEquals(ms(holiday.atTime(9, 0)), sent.getLongExtra("beginTime", 0L))
    }

    @Test
    fun ramChartKeepsOneMinute() {
        val minute = RamMinute()
        assertEquals(listOf(50), minute.add(50, 10_000))
        assertNull("drugi widżet pyta w tej samej chwili", minute.add(51, 10_100))
        assertEquals(listOf(50, 52), minute.add(52, 12_000))
        repeat(60) { minute.add(60, 14_000L + it * 2_000) }
        assertEquals(RamMinute.POINTS, minute.add(61, 134_000)!!.size)
        assertEquals("po przerwie od nowa", listOf(70), minute.add(70, 200_000))
    }

    @Test
    fun screenTimeComparesTheSameHours() {
        val h = 3_600_000L
        val moves = listOf(ScreenMove("film", "A", 22 * h, true), ScreenMove("app.nivert.launcher", "D", 25 * h, true), ScreenMove("film", "A", 25 * h, false))
        val switches = listOf(ScreenSwitch(h, true), ScreenSwitch(2 * h, false), ScreenSwitch(22 * h, true), ScreenSwitch(26 * h, false))
        val (_, yesterday) = ScreenSessions.day(moves, switches, 0, 24 * h, "app.nivert.launcher")
        assertEquals("do północy", 3 * h, ScreenSessions.before(yesterday, 24 * h))
        assertEquals("do tej samej godziny", h, ScreenSessions.before(yesterday, 5 * h))
        val (apps, whole) = ScreenSessions.day(moves, switches, 24 * h, 29 * h, "app.nivert.launcher")
        assertEquals("ekran świecił od północy", 2 * h, ScreenSessions.before(whole, 29 * h))
        assertTrue(apps.none { it.pkg == "app.nivert.launcher" })

        assertEquals("o 40 min mniej niż wczoraj o tej porze", againstYesterday(60, 100))
        assertNull(againstYesterday(60, null))
        assertEquals(180, ScreenLimit.moved(0, ScreenLimit.STEP))
        assertEquals(0, ScreenLimit.moved(15, -ScreenLimit.STEP))
        assertEquals("Dziś zostało 1h", ScreenLimit.note(120, 180))
        assertEquals("Limit przekroczony o 5 min", ScreenLimit.note(185, 180))
    }

    @Test
    fun batterySaysOnlyWhatMatters() {
        assertEquals("Pełna za ~40 min", batteryNote(60, true, 40))
        assertEquals("Ładowanie", batteryNote(60, true, null))
        assertEquals("Naładowana", batteryNote(100, true, null))
        assertEquals("Niski poziom", batteryNote(20, false, null))
        assertNull(batteryNote(60, false, null))
    }

    @Test
    fun stepsRememberFinishedDays() {
        val days = StepHistory.with(StepHistory.with(emptyMap(), today.minusDays(80), 5), today.minusDays(1), 9_000)
        assertEquals("starsze niż dwa miesiące znikają", mapOf(today.minusDays(1) to 9_000), days)
        assertEquals(days, StepHistory.read(StepHistory.write(days)))
        assertEquals(emptyMap<LocalDate, Int>(), StepHistory.read("śmieci;2026-13-40=5;2026-12-20=x"))
        val week = StepHistory.week(days + (today.minusDays(3) to 5_000), today, 1_200)
        assertEquals(listOf(null, null, null, 5_000, null, 9_000, 1_200), week.days.map { it.steps })
        assertEquals("dzisiaj jeszcze trwa", 7_000, week.average)
        assertEquals(15_200, week.total)
        assertEquals(1, week.reached(8_000))
        assertEquals(1_200, StepHistory.week(emptyMap(), today, 1_200).average)
    }

    @Test
    fun yesterdaysStepsMoveToHistory() {
        context.getSharedPreferences("nivert_steps_prefs_v1", Context.MODE_PRIVATE).edit()
            .putString("day_iso", today.minusDays(1).toString()).putLong("baseline_total_v2", 100).putLong("last_total_v2", 6_542).putInt("last_today_steps", 6_442).commit()
        StepCounterHub.start(context)
        assertEquals(6_442, StepCounterHub.history.value[today.minusDays(1)])
        assertEquals(0, StepCounterHub.snapshot.value.stepsToday)
        StepCounterHub.stop(context)
    }

    @Test
    fun nearestDeadlineGoesFirstAndDoneLast() {
        fun task(id: String, due: TaskDue? = null, done: Boolean = false) = ChecklistItem(id, id, done, due)
        val list = listOf(task("nowe"), task("zrobione", TaskDue(today), true), task("jutro", TaskDue(today.plusDays(1))), task("dzis", TaskDue(today)), task("dzis9", TaskDue(today, 540)), task("stare"))
        assertEquals(listOf("dzis9", "dzis", "jutro", "nowe", "stare", "zrobione"), TaskRules.sorted(list).map { it.id })
        assertEquals("dopisane staje na początku", listOf("nowe", "stare", "jutro"), TaskRules.inOrder(listOf(task("jutro"), task("nowe"), task("stare")), listOf("stare", "jutro")).map { it.id })
        assertEquals("Dziś 09:00", TaskRules.words(TaskDue(today, 540), today))
        assertEquals("09:00", TaskRules.shortWords(TaskDue(today, 540), today))
        assertEquals("Jutro", TaskRules.shortWords(TaskDue(today.plusDays(1), 540), today))
        assertTrue(TaskDue(today, 540).isLate(today.atTime(9, 0)))
        assertFalse("sam dzień mija dopiero o północy", TaskDue(today).isLate(today.atTime(23, 59)))
    }

    @Test
    fun reminderRingsOnceAndCanWaitAnHour() = runBlocking {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = shadowOf(context.getSystemService(NotificationManager::class.java))
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        val now = System.currentTimeMillis()
        val tomorrow = ChecklistItem("a", "Kupić bilety", due = TaskDue(today.plusDays(1), 540))
        val past = ChecklistItem("b", "Spóźnione", due = TaskDue(today.minusDays(1), 540))

        TaskReminders.sync(context, listOf(tomorrow, past, ChecklistItem("c", "Bez godziny", due = TaskDue(today.plusDays(1)))))
        assertEquals("termin wpisany wstecz nie dzwoni", 0, manager.size())
        assertEquals(ms(today.plusDays(1).atTime(9, 0)), alarms.peekNextScheduledAlarm()!!.triggerAtMs)

        // Pora minęła, gdy telefon był wyłączony: dzwoni przy pierwszym sprawdzeniu i tylko raz.
        val missed = past.copy(id = "d")
        val at = ms(today.minusDays(1).atTime(9, 0))
        context.getSharedPreferences("nivert_tasks", Context.MODE_PRIVATE).edit().putString("waiting", """[{"id":"d","text":"Spóźnione","dueMs":$at}]""").commit()
        TaskReminders.sync(context, listOf(missed))
        assertEquals(1, manager.size())
        TaskReminders.sync(context, listOf(missed))
        assertEquals(1, manager.size())
        assertNull(alarms.peekNextScheduledAlarm())

        fun tap(action: String) = TaskReminders.receive(context, Intent(action).putExtra("extra_task", "d").putExtra("extra_text", "Spóźnione").putExtra("extra_due", at))
        tap(TaskReminders.ACTION_LATER)
        assertEquals(0, manager.size())
        assertTrue(alarms.peekNextScheduledAlarm()!!.triggerAtMs >= now + 3_600_000L)
        TaskReminders.sync(context, listOf(missed))
        assertEquals("odłożone dalej czeka", 1, TaskReminders.waiting(context).size)

        tap(TaskReminders.ACTION_DONE)
        assertEquals(setOf("d"), TaskReminders.done.value)
        TaskReminders.sync(context, listOf(missed.copy(isDone = true)))
        TaskReminders.forgetDone(context, setOf("d"))
        assertTrue(TaskReminders.done.value.isEmpty() && TaskReminders.waiting(context).isEmpty())
    }
}
