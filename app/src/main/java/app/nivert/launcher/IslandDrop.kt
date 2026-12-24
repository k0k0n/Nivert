package app.nivert.launcher

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Ruch i kształt wyspy bez Compose, żeby dało się je testować. Wyspa zawsze jest
// zaokrąglonym prostokątem i płynnie rośnie w kartę, a druga bańka to kółko wysuwane zza jej końca.

internal fun islandMix(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

internal fun islandRamp(value: Float, from: Float, to: Float): Float = ((value - from) / (to - from)).coerceIn(0f, 1f)

/** Jak [islandRamp], ale z łagodnym początkiem i końcem. */
internal fun islandSmooth(value: Float, from: Float, to: Float): Float {
    val t = islandRamp(value, from, to)
    return t * t * (3f - 2f * t)
}

internal object IslandPlacement {
    /** Odstęp od środka paska stanu: połowa ikony (albo aparatu) i trochę powietrza. */
    private const val BELOW_BAR_CENTER = 19.5f
    private const val BELOW_CAMERA = 8f
    private const val BELOW_BAR = 4f

    /**
     * Górna krawędź pigułki w dp. W wysokim pasku stanu ikony i aparat kończą się dużo wyżej niż sam pasek,
     * więc wyspa może wejść w jego pusty dół. W niskim pasku zostaje tuż pod nim.
     */
    fun pillTop(statusBar: Float, cameraBottom: Float?): Float {
        // Producenci często podają zamiast otworu prostokąt aż do końca paska: wtedy nic nie mówi o aparacie.
        val camera = cameraBottom?.takeUnless { statusBar >= 44f && it >= statusBar * 0.85f } ?: 0f
        return min(statusBar + BELOW_BAR, max(statusBar / 2f + BELOW_BAR_CENTER, camera + BELOW_CAMERA))
    }
}

/** Jedna zaokrąglona bryła: środek w poziomie, góra, rozmiar i zaokrąglenie rogów. */
internal class IslandBlob {
    var centerX = 0f
    var top = 0f
    var width = 0f
    var height = 0f
    var radius = 0f

    fun set(centerX: Float, top: Float, width: Float, height: Float, radius: Float) {
        this.centerX = centerX
        this.top = top
        this.width = width
        this.height = height
        this.radius = radius
    }

    val isVisible: Boolean get() = width > 1f && height > 1f
}

/** Wymiary jednej klatki w pikselach. [dp] to gęstość ekranu. */
internal class IslandDimens(
    val dp: Float,
    val screenWidth: Float,
    val pillWidth: Float,
    val pillHeight: Float,
    val cardWidth: Float,
    val cardHeight: Float
)

internal class IslandSpring {
    var value = 0f
        private set
    var velocity = 0f
        private set
    var target = 0f

    /** [response] to czas jednego wahnięcia w sekundach. */
    fun step(response: Float, damping: Float, dt: Float) {
        val omega = 2f * PI.toFloat() / response
        velocity += (omega * omega * (target - value) - 2f * damping * omega * velocity) * dt
        value += velocity * dt
    }

    val moving: Boolean get() = abs(target - value) > 0.0008f || abs(velocity) > 0.008f

    fun rest() {
        value = target
        velocity = 0f
    }

    fun reset() {
        value = 0f
        velocity = 0f
        target = 0f
    }
}

internal class IslandDrop {
    /** Kółko wychodzi spod aparatu. */
    val appear = IslandSpring()

    /** Kółko -> pigułka. */
    val spread = IslandSpring()

    /** Druga aktywność wysuwa się zza prawego końca pigułki. */
    val bubble = IslandSpring()

    /** Rozwijanie karty, głównie wysokość. */
    val fall = IslandSpring()

    /** To samo z lekkim opóźnieniem, głównie szerokość. */
    val open = IslandSpring()

    /** Z czego wyrosła karta (i do czego wróci): z małej bańki albo z pigułki. */
    var fromBubble = false
        private set

    val pill = IslandBlob()
    val bubbleBlob = IslandBlob()

    /** Wielkość i krycie bańki, gdy się wysuwa: kształt i ikona zmieniają się razem. */
    val bubbleScale: Float get() = islandMix(0.4f, 1f, bubble.value.coerceIn(0f, 1f))
    val bubbleAlpha: Float get() = islandRamp(bubble.value, 0.05f, 0.45f)

    /** Pigułka gaśnie w miejscu, gdy zakrywa ją karta wyrastająca z bańki. */
    val pillAlpha: Float get() = if (fromBubble) 1f - islandSmooth(fall.value, 0.05f, 0.4f) else 1f

    /** Treść pigułki i karty. Zachodzą na siebie, więc wyspa ani przez chwilę nie jest pusta. */
    val compactAlpha: Float get() = islandRamp(spread.value, 0.6f, 0.9f) * (1f - islandSmooth(fall.value, 0.06f, 0.44f))
    val cardAlpha: Float get() = islandSmooth(open.value, 0.02f, 0.40f)

    val cardVisible: Boolean get() = fall.value > 0.001f || open.value > 0.001f
    val hidden: Boolean get() = appear.value <= 0.004f && !cardVisible

    /** Jedna klatka. Zwraca false, gdy wszystko stoi. */
    fun step(dt: Float, visible: Boolean, expanded: Boolean, hasBubble: Boolean, fromBubble: Boolean): Boolean {
        repeat(SUBSTEPS) { substep(dt * TEMPO / SUBSTEPS, visible, expanded, hasBubble, fromBubble) }
        val springs = arrayOf(appear, spread, bubble, fall, open)
        val moving = springs.any { it.moving }
        if (!moving) springs.forEach { it.rest() }
        return moving
    }

    private fun substep(dt: Float, visible: Boolean, expanded: Boolean, hasBubble: Boolean, wantsBubble: Boolean) {
        // Pochodzenie karty zmienia się tylko wtedy, gdy tego nie widać: w spoczynku albo przy pełnej karcie.
        val fullCard = fall.value > 0.97f && open.value > 0.97f
        if (fall.value < 0.02f || fullCard) fromBubble = wantsBubble && hasBubble

        val opening = expanded && visible && spread.value > 0.9f && (!fromBubble || bubble.value > 0.9f)
        // Obie sprężyny ruszają razem, a druga jest tylko wolniejsza. Gdy czekała na pierwszą, karta w połowie
        // zwalniała i dostawała drugiego kopa.
        fall.target = if (opening) 1f else 0f
        open.target = fall.target
        if (opening) {
            fall.step(0.60f, CARD_BOUNCE, dt)
            open.step(0.70f, CARD_BOUNCE, dt)
        } else {
            fall.step(0.52f, 1f, dt)
            open.step(0.47f, 1f, dt)
        }

        val busy = fall.value > 0.03f
        if (visible || busy) {
            appear.target = 1f
            if (appear.value > 0.80f) spread.target = 1f
        } else {
            spread.target = 0f
            if (spread.value < 0.06f) appear.target = 0f
        }
        if (appear.target > 0f) appear.step(0.36f, 0.85f, dt) else appear.step(0.30f, 0.95f, dt)
        if (spread.target > 0f) spread.step(0.48f, BOUNCE, dt) else spread.step(0.38f, 0.95f, dt)

        if (hasBubble && visible && spread.value > 0.9f && (fromBubble || !(expanded || busy))) {
            bubble.target = 1f
        } else if (!(fromBubble && busy)) {
            bubble.target = 0f
        }
        if (bubble.target > 0f) bubble.step(0.52f, 0.72f, dt) else bubble.step(0.40f, 1f, dt)
    }

    /** Pigułka zniknęła pod palcem: następna wyrasta od nowa. */
    fun reset() = listOf(appear, spread, bubble, fall, open).forEach { it.reset() }

    fun layout(d: IslandDimens) {
        val r = d.pillHeight / 2f
        val gap = GAP * d.dp
        val a = appear.value.coerceAtLeast(0f)
        val out = bubble.value.coerceIn(0f, 1.1f) * islandRamp(spread.value, 0.5f, 1f)
        val pillCenter = d.screenWidth / 2f - (gap + d.pillHeight) / 2f * out
        val spreadIn = islandRamp(spread.value, 0f, 1f)
        val dot = d.pillHeight * a
        pill.set(
            centerX = pillCenter,
            top = islandMix(-7f * d.dp, 0f, islandRamp(spread.value, 0f, 0.6f)),
            width = islandMix(dot, d.pillWidth, spread.value).coerceAtLeast(0f),
            height = islandMix(dot, d.pillHeight, spreadIn),
            radius = r
        )
        if (bubble.value > 0.02f) {
            val size = d.pillHeight * bubbleScale
            // Startuje schowana pod prawym końcem pigułki.
            bubbleBlob.set(
                centerX = pillCenter + pill.width / 2f - r + (gap + d.pillHeight) * out,
                top = (d.pillHeight - size) / 2f,
                width = size,
                height = size,
                radius = r
            )
        } else {
            bubbleBlob.set(pillCenter, 0f, 0f, 0f, r)
        }

        val g = fall.value
        if (abs(g) <= 0.001f) return
        grow(if (fromBubble && bubbleBlob.isVisible) bubbleBlob else pill, d)
    }

    /** Rośnie jednym ruchem jako zaokrąglony prostokąt: wysokość lekko wyprzedza szerokość. */
    private fun grow(blob: IslandBlob, d: IslandDimens) {
        val g = fall.value
        val s = open.value
        val across = 0.55f * g + 0.45f * s
        val down = 0.80f * g + 0.20f * s
        blob.set(
            centerX = islandMix(blob.centerX, d.screenWidth / 2f, islandRamp(across, 0f, 1f)),
            top = 0f,
            width = islandMix(blob.width, d.cardWidth, across).coerceIn(0f, d.screenWidth),
            height = max(d.pillHeight * 0.9f, islandMix(blob.height, d.cardHeight, down)),
            radius = islandMix(d.pillHeight / 2f, CARD_RADIUS * d.dp, islandRamp(g, 0f, 1f))
        )
    }

    companion object {
        const val CARD_RADIUS = 34f
        const val GAP = 6f

        /** Tempo całej wyspy. Czasy sprężyn są z makiety, a ruch trwa o 25% krócej i ma ten sam kształt. */
        private const val TEMPO = 1f / 0.75f

        /** Odbicie 45 z makiety jako tłumienie sprężyn. */
        private const val BOUNCE = 0.725f
        private const val CARD_BOUNCE = 0.86f
        private const val SUBSTEPS = 8
    }
}
