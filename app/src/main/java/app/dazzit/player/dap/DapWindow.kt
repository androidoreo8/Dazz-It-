package app.dazzit.player.dap

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import app.dazzit.player.ui.wheel.WheelText
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.dazzit.player.PlayerActivity
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/** A window owns its focus and any control currently consuming wheel turns. */
internal class DapWindow(
    val view: View,
    private val input: InputModeManager,
    private val focus: FocusManager,
    private val keyboard: SoftwareKeyboardController?,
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
    private var turns = 0

    /** Where the ring was last drawn, before any clipping to the screen. */
    var place: Rect? = null
        private set

    // AndroidComposeView reports the focused Compose node in view coordinates.
    // A single overlay follows even clipped, scrolling or transformed controls.
    fun updateRing(keys: Boolean) {
        var visible = keys && view.hasWindowFocus() && !view.isInTouchMode && hasTarget()
        if (visible) {
            if (place != rect) place = Rect(rect)
            // Keep all four sides on screen when a control hangs over the edge.
            visible = rect.intersect(0, 0, view.width, view.height)
        }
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

    /** True when something was already visibly focused, so a key may act on it. */
    fun enter(first: FocusDirection = FocusDirection.Next): Boolean {
        val ready = !view.isInTouchMode && hasTarget()
        input.requestInputMode(InputMode.Keyboard)
        // Entering keyboard mode may itself focus the first item.
        if (!hasTarget()) {
            focus.moveFocus(first)
            hushKeyboard()
        }
        return ready
    }

    /** Passing over a text field must not open the keyboard. Center does. */
    private fun hushKeyboard() {
        if (view.onCheckIsTextEditor()) keyboard?.hide()
    }

    /** Jumps to the last control in the window, which is the tab bar on the main pages. */
    fun toLast(): Boolean {
        input.requestInputMode(InputMode.Keyboard)
        val from = if (hasTarget()) Rect(rect) else null
        // Without this Android hands focus straight back to the first control.
        val parent = view.parent as? ViewGroup
        val rule = parent?.descendantFocusability
        parent?.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        focus.clearFocus(true)
        if (parent != null && rule != null) parent.descendantFocusability = rule
        focus.moveFocus(FocusDirection.Previous)
        hushKeyboard()
        return hasTarget() && rect != from
    }

    /** How far two controls differ in position and size, in dp. */
    private fun gap(a: Rect, left: Float, top: Float, width: Int, height: Int): Float =
        (abs(a.left - left) + abs(a.top - top) + abs(a.width() - width) + abs(a.height() - height)) / density

    private fun focusAt(spot: Rect): Boolean {
        val owner = (view as? RootForTest)?.semanticsOwner ?: return false
        val match = owner.getAllSemanticsNodes(mergingEnabled = false)
            .map { node ->
                val at = node.positionInRoot
                node to gap(spot, at.x, at.y, node.size.width, node.size.height)
            }
            .filter { (node, gap) -> gap < 32f && SemanticsActions.RequestFocus in node.config }
            .minByOrNull { it.second }?.first ?: return false
        if (match.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke() != true) return false
        hushKeyboard()
        view.invalidate()
        return true
    }

    /** Puts focus back on [spot] once the page that held [leaving] is gone. Any key press wins. */
    suspend fun returnTo(spot: Rect, leaving: Rect?) {
        val started = turns
        repeat(20) {
            delay(50L)
            if (turns != started || view.isInTouchMode) return
            val settled = hasTarget() && (rect == leaving ||
                gap(spot, rect.left.toFloat(), rect.top.toFloat(), rect.width(), rect.height()) < 32f)
            if (!settled) focusAt(spot)
        }
    }

    private fun focused(merged: Boolean, wanted: (SemanticsNode) -> Boolean = { true }): SemanticsNode? {
        val owner = (view as? RootForTest)?.semanticsOwner ?: return null
        return owner.getAllSemanticsNodes(mergingEnabled = merged)
            .firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true && wanted(it) }
    }

    /** The text field the ring is on, if any, for the wheel letter picker. */
    fun textField(): WheelText? {
        if (view.isInTouchMode) return null
        val typable = { node: SemanticsNode -> SemanticsActions.SetText in node.config }
        val node = focused(false, typable) ?: focused(true, typable) ?: return null
        val set = node.config.getOrNull(SemanticsActions.SetText)?.action ?: return null
        val secret = SemanticsProperties.Password in node.config
        val text = if (secret) "" else node.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        val done = node.config.getOrNull(SemanticsActions.OnImeAction)?.action
        return WheelText(text, secret, set = { set(AnnotatedString(it)) }, done = { done?.invoke() })
    }

    /** Opens what a long press would: the control's own menu. False when it has none. */
    fun itemMenu(): Boolean {
        turns++
        if (target?.invoke(Action.ITEM_MENU) == true || target?.invoke(Action.RADIAL_MENU) == true) return true
        if (view.isInTouchMode) return false
        val held = { node: SemanticsNode -> SemanticsActions.OnLongClick in node.config }
        val node = focused(true, held) ?: return false
        return node.config.getOrNull(SemanticsActions.OnLongClick)?.action?.invoke() == true
    }

    fun forward(event: KeyEvent): Boolean {
        forwarding = true
        return try { view.dispatchKeyEvent(event) } finally { forwarding = false }
    }

    fun navigate(action: Action, steps: Int = 1, back: () -> Unit) {
        turns++
        if (action == Action.BACK) {
            if (target?.invoke(action) == true) return
            val typing = view.onCheckIsTextEditor() && ViewCompat.getRootWindowInsets(view)
                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
            if (typing) keyboard?.hide() else (dismiss ?: back)()
            return
        }
        val first = if (action == Action.EARLIER) FocusDirection.Previous else FocusDirection.Next
        // The first press only shows where focus is. Center must never press something unseen,
        // except a control that fills the window and so has no ring.
        if (!enter(first) && (action != Action.SELECT || hasTarget())) {
            hushKeyboard()
            return
        }
        // Forward leaves the collection's virtual cursor alone. Traverse
        // actual Compose focus stops inside the current window instead.
        if (action != Action.NEXT_REGION && target?.invoke(action) == true) return
        when (action) {
            Action.EARLIER, Action.LATER, Action.NEXT_REGION -> {
                repeat(steps.coerceAtLeast(1)) { focus.moveFocus(first) }
                hushKeyboard()
            }
            Action.SELECT -> if (view.onCheckIsTextEditor()) keyboard?.show() else {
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
    val activity = LocalActivity.current as? PlayerActivity ?: return Modifier
    val view = LocalView.current
    val input = LocalInputModeManager.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val latestDismiss by rememberUpdatedState(dismiss)
    val surface = remember(view, menu) {
        DapWindow(view, input, focus, keyboard, if (dismiss == null) null else ({
            // The dialog's own Back steps through pages inside a sheet and respects its rules.
            val owner = if (popup) null else view.findViewTreeOnBackPressedDispatcherOwner()
            if (owner != null) owner.onBackPressedDispatcher.onBackPressed() else latestDismiss?.invoke()
        }), menu)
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

                // Kotlin delegation skips Java default methods.
                override fun onProvideKeyboardShortcuts(
                    data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int,
                ) = delegate.onProvideKeyboardShortcuts(data, menu, deviceId)

                override fun onPointerCaptureChanged(hasCapture: Boolean) =
                    delegate.onPointerCaptureChanged(hasCapture)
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

/** Remembers the focused control of each [page] and returns to it when [restore] is set. */
@Composable
internal fun DapPlace(page: Any?, restore: Boolean) {
    if (!usingDapKeys()) return
    val activity = LocalActivity.current as? PlayerActivity ?: return
    val view = LocalView.current
    val places = remember(view) { mutableMapOf<Any?, Rect>() }
    val last = remember(view) { arrayOfNulls<Rect>(1) }
    DisposableEffect(view, page) {
        onDispose {
            // Runs before the new page is drawn, so the ring is still where the key was pressed.
            last[0] = activity.dapWindows[view]?.place
            last[0]?.let { places[page] = it }
        }
    }
    LaunchedEffect(view, page) {
        val spot = places[page]
        if (restore && spot != null) activity.dapWindows[view]?.returnTo(spot, last[0])
    }
}

@Composable
internal fun usingDapKeys(): Boolean =
    (LocalActivity.current as? PlayerActivity)?.dapKeys?.value == true

@Composable
internal fun dapControlsEnabled(): Boolean =
    (LocalActivity.current as? PlayerActivity)?.dapControls?.enabled() == true

/** Keeps wheel focus inside a dialog, sheet, popover, or in-window context menu instead of wrapping weirdly. */
internal fun Modifier.dapFocusBoundary(): Modifier = composed {
    if (!usingDapKeys() && !dapControlsEnabled()) return@composed this
    focusProperties {
        onExit = {
            if (requestedFocusDirection == FocusDirection.Next || requestedFocusDirection == FocusDirection.Previous) {
                cancelFocusChange()
            }
        }
    }.focusGroup()
}

/** Use before the control's focus target. Never attach two focus stops to one button. */
internal fun Modifier.dapTarget(handle: (Action) -> Boolean): Modifier = composed {
    val activity = LocalActivity.current as? PlayerActivity ?: return@composed this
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
    onMenu: ((Int) -> Unit)? = null,
    onFastStep: ((Int, Int) -> Int?)? = null,
    onOpen: (Int) -> Unit,
): Modifier = composed {
    if (!usingDapKeys() || count <= 0) return@composed this
    val focus = LocalFocusManager.current
    // Detents may arrive several times before Compose presents the next index.
    var cursor by remember(count, index) { mutableIntStateOf(index) }
    val focused = remember { booleanArrayOf(false) }
    val burst = remember { WheelBurstTracker() }
    dapTarget { action ->
        when (action) {
            Action.SELECT -> { onOpen(cursor); true }
            Action.RADIAL_MENU -> if (onMenu != null) { onMenu(cursor); true } else false
            // With nothing else to move to, Reverse leaves the page as usual.
            Action.BACK -> focus.moveFocus(FocusDirection.Next) && !focused[0]
            Action.EARLIER, Action.LATER -> {
                val direction = if (action == Action.LATER) 1 else -1
                val fast = onFastStep != null && burst.record(android.os.SystemClock.uptimeMillis(), direction)
                val next = (if (fast) onFastStep?.invoke(cursor, direction) else null)
                    ?: nextTarget(cursor, direction, count)
                if (next != null && next in 0 until count) {
                    cursor = next
                    onMove(next)
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }.onFocusChanged { focused[0] = it.isFocused }.focusable().focusProperties { canFocus = false }
}

/** Coalesce scrolling, never key events. Snap the last focused row into view,
 * including space reserved for floating controls. */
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
        // After a fast spin the focused row sits just past the last visible one until the
        // rows between them exist, so one jump is not enough.
        repeat(30) {
            if (!parent.isAttached || !item.isAttached) return@LaunchedEffect
            val bounds = parent.localBoundingBoxOf(item, clipBounds = false)
            val list = (state as? LazyListState)?.layoutInfo
            val before = list?.beforeContentPadding?.toFloat() ?: 0f
            val after = maxOf(inset, list?.afterContentPadding?.toFloat() ?: 0f)
            val delta = if (horizontal) revealDelta(bounds.left, bounds.right, parent.size.width.toFloat())
                else revealDelta(bounds.top, bounds.bottom, parent.size.height.toFloat(), before, after)
            if (abs(delta) < 1f || state.scrollBy(delta) == 0f) return@LaunchedEffect
            withFrameNanos { }
        }
    }
    onGloballyPositioned { viewport = it }.onFocusedBoundsChanged { child = it }
}
