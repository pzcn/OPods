package com.prismui

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import com.prismui.navigation.CardRoute
import com.prismui.navigation.FadePageRoute
import com.prismui.navigation.Navigator
import com.prismui.navigation.NavigatorState
import com.prismui.navigation.Overlay
import com.prismui.navigation.Route
import com.prismui.navigation.rememberNavigatorState

/** The strings the components show of their own; the app supplies them. */
interface UiLocalizations {
    val back: String
    val cancel: String
    val clearSearch: String
    val close: String
    val copy: String
    val cut: String
    val dialog: String
    val hidePassword: String
    val more: String
    val noSearchResults: String
    val paste: String
    val reset: String
    val select: String
    val search: String
    val selectAll: String
    val showLess: String
    val showMore: String
    val showPassword: String
    val sort: String
    val submit: String
}

val LocalUiLocalizations = androidx.compose.runtime.compositionLocalOf<UiLocalizations?> { null }

object UiStrings {
    val current: UiLocalizations
        @Composable get() = LocalUiLocalizations.current ?: error("No UiLocalizations: pass localizations to PrismApp.")
}

/**
 * An app under the theme [themeMode] picks, with the navigator, overlay,
 * text scale and app-wide layers the components expect.
 */
@Composable
fun PrismApp(
    home: @Composable () -> Unit,
    theme: ThemeData? = null,
    darkTheme: ThemeData? = null,
    themeMode: ThemeMode = ThemeMode.System,
    localizations: UiLocalizations? = null,
    /** Null follows the system's; either way it stays within the bounds. */
    textScale: Float? = null,
    minTextScale: Float = 0f,
    maxTextScale: Float = Float.POSITIVE_INFINITY,
    /** Null draws no glass. */
    liquidGlass: LiquidGlassQuality? = null,
    /** Drives the app by remote: focus lands in each route, and fields open their keyboard on select. */
    remoteFocus: Boolean = false,
    /** Whether a keyboard is up that covers the screen without insetting it. */
    floatingKeyboard: androidx.compose.runtime.State<Boolean>? = null,
    emojiFont: Pair<FontFamily, Regex>? = null,
    stackedBanners: Boolean = false,
    bannerTopInset: Float = 0f,
    navigatorState: NavigatorState? = null,
    builder: (@Composable (content: @Composable () -> Unit) -> Unit)? = null,
) {
    val dark = when (themeMode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> isSystemInDarkTheme()
    }
    val data = (if (dark) darkTheme else null) ?: theme ?: ThemeData(brightness = if (dark) Brightness.Dark else Brightness.Light)

    // Status bar icons that read on the theme.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = data.brightness == Brightness.Light
                isAppearanceLightNavigationBars = data.brightness == Brightness.Light
            }
        }
    }

    val context = LocalContext.current
    val disableAnimations = remember(LocalConfiguration.current) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    // The platform's factor, clamped, as a linear scale.
    val density = LocalDensity.current
    val factor = (textScale ?: density.fontScale).coerceIn(minTextScale, maxTextScale)
    val scaled = Density(density.density, factor)

    val nav = navigatorState ?: rememberNavigatorState { CardRoute<Any?>(home) }
    val editingTextTracker = remember { EditingTextTracker() }
    val focusMovedByKey = remember { androidx.compose.runtime.mutableStateOf(false) }

    // Flutter on Android takes the platform's touch slop through its gesture settings, as Compose does.
    CompositionLocalProvider(
        LocalDensity provides scaled,
        LocalDisableAnimations provides disableAnimations,
        LocalUiLocalizations provides localizations,
        LocalEmojiFont provides emojiFont?.let { EmojiFontData(it.first, it.second) },
        LocalLiquidGlass provides LiquidGlassScopeData(liquidGlass != null, liquidGlass ?: LiquidGlassQuality.Ultra),
        LocalEditingTextTracker provides editingTextTracker,
        LocalFocusMovedByKey provides focusMovedByKey.value,
    ) {
        ThemeCrossFade(data) { shown ->
            Theme(shown) {
                MediaQueryScope {
                    val measurer = rememberTextMeasurer()
                    val measure = remember(measurer, shown, scaled) { Measure(measurer, shown, scaled.density) }
                    val toolbar = remember(nav) { PrismTextToolbar(nav) { localizations ?: error("No UiLocalizations") } }
                    toolbar.density = scaled.density
                    val menu = remember(nav) { PrismTextContextMenuProvider(nav) { localizations ?: error("No UiLocalizations") } }
                    menu.density = scaled.density
                    CompositionLocalProvider(
                        LocalMeasure provides measure,
                        androidx.compose.ui.platform.LocalTextToolbar provides toolbar,
                        androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider provides menu,
                    ) {
                        val navigator: @Composable () -> Unit = { RemoteFocusAdapter(remoteFocus, floatingKeyboard) { Overlay { Navigator(nav) } } }
                        androidx.compose.foundation.layout.Box(
                            androidx.compose.ui.Modifier
                                .onGloballyPositioned { menu.coordinates = it }
                                .onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown && shouldSetFocusMovedByKey(e.key, editingTextTracker.isEditing)) {
                                        focusMovedByKey.value = true
                                    }
                                    false
                                }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                                            if (ev.changes.any { it.pressed && !it.previousPressed }) {
                                                focusMovedByKey.value = false
                                            }
                                        }
                                    }
                                },
                        ) {
                            LoupeHost { LiquidGlassHost(enabled = liquidGlass != null) {
                                BannerHost(stacked = stackedBanners, topInset = bannerTopInset) {
                                    if (builder != null) builder(navigator) else navigator()
                                }
                            } }
                        }
                    }
                }
            }
        }
    }
}

/** Pushes [page]: a card route on a phone, a fade on a wider view. */
@Composable
fun rememberPush(): (@Composable () -> Unit) -> Unit {
    val nav = com.prismui.navigation.navigator
    val mobile = isMobileView
    return remember(nav, mobile) {
        { page -> nav.push(if (mobile) CardRoute<Any?>(page) else FadePageRoute<Any?>(page)) }
    }
}

/** BaseNavigator.push: a route for [page] by the view's width. */
fun pushPage(navigator: NavigatorState, isMobileView: Boolean, page: @Composable () -> Unit): Route<Any?> {
    val route: Route<Any?> = if (isMobileView) CardRoute(page) else FadePageRoute(page)
    navigator.push(route)
    return route
}
