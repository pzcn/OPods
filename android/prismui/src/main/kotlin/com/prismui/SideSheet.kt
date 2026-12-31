package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import com.prismui.animation.CurvedAnimation
import com.prismui.animation.Easings
import com.prismui.navigation.NavigatorState
import com.prismui.navigation.Route
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

private const val SIDE_ENTER = 300L
private const val SIDE_EXIT = 200L
private const val SIDE_MIN_WIDTH = 360f
private const val SIDE_MAX_WIDTH = 560f
private const val SIDE_WIDTH_FACTOR = 0.4f

private fun sideWidthFor(viewWidthDp: Float, maxWidth: Float? = null): Float {
    val cap = maxWidth?.coerceIn(SIDE_MIN_WIDTH, SIDE_MAX_WIDTH) ?: SIDE_MAX_WIDTH
    return (viewWidthDp * SIDE_WIDTH_FACTOR).coerceIn(SIDE_MIN_WIDTH, cap)
}

/** A sheet at the trailing edge, sliding in over a scrim, for a wide view. */
class ModalSideSheetRoute<T>(
    private val builder: @Composable () -> Unit,
    private val backgroundColor: Color? = null,
    private val modalBarrierColor: Color? = null,
    val maxWidth: Float? = null,
) : com.prismui.navigation.DragBackRoute<T>() {
    override val opaque = false
    override val barrierDismissible = true
    override val transitionDurationMillis = SIDE_ENTER
    override val reverseTransitionDurationMillis = SIDE_EXIT
    override val barrierColor: Color get() = modalBarrierColor ?: Color(0x8A000000)

    @Composable
    override fun BuildPage() {
        val cs = Theme.colorScheme
        val curved = androidx.compose.runtime.remember { CurvedAnimation(animation, Easings.standardDecelerate) }
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
        ElevatedSurfaceTheme {
            Layout(
                modifier = Modifier.fillMaxSize().clipToBounds(),
                content = {
                    // A drag toward the trailing edge closes it, following the finger.
                    Surface(modifier = dragBackModifier(rtl), color = backgroundColor ?: SurfaceLevel.Page.colorOf(cs), shape = AppShape.none) {
                        CompositionLocalProvider(LocalSheet provides SheetInfo(SheetType.SideSheet)) { builder() }
                    }
                },
            ) { ms, c ->
                val w = min(sideWidthFor(c.maxWidth / density, maxWidth) * density, c.maxWidth.toFloat())
                val p = ms.first().measure(Constraints.fixed(w.roundToInt(), c.maxHeight))
                layout(c.maxWidth, c.maxHeight) {
                    p.placeWithLayer(0, 0) {
                        val t = if (isDragBackActive) animation.value.toFloat() else curved.value.toFloat()
                        translationX = c.maxWidth - w * t
                    }
                }
            }
        }
    }
}

fun <T> NavigatorState.showModalSideSheet(
    backgroundColor: Color? = null,
    barrierColor: Color? = null,
    maxWidth: Float? = null,
    builder: @Composable () -> Unit,
): CompletableDeferred<T?> {
    val route = ModalSideSheetRoute<T>(builder, backgroundColor, barrierColor, maxWidth)
    push(route)
    return route.completer
}

private const val FORM_WIDTH = 440f
private const val FORM_MAX_HEIGHT = 720f
private const val FORM_MARGIN = 40f

/** The card a form sheet stands on. */
val formSheetShape = AppShape.all(AppCorner.alert)

