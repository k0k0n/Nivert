package app.nivert.launcher

import kotlinx.coroutines.delay
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateListOf
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimationControlListener
import android.view.WindowInsetsAnimationController
import android.view.inputmethod.InputMethodManager
import androidx.annotation.RequiresApi
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign

/** Progi gestów przeciągania w dp, takie same na każdym ekranie. */
internal object PullRules {
    /** Zwykły gest pulpitu, np. w dół po powiadomienia: tyle drogi przy powolnym ruchu. */
    const val ACTION = 48f

    /** Szybkie machnięcie wystarczy krótsze, ale samo muśnięcie dalej nic nie robi. */
    private const val FLICK = 18f
    private const val FLICK_SPEED = 450f

    /**
     * Ruch liczy się jako pionowy do ok. 53° od pionu, bo kciuk jedzie po łuku. Strony przesuwa się prawie poziomo,
     * więc im to nie przeszkadza.
     */
    private const val STEEP = 0.75f

    fun isVertical(dx: Float, dy: Float): Boolean = abs(dy) > abs(dx) * STEEP

    /** Kierunek akcji po puszczeniu palca: -1 w górę, 1 w dół, 0 nic. Ruch cofnięty przed puszczeniem nie działa. */
    fun flick(total: Float, velocity: Float): Int =
        if (abs(total) >= FLICK && abs(velocity) >= FLICK_SPEED && sign(total) == sign(velocity)) sign(total).toInt() else 0

    /** Ruch, który jeszcze nic nie wysuwa, i droga palca do pełnej wyszukiwarki. */
    private const val SEARCH_DEAD = 14f
    private const val SEARCH_TRAVEL = 200f

    /** Małe okno (menu, folder) zamyka się po drodze równej mniej więcej połowie jego wysokości. */
    private const val SMALL_WINDOW = 150f

    fun searchProgress(up: Float): Float = ((up - SEARCH_DEAD) / SEARCH_TRAVEL).coerceIn(0f, 1f)

    /** Od połowy, a przy zdecydowanym machnięciu w górę wcześniej. Ruch z powrotem w dół anuluje. */
    fun opensSearch(progress: Float, upVelocity: Float): Boolean = when {
        upVelocity < -250f -> false
        progress >= 0.5f -> true
        else -> progress >= 0.12f && upVelocity > FLICK_SPEED
    }

    fun dismissDistance(height: Float, small: Boolean): Float =
        if (small && height > 0f) minOf(SMALL_WINDOW, height / 2f) else height / 2f

    /** Liczy się droga, nie szybkość: machnięcie przed połową nie zamyka okna. */
    fun dismisses(offset: Float, distance: Float, downVelocity: Float): Boolean =
        distance > 0f && offset >= distance && downVelocity > -250f
}

/**
 * Przeciąganie w pionie rozpoznane po kącie. Zwykłe rozpoznawanie patrzy tylko, która oś pierwsza przekroczy próg,
 * więc przy szybkim ruchu wystarczyło kilka punktów w bok i gest przejmowało przesuwanie stron.
 * Musi stać wewnątrz strony: wtedy dostaje ruch przed stronami, ale po widżetach i ikonach.
 */
internal suspend fun PointerInputScope.detectSteepDrag(
    onStart: () -> Boolean,
    onDrag: (change: PointerInputChange, amount: Float) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val slop = viewConfiguration.touchSlop
    var moved = Offset.Zero
    var first: PointerInputChange? = null
    while (first == null) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
        // Zużyty ruch należy do widżetu albo niesionej ikony, a dwa palce do uszczypnięcia.
        if (!change.pressed || change.isConsumed || event.changes.count { it.pressed } > 1) return@awaitEachGesture
        moved += change.positionChange()
        if (moved.getDistance() < slop) continue
        if (!PullRules.isVertical(moved.x, moved.y) || !onStart()) return@awaitEachGesture
        first = change
    }
    first.consume()
    onDrag(first, sign(moved.y) * (abs(moved.y) - slop).coerceAtLeast(0f))
    val finished = drag(first.id) { change ->
        val amount = change.positionChange().y
        change.consume()
        onDrag(change, amount)
    }
    if (finished) onEnd() else onCancel()
}

/**
 * Ruch wyszukiwarki: goni palec łagodnie i z ograniczoną prędkością. Przyklejona do palca przelatywała przy szybkim
 * machnięciu cały ekran w dwie-trzy klatki.
 */
