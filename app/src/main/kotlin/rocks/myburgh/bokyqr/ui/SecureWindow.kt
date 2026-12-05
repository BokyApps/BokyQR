package rocks.myburgh.bokyqr.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.SecureFlagPolicy
import rocks.myburgh.bokyqr.R
import java.util.WeakHashMap

/** Unwraps the activity a composable is hosted in, however many wrappers are in the way. */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private object SecureWindowRegistry {
    private val lock = Any()
    private val counts = WeakHashMap<Window, Int>()

    fun acquire(window: Window) = synchronized(lock) {
        val next = (counts[window] ?: 0) + 1
        counts[window] = next
        if (next == 1) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    fun release(window: Window) = synchronized(lock) {
        val current = counts[window] ?: return@synchronized
        val next = current - 1
        if (next <= 0) {
            counts.remove(window)
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            counts[window] = next
        }
    }
}

/**
 * Keeps the window out of screenshots, screen recordings and the recent-apps thumbnail while this
 * composable is on screen, and only then.
 *
 * Reference-counted per [Window] so overlapping secure surfaces (for example, `ResultSheet` opened
 * over `HistoryScreen` or `BatchSheet`) never clear `FLAG_SECURE` while an underlying secure
 * screen is still visible.
 *
 * Whether the flag is applied at all is the `screenshot_protection` boolean: true in `src/main`,
 * overridden to false in `src/debug` so a debug build can capture these screens for the store
 * listings. No shipped build loses the protection — debug APKs are never distributed, see the
 * "Certificates: what is trusted" section of README.md.
 */
@Composable
internal fun SecureWindow() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val window = context.findActivity()?.window
        val secure = context.resources.getBoolean(R.bool.screenshot_protection)
        if (secure && window != null) SecureWindowRegistry.acquire(window)
        onDispose {
            if (secure && window != null) SecureWindowRegistry.release(window)
        }
    }
}

/**
 * Returns [ModalBottomSheetProperties] enforcing `FLAG_SECURE` on the bottom sheet's own `Dialog`
 * window whenever `screenshot_protection` is enabled.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberSheetSecureProperties(): ModalBottomSheetProperties {
    val context = LocalContext.current
    return remember(context) {
        val secure = context.resources.getBoolean(R.bool.screenshot_protection)
        ModalBottomSheetProperties(
            securePolicy = if (secure) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit,
        )
    }
}