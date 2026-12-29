package app.dazzit.player.dap

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import app.dazzit.player.MainActivity
import kotlin.math.roundToInt

/** A window owns its focus and any control currently consuming wheel turns. */
internal class DapWindow(
    val view: View,
    private val input: InputModeManager,
    private val focus: FocusManager,
    private val dismiss: (() -> Unit)?,
    val menu: Boolean,
) {
    var target: ((Action) -> Boolean)? = null
    var forwarding = false
        private set
    private val rect = Rect()
    private val density = view.resources.displayMetrics.density
    private fun outline(color: Int, dp: Float) = GradientDrawable().apply {
        setColor(Color.TRANSPARENT)
        cornerRadius = 8f * density
        setStroke((dp * density).roundToInt(), color)
    }
    private val ring by lazy {
        LayerDrawable(arrayOf(outline(Color.BLACK, 4f), outline(Color.WHITE, 2f)))
    }
    private var showing = false

    // AndroidComposeView reports the focused Compose node in view coordinates.
    // A single overlay follows even clipped, scrolling or transformed controls.
    fun updateRing(keys: Boolean) {
        val visible = keys && view.hasWindowFocus() && !view.isInTouchMode && hasTarget()
        if (visible) {
            rect.inset(1, 1)
            if (ring.bounds != rect) ring.bounds = rect
        }
        if (showing == visible) return
        showing = visible
        if (visible) view.overlay.add(ring) else view.overlay.remove(ring)
    }

    private fun hasTarget(): Boolean {
        if (!view.hasFocus()) return false
        view.getFocusedRect(rect)
        return !rect.isEmpty && (rect.width() < view.width || rect.height() < view.height)
    }

    fun enter() {
        input.requestInputMode(InputMode.Keyboard)
        if (!hasTarget()) focus.moveFocus(FocusDirection.Next)
    }

    fun forward(event: KeyEvent): Boolean {
        forwarding = true
        return try { view.dispatchKeyEvent(event) } finally { forwarding = false }
    }

    fun navigate(action: Action, back: () -> Unit) {
        if (action == Action.BACK) {
            if (target?.invoke(action) != true) (dismiss ?: back)()
            return
        }
        val initial = view.isInTouchMode || !hasTarget()
        input.requestInputMode(InputMode.Keyboard)
        if (initial) {
            if (!hasTarget()) focus.moveFocus(FocusDirection.Next)
            // Entering keyboard mode may itself focus the first item.
            if (action != Action.SELECT) return
        }
        if (target?.invoke(action) == true) return
        when (action) {
            Action.EARLIER -> focus.moveFocus(FocusDirection.Previous)
            Action.LATER -> focus.moveFocus(FocusDirection.Next)
            Action.SELECT -> {
                forward(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
                forward(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
            }
            else -> Unit
        }
    }
}

internal val LocalDapMenu = compositionLocalOf { false }

/** Install once inside each Compose root. Popups have no Window.Callback. */
@Composable
internal fun BindDapWindow(
    dismiss: (() -> Unit)? = null,
    menu: Boolean = LocalDapMenu.current,
    popup: Boolean = false,
): Modifier {
    val activity = LocalActivity.current as? MainActivity ?: return Modifier
    val view = LocalView.current
    val input = LocalInputModeManager.current
    val focus = LocalFocusManager.current
    val latestDismiss by rememberUpdatedState(dismiss)
    val surface = remember(view, menu) {
        DapWindow(view, input, focus, if (dismiss == null) null else ({ latestDismiss?.invoke() }), menu)
    }
    val main = dismiss == null
    DisposableEffect(surface) {
        activity.dapWindows[view] = surface
        if (main) activity.mainDapWindow = surface
        val window = if (main || popup) null else (view.parent as? DialogWindowProvider)?.window
        val original = window?.callback
        val wrapper = original?.let { delegate ->
            object : Window.Callback by delegate {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean =
                    activity.routeDap(surface, event) || delegate.dispatchKeyEvent(event)
            }
        }
        if (wrapper != null) window?.callback = wrapper

        val observer = view.viewTreeObserver
        val draw = ViewTreeObserver.OnPreDrawListener {
            surface.updateRing(activity.dapKeys.value)
            true
        }
        val touch = ViewTreeObserver.OnTouchModeChangeListener { touching ->
            if (touching && activity.dapKeys.value) {
                activity.dapKeys.value = false
                surface.updateRing(false)
            }
        }
        val change = ViewTreeObserver.OnWindowFocusChangeListener { gained ->
            if (!gained) {
                activity.dapControls.clear()
                surface.updateRing(false)
            } else if (!menu && activity.dapControls.enabled() && !activity.dapControls.isNavMode()) {
                // Apps and the quick menu borrow navigation while in Media.
                activity.dapKeys.value = false
            } else if (activity.dapKeys.value) {
                surface.enter()
                view.invalidate()
            }
        }
        observer.addOnPreDrawListener(draw)
        observer.addOnTouchModeChangeListener(touch)
        observer.addOnWindowFocusChangeListener(change)
        // Fallback for a popup opened by touch before it has a focused child.
        if (popup) view.setOnKeyListener { _, _, event ->
            !surface.forwarding && activity.routeDap(surface, event)
        }
        if (!main && (activity.dapKeys.value || (popup && activity.dapControls.enabled()))) view.post {
            if (view.isAttachedToWindow && view.hasWindowFocus()) surface.enter()
        }
        onDispose {
            if (popup) view.setOnKeyListener(null)
            if (window != null && wrapper != null && window.callback === wrapper) window.callback = original
            val current = if (observer.isAlive) observer else view.viewTreeObserver
            current.removeOnPreDrawListener(draw)
            current.removeOnTouchModeChangeListener(touch)
            current.removeOnWindowFocusChangeListener(change)
            surface.updateRing(false)
            activity.dapWindows.remove(view)
            if (main) activity.mainDapWindow = null
        }
    }
    return if (!popup) Modifier else Modifier.onPreviewKeyEvent {
        !surface.forwarding && activity.routeDap(surface, it.nativeKeyEvent)
    }
}

@Composable
internal fun usingDapKeys(): Boolean =
    (LocalActivity.current as? MainActivity)?.dapKeys?.value == true

/** Use before the control's focus target. Never attach two focus stops to one button. */
internal fun Modifier.dapTarget(handle: (Action) -> Boolean): Modifier = composed {
    val activity = LocalActivity.current as? MainActivity ?: return@composed this
    val view = LocalView.current
    val latest by rememberUpdatedState(handle)
    val callback = remember { { action: Action -> latest(action) } }
    fun release() {
        activity.dapWindows[view]?.let { if (it.target === callback) it.target = null }
    }
    DisposableEffect(view) { onDispose { release() } }
    onFocusChanged { state ->
        if (state.isFocused) activity.dapWindows[view]?.target = callback else release()
    }
}

internal fun Modifier.dapButton(onClick: () -> Unit): Modifier = composed {
    if (!usingDapKeys()) return@composed this
    dapTarget { action ->
        if (action == Action.SELECT) onClick()
        action == Action.SELECT
    }.focusable()
}

/** A virtual deck has one focus stop. At either end, resume ordinary traversal.
 * Reverse skips the rest so a long collection never traps the user. */
internal fun Modifier.dapCollection(
    count: Int,
    index: Int,
    onMove: (Int) -> Unit,
    onOpen: (Int) -> Unit,
): Modifier = composed {
    if (!usingDapKeys() || count <= 0) return@composed this
    val focus = LocalFocusManager.current
    // Detents may arrive several times before Compose presents the next index.
    var cursor by remember(count, index) { mutableIntStateOf(index) }
    dapTarget { action ->
        when (action) {
            Action.SELECT -> { onOpen(cursor); true }
            Action.BACK -> { focus.moveFocus(FocusDirection.Next); true }
            Action.EARLIER, Action.LATER -> {
                val next = nextTarget(cursor, if (action == Action.LATER) 1 else -1, count)
                if (next != null) {
                    cursor = next
                    onMove(next)
                }
                next != null
            }
            else -> false
        }
    }.focusable().focusProperties { canFocus = false }
}

/** Coalesce scrolling, never key events. Snap the last focused row into view
 * once per composition, including space reserved for floating controls. */
internal fun Modifier.dapScroll(
    state: ScrollableState,
    bottom: Dp = 0.dp,
    horizontal: Boolean = false,
): Modifier = composed {
    if (!usingDapKeys()) return@composed this
    var viewport by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var child by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val inset = with(LocalDensity.current) { bottom.toPx() }
    LaunchedEffect(state, viewport, child, inset) {
        val parent = viewport ?: return@LaunchedEffect
        val item = child ?: return@LaunchedEffect
        if (!parent.isAttached || !item.isAttached) return@LaunchedEffect
        val bounds = parent.localBoundingBoxOf(item, clipBounds = false)
        val delta = if (horizontal) revealDelta(bounds.left, bounds.right, parent.size.width.toFloat())
            else revealDelta(bounds.top, bounds.bottom, parent.size.height - inset)
        if (delta != 0f) state.scrollBy(delta)
    }
    onGloballyPositioned { viewport = it }.onFocusedBoundsChanged { child = it }
}