internal object SearchMotion {
    /** Sprężyna bez odbicia. Przy powolnym ruchu karta jest za palcem o ok. 0,06 s. */
    private const val RATE = 32f

    /** Pełna droga na sekundę: otwarcie nigdy nie jest szybsze niż ok. 0,2 s. */
    const val MAX_SPEED = 5.4f

    /** Przycięta klatka nie nadrabia straconego czasu skokiem. */
    const val MAX_STEP = 0.018f

    data class State(val progress: Float, val speed: Float)

    fun step(from: State, goal: Float, seconds: Float): State {
        val dt = seconds.coerceIn(0f, MAX_STEP)
        if (dt == 0f) return from
        val gap = from.progress - goal
        val pull = (from.speed + RATE * gap) * dt
        val decay = exp(-RATE * dt)
        val speed = (from.speed - RATE * pull) * decay
        return if (abs(speed) > MAX_SPEED) State(from.progress + sign(speed) * MAX_SPEED * dt, sign(speed) * MAX_SPEED)
        else State(goal + (gap + pull) * decay, speed)
    }

    /** Ile klawiatury widać: jedzie z kartą, a przy zsuwaniu w dół schodzi o tyle, o ile zeszła karta. */
    fun keyboard(card: Float, pulledDown: Float, height: Float): Float =
        if (height <= 0f) card else card * (1f - (pulledDown / height).coerceIn(0f, 1f))

    /**
     * Skąd klawiatura rusza po przejęciu. Przy otwieraniu ([opening]) nigdy nie stoi wyżej niż karta: Samsung oddaje ją
     * jako już całą wysuniętą, choć jeszcze jej nie widać, i migała na pełną wysokość, zanim zjechała do palca.
     */
    fun keyboardStart(reported: Float, card: Float, opening: Boolean): Float =
        if (opening) minOf(reported, card) else reported

    /** Klawiatura goni kartę: gdzie będzie po [dt] sekundach. */
    fun follow(shown: Float, card: Float, dt: Float): Float =
        shown + (card - shown) * (1f - exp(-minOf(dt, MAX_STEP) / 0.025f))

    /**
     * Klawiatura dojechała na miejsce i można ją oddać systemowi, a ten od razu stawia ją dokładnie na końcu.
     * U góry procent drogi to kilkanaście pikseli i widoczny skok. Na dole ostatni procent jest już prawie przezroczysty.
     */
    fun keyboardArrived(shown: Float, target: Float): Boolean = abs(target - shown) < if (target > 0.5f) 0.001f else 0.01f

    /** Chowana karta kończy przy ostatnim procencie: jest już za krawędzią, a dopóki trwa ruch, zbiera dotyk. */
    fun arrived(state: State, goal: Float): Boolean =
        if (goal <= 0f) state.progress < 0.012f && state.speed <= 0f
        else abs(state.progress - goal) < 0.002f && abs(state.speed) < 0.05f
}

/**
 * Wspólny ruch okien nad pulpitem: ile rozmycia i cofnięcia oddać pulpitowi, które okno jest na wierzchu
 * i jak daleko zaszedł systemowy gest Wstecz.
 */
@Stable
internal class OverlayMotion {
    /** 0 = pulpit w pełni pod oknem, 1 = okno już go odsłoniło. */
    var homeRelease by mutableFloatStateOf(0f)

    /** null = nikt nie ciągnie; domknięcie okna zostawia je tam, gdzie doprowadził je palec. */
    var back by mutableStateOf<Float?>(null)

    /**
     * Ile okno jest zsunięte. Pulpit rysuje pod nim szkło, a miejsce okna bierze z układu, którego zmian Compose nie śledzi.
     * Rozmycie dochodzi do granicy wcześniej niż palec, więc bez tego szkło stawało w miejscu, a okno jechało dalej.
     */
    var glassShift by mutableFloatStateOf(0f)

    private val windows = mutableStateListOf<Any>()

    fun opened(key: Any) {
        if (key !in windows) windows += key
    }

    fun closed(key: Any) {
        windows -= key
    }

    fun isTop(key: Any): Boolean = windows.lastOrNull() === key

    /** Pod innym oknem nie ruszamy pulpitu, bo tamto dalej go zasłania. */
    fun ownsHome(key: Any): Boolean = windows.all { it === key }
}

internal val LocalOverlayMotion = staticCompositionLocalOf<OverlayMotion?> { null }

internal const val SHEET_EXIT_MS = 260

private const val TAG = "Nivert/Gesty"

/** Tyle czekamy na oddanie klawiatury przy zamykaniu, zanim schowa ją system. */
private const val HANDOVER_MS = 80L