/** A form in a card centered over the navigator, moving as a dialog does. */
class FormSheetRoute<T>(
    private val builder: @Composable () -> Unit,
    override val barrierColor: Color,
    private val backgroundColor: Color? = null,
) : AlertMotionRoute<T>() {
    override val barrierDismissible = true
    internal val dismissHandler = SheetDismissHandlerHolder()

    override fun onBarrierTap() {
        navigator.scope.launch {
            val h = dismissHandler.handler
            if (h != null) h() else navigator.maybePop()
        }
    }

    @Composable
    override fun BuildPage() {
        val cs = Theme.colorScheme
        val keyboard = viewInsets.bottom
        val editingTracker = LocalEditingTextTracker.current
        val departure = androidx.compose.runtime.remember(editingTracker) {
            KeyboardDeparture { editingTracker?.isEditing == true }
        }
        val glide = androidx.compose.runtime.remember { DepartureGlide() }
        var gliding by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        var frameNanos by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(System.nanoTime()) }
        var lastTopPx by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0.0) }
        androidx.compose.runtime.DisposableEffect(editingTracker, departure) {
            val onEditChange: () -> Unit = { departure.onFocusChanged() }
            val onDepart: () -> Unit = {
                if (departure.isLeaving && !glide.isActive) {
                    glide.begin(lastTopPx)
                    gliding = true
                }
            }
            editingTracker?.addListener(onEditChange)
            departure.addListener(onDepart)
            onDispose {
                editingTracker?.removeListener(onEditChange)
                departure.removeListener(onDepart)
            }
        }
        androidx.compose.runtime.LaunchedEffect(gliding) {
            if (gliding) while (gliding) {
                frameNanos = androidx.compose.runtime.withFrameNanos { it }
            }
        }
        ElevatedSurfaceTheme {
            SafeArea {
                Padded(EdgeInsets.all(FORM_MARGIN), Modifier.fillMaxSize()) {
                    Layout(
                        modifier = Modifier.fillMaxSize(),
                        content = {
                            Surface(color = backgroundColor ?: SurfaceLevel.Page.colorOf(cs), shape = formSheetShape, clip = true) {
                                RemoveViewInsets {
                                    CompositionLocalProvider(
                                        LocalSheet provides SheetInfo(SheetType.FormSheet),
                                        LocalSheetDismiss provides dismissHandler,
                                        LocalKeyboardDeparture provides departure,
                                    ) { builder() }
                                }
                            }
                        },
                    ) { ms, c ->
                        val d = density
                        departure.keyboardIs(keyboard.toDouble())
                        val leaving = departure.isLeaving
                        val kbPx = if (leaving) 0f else keyboard * d
                        val roomHeight = kotlin.math.max(0f, c.maxHeight - kbPx)
                        val maxW = min((FORM_WIDTH * d).roundToInt(), c.maxWidth)
                        val maxH = min((FORM_MAX_HEIGHT * d).roundToInt(), roomHeight.roundToInt())
                        val p = ms.first().measure(Constraints(maxW, maxW, 0, maxH))
                        val destPx = if (leaving) departure.destination?.let { (it * d).coerceAtMost(maxH.toDouble()) } else null
                        val targetHeight = destPx ?: p.height.toDouble()
                        val targetTop = ((roomHeight.toDouble() - targetHeight) / 2.0).coerceAtLeast(0.0)
                        val topPx = if (glide.isActive) {
                            val y = glide.at(targetTop, frameNanos)
                            if (glide.isAt(targetTop) && !leaving && destPx == null) {
                                glide.end()
                                gliding = false
                            }
                            y
                        } else targetTop
                        lastTopPx = topPx
                        val leftPx = ((c.maxWidth - p.width) / 2f).roundToInt()
                        layout(c.maxWidth, c.maxHeight) {
                            p.place(leftPx, topPx.roundToInt())
                        }
                    }
                }
            }
        }
    }
}

/**
 * Opens [builder] as a sheet: a bottom sheet that fits its content in the
 * mobile layout, a side sheet elsewhere.
 */
fun <T> NavigatorState.showSheet(
    colorScheme: ColorScheme,
    isMobile: Boolean,
    detents: List<Double> = snapSheetDetents,
    backgroundColor: Color? = null,
    sideMaxWidth: Float? = null,
    builder: @Composable () -> Unit,
): CompletableDeferred<T?> =
    if (isMobile) showSnapSheet(colorScheme.modalScrim, detents, fitsContent = true) { builder() }
    else showModalSideSheet(backgroundColor, colorScheme.modalScrim, maxWidth = sideMaxWidth) {
        CompositionLocalProvider(LocalSheet provides SheetInfo(SheetType.SideSheet)) { builder() }
    }

