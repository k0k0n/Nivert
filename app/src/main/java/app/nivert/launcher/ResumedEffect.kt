package app.nivert.launcher

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.DisposableEffectResult
import androidx.compose.runtime.DisposableEffectScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** Czujnik działa tylko wtedy, gdy launcher jest na wierzchu, więc w tle nie zużywa baterii. */
internal fun DisposableEffectScope.whileResumed(context: Context, start: () -> Unit, stop: () -> Unit): DisposableEffectResult {
    val lifecycle = (context as? ComponentActivity)?.lifecycle
    val observer = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_RESUME -> start()
            Lifecycle.Event.ON_PAUSE -> stop()
            else -> Unit
        }
    }
    if (lifecycle != null) {
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
    } else {
        start()
    }
    return onDispose {
        lifecycle?.removeObserver(observer)
        stop()
    }
}