/** Najdłużej tyle karta czeka na klawiaturę, która dojeżdża za nią. Zwykle to kilka klatek. */
private const val KEYBOARD_END_MS = 300L

/** Duże okna wjeżdżają i zjeżdżają same ([SwipeDownToDismissContainer]); tu tylko czekamy, aż skończą. */
internal val sheetEnter: EnterTransition = EnterTransition.None
internal val sheetExit: ExitTransition = fadeOut(tween(durationMillis = 60, delayMillis = SHEET_EXIT_MS - 60))

/** Wyszukiwarka idąca za palcem. 0 = schowana, 1 = otwarta. */
@Stable
internal class SearchPull(private val scope: CoroutineScope, private val view: View) {
    /** To, co widać. Dokąd zaszedł palec, mówi [goal]. */
    var progress by mutableFloatStateOf(0f)
        private set
    var goal = 0f
        private set
    private var speed = 0f
    private var pulling by mutableStateOf(false)
    val inTree by derivedStateOf { pulling || progress > 0f }

    /** Zamknięta przeciągnięciem w dół: znika w miejscu, zamiast wracać na górę. */
    var fading by mutableStateOf(false)
        private set

    private var motion: Job? = null
    private var ending: Job? = null
    private var fingerDown by mutableStateOf(false)

    /** Ile palec zsunął otwartą kartę i czy zsuwa z nią klawiaturę. */
    private var pulledDown = 0f
    private var draggingKeyboard = false

    /** Miejsce po odjeżdżającej klawiaturze, żeby karta nie rosła na oczach w trakcie zamykania. */
    var keptSpace by mutableIntStateOf(0)
        private set
    // Na Androidzie 11 emulator zawieszał rysowanie w trakcie takiego ruchu, więc tam klawiatura
    // wysuwa się po puszczeniu, jak na 10.
    private val keyboard =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) KeyboardPull(view, scope) {
            SearchMotion.keyboard(progress, pulledDown, keptSpace.toFloat())
        } else null

    /** Od Androida 12 klawiatura też idzie za palcem, więc pole musi mieć fokus od początku ruchu. */
    val focusWhilePulling: Boolean get() = keyboard != null

    /** W trakcie gestu to my wysuwamy klawiaturę, więc pole nie może jej pokazać samo. */
    val holdsKeyboard: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && keyboard != null && (fingerDown || keyboard.active)

    fun dragTo(value: Float) {
        ending?.cancel()
        val backAgain = !fingerDown && closing
        pulling = true
        fingerDown = true
        comeBack()
        // Pole ma już fokus, więc samo nie poprosi drugi raz o klawiaturę, która właśnie zjeżdża.
        if (backAgain && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) keyboard?.begin()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) keyboard?.target = value
        moveTo(value)
    }

    fun onFieldFocused() {
        if (fingerDown && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) keyboard?.begin()
    }

    /** Palec zsuwa otwartą kartę o [px]: klawiatura schodzi razem z nią, a cofnięta wraca. */
    fun pulledDown(px: Float) {
        pulledDown = px.coerceAtLeast(0f)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || keyboard == null || goal < 1f) return
        if (px > 0f && !draggingKeyboard) {
            val height = keyboardHeight()
            if (height <= 0) return
            draggingKeyboard = true
            keptSpace = maxOf(keptSpace, height)
            keyboard.grab()
        } else if (px <= 0f && draggingKeyboard) {
            draggingKeyboard = false
            keyboard.release(open = true)
            scope.launch {
                while (keyboard.active) withFrameNanos { }
                if (!draggingKeyboard && goal >= 1f) keptSpace = 0
            }
        }
    }

    private fun keyboardHeight(): Int =
        ViewCompat.getRootWindowInsets(view)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0

    fun fadeOnClose() {
        fading = true
    }

    /** Także gdy karta już zjechała, a klawiatura jeszcze dojeżdża. */
    private val closing: Boolean get() = goal == 0f && (inTree || holdsKeyboard)

    fun settle(open: Boolean) {
        ending?.cancel()
        val backAgain = open && !fingerDown && closing
        fingerDown = false
        if (!open && !inTree) return
        if (open) {
            comeBack()
            if (backAgain && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) keyboard?.begin()
        } else {
            val height = keyboardHeight()
            if (keptSpace == 0) keptSpace = height
            // Systemowe chowanie trwa dłużej niż ruch karty, więc klawiatura zjeżdża razem z nią.
            if (height > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) keyboard?.grab()
        }
        draggingKeyboard = false
        val following = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && keyboard?.release(open) == true
        if (!open && !following) hideKeyboard()
        moveTo(if (open) 1f else 0f)
        ending = scope.launch {
            motion?.join()
            // Klawiatura jest krok za kartą. Schowanie jej teraz przerwałoby ten ruch, a system zacząłby
            // własny od pełnej wysokości: znikała, wyskakiwała cała i chowała się drugi raz.
            if (following) withTimeoutOrNull(KEYBOARD_END_MS) { while (keyboard?.active == true) withFrameNanos { } }
            pulling = false
            if (!open) {
                keptSpace = 0
                pulledDown = 0f
            }
            // System potrafi pokazać klawiaturę z opóźnieniem, już po schowaniu wyszukiwarki.
            if (!open) {
                hideKeyboard()
                delay(400)
                hideKeyboard()
            }
        }
    }

    /** Karta gasnąca w miejscu zaczyna od nowa z góry, zamiast tam przeskoczyć. */
    private fun comeBack() {
        keptSpace = 0
        pulledDown = 0f
        if (!fading) return
        fading = false
        progress = 0f
        speed = 0f
    }

    private fun moveTo(value: Float) {
        goal = value
        if (motion?.isActive == true) return
        motion = scope.launch {
            // Wyłączone animacje w systemie: od razu na miejsce.
            val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val next = if (scale <= 0f) SearchMotion.State(goal, 0f)
                else SearchMotion.step(SearchMotion.State(progress, speed), goal, (now - last) / 1e9f / scale)
                last = now
                val done = SearchMotion.arrived(next, goal)
                progress = if (done) goal else next.progress.coerceIn(0f, 1f)
                speed = if (done) 0f else next.speed
                if (done) break
            }
        }
    }

    private fun hideKeyboard() {
        ViewCompat.getWindowInsetsController(view)?.hide(WindowInsetsCompat.Type.ime())
        // Klawiatura, o którą pole dopiero poprosiło, nie jest jeszcze widoczna i powyższe ją pomija.
        // Usługa klawiatury wykonuje prośby po kolei, więc ta odwołuje spóźnione pokazanie.
        view.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
    }
}