/** Opens a form: a bottom sheet in the mobile layout, a centered card elsewhere. */
fun <T> NavigatorState.showFormSheet(
    colorScheme: ColorScheme,
    isMobile: Boolean,
    detents: List<Double> = snapSheetDetents,
    backgroundColor: Color? = null,
    builder: @Composable () -> Unit,
): CompletableDeferred<T?> {
    if (isMobile) return showSnapSheet(colorScheme.modalScrim, detents, fitsContent = true) { builder() }
    val route = FormSheetRoute<T>(builder, colorScheme.modalScrim, backgroundColor)
    push(route)
    return route.completer
}

/** Opens [builder] as a page on a phone (or when [forceFull]) and as a side sheet elsewhere. */
fun <T> NavigatorState.showExtend(
    isMobile: Boolean,
    forceFull: Boolean = false,
    paged: Boolean = false,
    builder: @Composable () -> Unit,
): CompletableDeferred<T?> {
    if (isMobile || forceFull) {
        val route = com.prismui.navigation.CardRoute<T> {
            CompositionLocalProvider(LocalSheet provides SheetInfo(SheetType.Page)) { builder() }
        }
        push(route)
        return route.completer
    }
    return showModalSideSheet(null, null) {
        if (paged) NestedPagedSheet(builder = builder) else builder()
    }
}

/** Opened from a sheet, moves in as that sheet's next page; elsewhere, pushes as a page of its own. */
@Composable
fun rememberPushNestedPage(): (@Composable () -> Unit) -> CompletableDeferred<Any?> {
    val pages = LocalSheetPagesNavigator.current
    val inSheet = isSheetPage
    val nav = com.prismui.navigation.navigator
    val mobile = isMobileView
    return androidx.compose.runtime.remember(pages, inSheet, nav, mobile) {
        { page ->
            if (inSheet && pages != null) {
                val route = PagedSheetRoute<Any?>(page)
                pages.push(route)
                route.completer
            } else pushPage(nav, mobile, page).completer
        }
    }
}

/** Opened from a sheet, moves in as that sheet's next page; elsewhere, opens a sheet holding pages pushed from it. */
@Composable
fun rememberShowNestedSheet(detents: List<Double> = snapSheetDetents): (@Composable () -> Unit) -> CompletableDeferred<Any?> {
    val pages = LocalSheetPagesNavigator.current
    val inSheet = isSheetPage
    val host = sheetNavigator
    val cs = Theme.colorScheme
    val mobile = isMobileView
    return androidx.compose.runtime.remember(pages, inSheet, host, cs, mobile, detents) {
        { builder ->
            if (inSheet && pages != null) {
                val route = PagedSheetRoute<Any?>(builder)
                pages.push(route)
                route.completer
            } else host.showSheet(cs, mobile, detents = detents, backgroundColor = Colors.Transparent) {
                NestedPagedSheet(builder = builder)
            }
        }
    }
}

/** Opened from a sheet, moves in as that sheet's next page; elsewhere, opens an extend (page on phone, nested side sheet on wide). */
@Composable
fun rememberShowNestedExtend(forceFull: Boolean = false): (@Composable () -> Unit) -> CompletableDeferred<Any?> {
    val pages = LocalSheetPagesNavigator.current
    val inSheet = isSheetPage
    val host = sheetNavigator
    val mobile = isMobileView
    return androidx.compose.runtime.remember(pages, inSheet, host, mobile, forceFull) {
        { builder ->
            if (inSheet && pages != null) {
                val route = PagedSheetRoute<Any?>(builder)
                pages.push(route)
                route.completer
            } else host.showExtend(mobile, forceFull = forceFull, paged = true, builder = builder)
        }
    }
}

/** Pushes a page over the sheet this is in, rather than among that sheet's pages. */
@Composable
fun rememberPushOverSheet(): (@Composable () -> Unit) -> CompletableDeferred<Any?> {
    val host = sheetNavigator
    val mobile = isMobileView
    return androidx.compose.runtime.remember(host, mobile) {
        { page -> pushPage(host, mobile, page).completer }
    }
}

@Suppress("unused") private val unusedBox: @Composable () -> Unit = { Box {} }