/** Wysokość klawiatury z ostatniego razu: karta wyszukiwania od razu ma miejsce, zamiast kurczyć się na oczach. */
internal object KeyboardHeight {
    private var px = 0
    private var orientation = 0

    fun remember(height: Int, screenOrientation: Int) {
        px = height
        orientation = screenOrientation
    }

    fun forOrientation(screenOrientation: Int): Int = if (orientation == screenOrientation) px else 0
}

/**
 * Klawiatura wysuwana palcem. System oddaje ją z opóźnieniem (zwłaszcza za pierwszym razem),
 * dlatego goni kartę płynnie, zamiast wskakiwać. Gdy jej nie odda, po puszczeniu pokazuje się zwyczajnie.
 */
@RequiresApi(Build.VERSION_CODES.R)
private class KeyboardPull(
    private val view: View,
    private val scope: CoroutineScope,
    /** Gdzie jest karta: klawiatura jedzie z nią, a nie osobno. */
    private val card: () -> Float
) {
    var target = 0f
    private var starting by mutableStateOf(false)
    private var started = false
    private var released = false

    /** Wysuwana od zera, a nie zsuwana z ekranu. */
    private var opening = false
    private var request by mutableStateOf<CancellationSignal?>(null)
    private var controller: WindowInsetsAnimationController? = null

    val active: Boolean get() = starting || request != null

    private fun show() {
        view.windowInsetsController?.show(WindowInsets.Type.ime())
    }

    private inner class Listener(private val signal: CancellationSignal) : WindowInsetsAnimationControlListener {
        override fun onReady(ready: WindowInsetsAnimationController, types: Int) {
            if (request !== signal) {
                ready.finish(released && target > 0.5f)
                return
            }
            controller = ready
            Log.d(TAG, "klawiatura przejęta, wysokość ${ready.shownStateInsets.bottom}")
            // Od razu na miejsce: czekając na pierwszą klatkę, system pokazałby ją tam, gdzie sam ją postawił.
            val full = ready.shownStateInsets.bottom
            val reported = if (full > 0) (ready.currentInsets.bottom.toFloat() / full).coerceIn(0f, 1f) else 0f
            val start = SearchMotion.keyboardStart(reported, card(), opening)
            place(ready, start)
            scope.launch { follow(ready, start) }
        }

        /**
         * System zgłasza koniec od razu, a schowaną klawiaturę zdejmuje dopiero pod koniec klatki. Każde „schowaj”
         * wysłane w tym czasie kasuje kończony ruch: klawiatura wracała cała na jedną klatkę i chowała się drugi raz.
         * Dlatego aż do następnych klatek dalej jest nasza.
         */
        override fun onFinished(done: WindowInsetsAnimationController) {
            if (target > 0.5f) return clear()
            scope.launch {
                repeat(2) { withFrameNanos { } }
                if (request !== signal) return@launch
                clear()
                // Wyszukiwarkę otwarto w tym czasie ponownie, a prośby o klawiaturę czekały.
                if (target > 0.5f) if (released) show() else begin()
            }
        }

        override fun onCancelled(cancelled: WindowInsetsAnimationController?) {
            if (request !== signal) return
            clear()
            Log.d(TAG, "klawiatura odebrana, puszczone=$released cel=$target")
            // System jest właśnie w środku odbierania klawiatury. Od Androida 17 nowa prośba w tym miejscu wywraca
            // aplikację, więc wysyłamy ją dopiero, gdy skończy.
            view.post {
                if (active) return@post
                // Bez kontroli klawiatura wyskoczyłaby cała przy ledwo ruszonym palcu, więc czeka na jego puszczenie.
                if (released && target > 0.5f) show()
                else view.windowInsetsController?.hide(WindowInsets.Type.ime())
            }
        }

        private fun clear() {
            if (request === signal) {
                request = null
                controller = null
            }
        }
    }

    fun begin() {
        started = true
        released = false
        if (active) return
        opening = true
        starting = true
        scope.launch {
            // Pole musi najpierw połączyć się z klawiaturą, inaczej system odmówi.
            repeat(2) { withFrameNanos { } }
            starting = false
            when {
                !released -> takeControl()
                target > 0.5f -> show()
            }
        }
    }

    /** Przejmuje widoczną klawiaturę, żeby zsunąć ją palcem. */
    fun grab() {
        started = true
        released = false
        target = 1f
        if (active) return
        opening = false
        takeControl()
    }

    private fun takeControl() {
        Log.d(TAG, "prośba o klawiaturę, cel=$target")
        val insets = view.windowInsetsController ?: return
        val signal = CancellationSignal()
        request = signal
        insets.controlWindowInsetsAnimation(WindowInsets.Type.ime(), -1, null, signal, Listener(signal))
    }

    /** Prawda, gdy klawiatura sama dojedzie do końca razem z kartą. */
    fun release(open: Boolean): Boolean {
        if (!started) return false
        started = false
        released = true
        target = if (open) 1f else 0f
        if (starting) return false
        val signal = request
        when {
            signal == null -> if (open) show()
            controller != null -> return true
            // System oddaje widoczną klawiaturę zwykle w następnej klatce. Schowanie jej tu od razu odebrałoby ją karcie.
            !open -> {
                scope.launch {
                    delay(HANDOVER_MS)
                    if (request === signal && controller == null) {
                        drop(signal)
                        if (target < 0.5f) view.windowInsetsController?.hide(WindowInsets.Type.ime())
                    }
                }
                return true
            }
            else -> scope.launch {
                delay(500)
                if (request === signal && controller == null) {
                    drop(signal)
                    if (target > 0.5f) show()
                }
            }
        }
        return false
    }

    private fun drop(signal: CancellationSignal) {
        request = null
        signal.cancel()
    }

    private suspend fun follow(ready: WindowInsetsAnimationController, start: Float) {
        var shown = start
        var last = withFrameNanos { it }
        while (!ready.isFinished && !ready.isCancelled) {
            val now = withFrameNanos { it }
            shown = SearchMotion.follow(shown, card(), (now - last) / 1e9f)
            last = now
            if (!ready.isReady || ready.isFinished || ready.isCancelled) continue
            if (released && SearchMotion.keyboardArrived(shown, target)) {
                ready.finish(target > 0.5f)
                return
            }
            place(ready, shown)
        }
    }

    private fun place(ready: WindowInsetsAnimationController, shown: Float) {
        val from = ready.hiddenStateInsets
        val to = ready.shownStateInsets
        val bottom = from.bottom + (to.bottom - from.bottom) * shown
        ready.setInsetsAndAlpha(android.graphics.Insets.of(to.left, to.top, to.right, bottom.toInt()), (shown * 6f).coerceIn(0f, 1f), shown.coerceIn(0f, 1f))
    }
}
