package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import kotlinx.coroutines.launch
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.prismui.animation.AnimationController
import com.prismui.animation.Curves
import com.prismui.animation.animateTween
import com.prismui.foundation.BorderSide
import com.prismui.foundation.BoxConstraints
import com.prismui.foundation.BoxShadow
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.RoundedSuperellipseBorder
import com.prismui.foundation.ShapeBorder
import com.prismui.foundation.drawBoxShadows
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

private const val MIN_FIELD_HEIGHT = 48f
private const val INPUT_GAP = 4f
private const val SUBTEXT_GAP = 4f
private const val ICON_TO_INPUT_GAP = 4f
private const val BORDER_DURATION = 167L
private const val HINT_FADE = 20L

/** The selected text's background, at the opacities iOS 27 gives it. */
fun textSelectionColorOf(cs: ColorScheme): Color = cs.primary.copy(alpha = if (cs.brightness == Brightness.Dark) 0.35f else 0.2f)

/** An input border: no border, or a superellipse outline ([AppShape.input]). */
@Immutable
sealed class InputBorder {
    abstract val borderSide: BorderSide
    abstract val isOutline: Boolean
    abstract fun copyWith(borderSide: BorderSide): InputBorder
    abstract val shape: ShapeBorder

    data object None : InputBorder() {
        override val borderSide = BorderSide.None
        override val isOutline = false
        override fun copyWith(borderSide: BorderSide) = None
        override val shape: ShapeBorder = RoundedSuperellipseBorder()
    }

    data class Outline(val radii: CornerRadii = AppRadius.md, override val borderSide: BorderSide = BorderSide()) : InputBorder() {
        override val isOutline = true
        override fun copyWith(borderSide: BorderSide) = copy(borderSide = borderSide)
        override val shape: ShapeBorder get() = RoundedSuperellipseBorder(radii, borderSide)
    }

    companion object {
        /** AppShape.input. */
        val App = Outline()
    }
}

@Immutable
data class InputDecoration(
    val hint: (@Composable () -> Unit)? = null,
    val hintText: String? = null,
    val hintMaxLines: Int? = null,
    val error: (@Composable () -> Unit)? = null,
    val errorText: String? = null,
    val errorStyle: TextStyle? = null,
    val errorMaxLines: Int? = null,
    val counter: (@Composable () -> Unit)? = null,
    val counterText: String? = null,
    val counterStyle: TextStyle? = null,
    val prefix: (@Composable () -> Unit)? = null,
    val prefixText: String? = null,
    val suffix: (@Composable () -> Unit)? = null,
    val suffixText: String? = null,
    val prefixIcon: (@Composable () -> Unit)? = null,
    val suffixIcon: (@Composable () -> Unit)? = null,
    val prefixIconConstraints: BoxConstraints? = null,
    val suffixIconConstraints: BoxConstraints? = null,
    /** Bounds the field along with its error and counter lines. */
    val constraints: BoxConstraints? = null,
    val contentPadding: EdgeInsets? = null,
    val isCollapsed: Boolean? = null,
    val filled: Boolean? = null,
    val fillColor: Color? = null,
    val hoverColor: Color? = null,
    val border: InputBorder? = null,
    val enabledBorder: InputBorder? = null,
    val disabledBorder: InputBorder? = null,
    val focusedBorder: InputBorder? = null,
    val errorBorder: InputBorder? = null,
    val focusedErrorBorder: InputBorder? = null,
    val enabled: Boolean = true,
) {
    fun applyDefaults(t: InputDecorationThemeData) = copy(
        contentPadding = contentPadding ?: t.contentPadding,
        filled = filled ?: t.filled,
        fillColor = fillColor ?: t.fillColor,
        hoverColor = hoverColor ?: t.hoverColor,
        border = border ?: t.border,
        enabledBorder = enabledBorder ?: t.enabledBorder,
        disabledBorder = disabledBorder ?: t.disabledBorder,
        focusedBorder = focusedBorder ?: t.focusedBorder,
        errorBorder = errorBorder ?: t.errorBorder,
        focusedErrorBorder = focusedErrorBorder ?: t.focusedErrorBorder,
    )

    companion object {
        fun collapsed(hintText: String?, filled: Boolean? = null, fillColor: Color? = null, border: InputBorder = InputBorder.None, enabled: Boolean = true) =
            InputDecoration(hintText = hintText, filled = filled, fillColor = fillColor, border = border, contentPadding = EdgeInsets.Zero, isCollapsed = true, enabled = enabled)
    }
}

@Immutable
data class InputDecorationThemeData(
    val contentPadding: EdgeInsets? = null,
    val filled: Boolean = false,
    val fillColor: Color? = null,
    val hoverColor: Color? = null,
    val border: InputBorder? = InputBorder.App,
    val enabledBorder: InputBorder? = null,
    val disabledBorder: InputBorder? = null,
    val focusedBorder: InputBorder? = null,
    val errorBorder: InputBorder? = null,
    val focusedErrorBorder: InputBorder? = null,
)

val LocalInputDecorationTheme = compositionLocalOf { InputDecorationThemeData() }

@Composable
fun InputDecorationTheme(data: InputDecorationThemeData, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalInputDecorationTheme provides data, content = content)

/** For a field with no grouped row to sit in. */
@Composable
fun FilledInputTheme(
    borderRadius: CornerRadii = AppRadius.full,
    contentPadding: EdgeInsets? = null,
    /** In place of the raised surface's. */
    fillColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val cs = Theme.colorScheme
    val shape = InputBorder.Outline(borderRadius)
    val none = shape.copy(borderSide = BorderSide.None)
    InputDecorationTheme(
        LocalInputDecorationTheme.current.copy(
            filled = true,
            fillColor = fillColor ?: raisedSurfaceLevel.colorOf(cs),
            hoverColor = Colors.Transparent,
            contentPadding = contentPadding,
            border = none, enabledBorder = none, disabledBorder = none, errorBorder = none,
            focusedBorder = shape.copy(borderSide = BorderSide(cs.primary, 2f)),
            focusedErrorBorder = shape.copy(borderSide = BorderSide(cs.error, 2f)),
        ),
        content,
    )
}

private fun defaultPadding(collapsed: Boolean, outline: Boolean, filled: Boolean): EdgeInsets {
    if (collapsed) return EdgeInsets.Zero
    if (outline) return EdgeInsets(12f, 20f, 12f, 12f)
    return EdgeInsets.symmetric(horizontal = if (filled) 12f else 0f, vertical = 8f)
}

/** Lays a field out inside its fill, border, icons and error and counter lines. */
@Composable
fun InputDecorator(
    decoration: InputDecoration,
    modifier: Modifier = Modifier,
    baseStyle: TextStyle? = null,
    textAlign: TextAlign? = null,
    /** -1 top, 0 center, 1 bottom; by default centered under an outline. */
    textAlignVertical: Float? = null,
    isFocused: Boolean = false,
    isHovering: Boolean = false,
    expands: Boolean = false,
    isEmpty: Boolean = false,
    content: (@Composable () -> Unit)? = null,
) {
    val d = decoration.applyDefaults(LocalInputDecorationTheme.current)
    val cs = Theme.colorScheme
    val hasError = d.errorText != null || d.error != null
    val collapsed = d.isCollapsed == true
    val filled = d.filled == true
    val border = run {
        val specific = when {
            !d.enabled -> if (hasError) d.errorBorder else d.disabledBorder
            isFocused -> if (hasError) d.focusedErrorBorder else d.focusedBorder
            else -> if (hasError) d.errorBorder else d.enabledBorder
        }
        specific ?: run {
            val b = d.border ?: InputBorder.App
            if (b.borderSide.none) b else {
                val focused = isFocused && d.enabled
                val color = when {
                    !d.enabled -> cs.onSurface.copy(alpha = if (filled) 0.38f else 0.12f)
                    hasError -> if (isHovering && !focused) cs.onErrorContainer else cs.error
                    focused -> cs.primary
                    isHovering -> cs.onSurface
                    filled -> cs.onSurfaceVariant
                    else -> cs.outline
                }
                b.copyWith(BorderSide(color, if (focused) 2f else 1f))
            }
        }
    }
    val hasGap = !collapsed && (border.isOutline || filled)
    val inputGap = if (hasGap) INPUT_GAP else 0f
    val padding = d.contentPadding ?: defaultPadding(collapsed, border.isOutline, filled)
    val align = textAlignVertical ?: (if (border.isOutline) 0f else -1f)
    val vertical = padding.top + padding.bottom
    val top = if (align == 0f) vertical / 2 else padding.top
    val bottom = if (align == 0f) vertical / 2 else padding.bottom
    val iconColor = if (!d.enabled) cs.onSurface.copy(alpha = 0.38f) else cs.onSurfaceVariant

    val shape = border.shape
    val animatedShape = animateShapeBorder(shape, motionDuration(BORDER_DURATION))
    val fill = if (filled) d.fillColor ?: cs.surfaceContainerHighest else null
    val hover = if (filled && isHovering && d.enabled) d.hoverColor ?: cs.onSurface.copy(alpha = 0.08f) else null

    val field: @Composable () -> Unit = {
        val minH = if (collapsed || expands) 0f else MIN_FIELD_HEIGHT
        FieldRow(
            Modifier.drawBehind {
                val rect = Rect(Offset.Zero, size)
                if (fill != null) drawPath(animatedShape.getOuterPath(rect, density), if (hover == null) fill else alphaBlend(hover, fill))
            }.drawWithContent {
                drawContent()
                animatedShape.paint(this, Rect(Offset.Zero, size))
            },
            minHeight = minH,
            stretch = expands,
            prefix = d.prefixIcon?.let { { InputIcon(d.prefixIconConstraints, iconColor, it) } },
            suffix = d.suffixIcon?.let { { InputIcon(d.suffixIconConstraints, if (hasError && d.enabled) cs.error else iconColor, it) } },
        ) {
            Padded(
                EdgeInsets(
                    if (d.prefixIcon != null) ICON_TO_INPUT_GAP else padding.left + inputGap,
                    max(0f, top),
                    if (d.suffixIcon != null) ICON_TO_INPUT_GAP else padding.right + inputGap,
                    max(0f, bottom),
                ),
            ) { DecoratedInput(d, baseStyle, textAlign, isEmpty, expands, content) }
        }
    }
    val subtext = subtextOf(d, padding, inputGap, textAlign)
    val body: @Composable () -> Unit = if (subtext == null) field else ({
        FlutterColumn(stretch = true) { field(); subtext() }
    })
    val c = d.constraints
    if (c == null) ExactBox(modifier) { body() } else ConstrainedBoxExact(c, modifier) { body() }
}

private fun Modifier.constrainDp(c: BoxConstraints) = this.then(
    Modifier.layout { m, cc ->
        val bc = BoxConstraints.from(cc, density).let { c.enforce(it) }
        val p = m.measure(bc.toConstraints(density))
        layout(p.width, p.height) { p.place(0, 0) }
    },
)

@Composable
private fun InputIcon(constraints: BoxConstraints?, color: Color, icon: @Composable () -> Unit) {
    val c = constraints ?: BoxConstraints(minWidth = MIN_FIELD_HEIGHT, minHeight = MIN_FIELD_HEIGHT)
    // Center(widthFactor: 1, heightFactor: 1) → ConstrainedBox(c) → the icon.
    ExactAlign {
        ConstrainedBoxExact(c) { IconTheme(IconThemeData(color = color, size = 24f), icon) }
    }
}

/** A Row of prefix icon, the expanded input and suffix icon, at least [minHeight] tall. */
@Composable
private fun FieldRow(
    modifier: Modifier,
    minHeight: Float,
    stretch: Boolean,
    prefix: (@Composable () -> Unit)?,
    suffix: (@Composable () -> Unit)?,
    input: @Composable () -> Unit,
) {
    val exact = remember { ExactSize() }
    Layout(contents = listOf(prefix ?: {}, input, suffix ?: {}), modifier = modifier.exactSize(exact)) { (pre, inp, suf), c ->
        val ec = ExactConstraints.take(c)
        val pp = pre.map { it.measure(Constraints(0, c.maxWidth, 0, c.maxHeight)) }
        val sp = suf.map { it.measure(Constraints(0, c.maxWidth, 0, c.maxHeight)) }
        val side = (pp + sp).sumOf { it.exactWidth(it.width).toDouble() }.toFloat()
        val iw = (ec.maxWidth - side).coerceAtLeast(0f)
        val ip = inp.map { it.measureExact(ExactConstraints(iw, iw, if (stretch && c.hasBoundedHeight) ec.maxHeight else 0f, ec.maxHeight)) }
        val heights = (pp + ip + sp).map { it.exactHeight(it.height) }
        val h = max(max(heights.maxOrNull() ?: 0f, minHeight * density), ec.minHeight).coerceAtMost(ec.maxHeight)
        exact.height = h; exact.width = ec.maxWidth
        layout(c.maxWidth, h.roundToInt().coerceIn(c.minHeight, c.maxHeight)) {
            var x = 0f
            for (p in pp + ip + sp) {
                val pw = p.exactWidth(p.width)
                val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
                placeExact(p, if (rtl) ec.maxWidth - x - pw else x, (h - p.exactHeight(p.height)) / 2)
                x += pw
            }
        }
    }
}

@Composable
private fun DecoratedInput(d: InputDecoration, baseStyle: TextStyle?, textAlign: TextAlign?, isEmpty: Boolean, expands: Boolean, content: (@Composable () -> Unit)?) {
    val cs = Theme.colorScheme
    val style = AppTextStyle.Body.of().merge(baseStyle)
    val variant = style.copy(color = if (d.enabled) cs.onSurfaceVariant else cs.onSurface.copy(alpha = 0.38f))
    val hint: (@Composable () -> Unit)? = d.hint ?: d.hintText?.let { t ->
        { Text(t, style = variant, textAlign = textAlign, maxLines = d.hintMaxLines, overflow = TextOverflow.Ellipsis) }
    }
    val affixOpacity = animateTween(if (isEmpty) 0.0 else 1.0, BORDER_DURATION, Curves.fastOutSlowIn).value.toFloat()
    fun affix(w: (@Composable () -> Unit)?, text: String?, s: TextStyle): (@Composable () -> Unit)? {
        val c = w ?: text?.let { t -> { Text(t, style = s) } } ?: return null
        return { ExactBox(Modifier.graphicsLayer { alpha = affixOpacity }) { MergeTextStyle(s) { c() } } }
    }
    val prefix = affix(d.prefix, d.prefixText, variant)
    val suffix = affix(d.suffix, d.suffixText, variant)
    val hintAlpha = animateTween(if (isEmpty) 1.0 else 0.0, HINT_FADE).value.toFloat()
    val inner: @Composable () -> Unit = if (hint == null) ({ content?.invoke() }) else ({
        ExactBox(propagateMinConstraints = false) {
            ExactBox(Modifier.graphicsLayer { alpha = hintAlpha }) { hint() }
            content?.invoke()
        }
    })
    if (prefix == null && suffix == null) { inner(); return }
    ExpandedRow(leading = { prefix?.invoke() }, expanded = inner) { suffix?.invoke() }
}

@Composable
private fun subtextOf(d: InputDecoration, padding: EdgeInsets, inputGap: Float, textAlign: TextAlign?): (@Composable () -> Unit)? {
    val cs = Theme.colorScheme
    val small = AppTextStyle.Footnote.of()
    val variant = small.copy(color = if (d.enabled) cs.onSurfaceVariant else cs.onSurface.copy(alpha = 0.38f))
    val errorStyle = small.copy(color = cs.error).merge(d.errorStyle)
    val helper: (@Composable () -> Unit)? = when {
        d.error != null -> ({ MergeTextStyle(errorStyle) { d.error.invoke() } })
        d.errorText != null -> ({ FadeIn { Text(d.errorText, style = errorStyle, textAlign = textAlign, overflow = TextOverflow.Ellipsis, maxLines = d.errorMaxLines) } })
        else -> null
    }
    val counter: (@Composable () -> Unit)? = d.counter ?: d.counterText?.takeIf { it.isNotEmpty() }?.let { t ->
        { Text(t, style = variant.merge(d.counterStyle), textAlign = TextAlign.End, overflow = TextOverflow.Ellipsis) }
    }
    if (helper == null && counter == null) return null
    return {
        Padded(EdgeInsets(padding.left + inputGap, SUBTEXT_GAP, padding.right + inputGap, 0f)) {
            ExpandedRow(expanded = { helper?.invoke() }) {
                if (counter != null) Padded(EdgeInsets(left = 16f)) { counter() }
            }
        }
    }
}

@Composable
private fun FadeIn(content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val duration = motionDuration(BORDER_DURATION)
    val c = remember { AnimationController(scope, 0.0, duration) }
    val curve = remember { com.prismui.animation.CurvedAnimation(c, Curves.fastOutSlowIn) }
    LaunchedEffect(Unit) { c.forward() }
    DisposableEffect(Unit) { onDispose { c.dispose() } }
    ExactBox(Modifier.graphicsLayer {
        val t = curve.value.toFloat()
        alpha = t
        translationY = -0.25f * (1 - t) * size.height
    }) { content() }
}

/** Eases a field's border to each new one, as Flutter's ShapeBorder tween. */
@Composable
private fun animateShapeBorder(target: ShapeBorder, durationMillis: Long): ShapeBorder {
    val holder = remember { arrayOf(target, target) }
    val t = animateTween(if (holder[1] == target) 1.0 else -1.0, durationMillis, Curves.fastOutSlowIn)
    // A new target restarts the tween from what shows now.
    val progress = remember { mutableStateOf(1f) }
    val scope = rememberCoroutineScope()
    val controller = remember { AnimationController(scope, 1.0, durationMillis) }
    DisposableEffect(Unit) { onDispose { controller.dispose() } }
    controller.durationMillis = durationMillis
    if (holder[1] != target) {
        val v = Curves.fastOutSlowIn.transform(controller.value).toFloat()
        holder[0] = holder[0].lerpTo(holder[1], v)
        holder[1] = target
        controller.forward(from = 0.0)
    }
    @Suppress("UNUSED_VARIABLE") val unused = t.value + progress.value
    val v = Curves.fastOutSlowIn.transform(controller.value).toFloat()
    return if (v >= 1f) holder[1] else holder[0].lerpTo(holder[1], v)
}

// ---- The editable field ----

private const val KNOB_DIAMETER = 16.5f
private const val KNOB_OVERLAP = 3f
private const val BAR_WIDTH = 2f
private const val KNOB_REACH = KNOB_DIAMETER - KNOB_OVERLAP
private const val CARET_HEIGHT_OFFSET = 2f

/** Flutter's iOS blinking caret key frames, which Android's caret also follows when it animates. */
private val blinkFrames = listOf(0.0 to 1f, 0.5 to 1f, 0.5375 to 0.75f, 0.575 to 0.5f, 0.6125 to 0.25f, 0.65 to 0f, 0.85 to 0f, 0.8875 to 0.25f, 0.925 to 0.5f, 0.9625 to 0.75f, 1.0 to 1f)

private fun blinkOpacity(t: Double): Float {
    var v = 1f
    for ((time, value) in blinkFrames) if (time <= t) v = value
    return v
}

/** Draws prism's iOS knob handle: [left] knobs above, else below. */
private fun DrawScope.drawKnobHandle(anchor: Offset, lineHeight: Float, left: Boolean, color: Color) {
    val d = density
    val w = KNOB_DIAMETER * d
    val h = lineHeight + KNOB_REACH * d
    // The handle's box, placed by its anchor as Flutter's getHandleAnchor.
    val origin = if (left) Offset(anchor.x - w / 2, anchor.y - h) else Offset(anchor.x - w / 2, anchor.y - lineHeight)
    withTransformRotation(origin, Size(w, h), if (left) 0f else 180f) {
        val center = Offset(origin.x + w / 2, origin.y + w / 2)
        // MaskFilter.blur(normal, sigma 4) under the knob, 2 lower.
        drawBoxShadows(AppShape.circle, Rect(center, w / 2), listOf(BoxShadow(Color(0x4D000000), Offset(0f, 2f), blurRadius = (4f - 0.5f) / 0.57735f)))
        drawLine(color, center, Offset(center.x, origin.y + h - BAR_WIDTH * d / 2), strokeWidth = BAR_WIDTH * d, cap = StrokeCap.Round)
        drawCircle(color, w / 2, center)
    }
}

private inline fun DrawScope.withTransformRotation(origin: Offset, size: Size, degrees: Float, block: DrawScope.() -> Unit) {
    if (degrees == 0f) { block(); return }
    drawContext.canvas.save()
    drawContext.transform.rotate(degrees, Offset(origin.x + size.width / 2, origin.y + size.height / 2))
    block()
    drawContext.canvas.restore()
}

/** Holds a field's text and selection: Flutter's TextEditingController. */
typealias TextEditingController = TextFieldState

/**
 * A text field: prism's decoration around an editable line or lines, with an
 * iOS caret, knob handles and selection color.
 */
@Composable
fun TextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    decoration: InputDecoration? = InputDecoration(),
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Default,
    style: TextStyle? = null,
    textAlign: TextAlign = TextAlign.Start,
    textAlignVertical: Float? = null,
    readOnly: Boolean = false,
    autofocus: Boolean = false,
    obscureText: Boolean = false,
    autocorrect: Boolean = true,
    maxLines: Int? = 1,
    minLines: Int? = null,
    expands: Boolean = false,
    maxLength: Int? = null,
    onChanged: ((String) -> Unit)? = null,
    onSubmitted: ((String) -> Unit)? = null,
    enabled: Boolean? = null,
    cursorColor: Color? = null,
    inputTransformation: InputTransformation? = null,
) {
    val cs = Theme.colorScheme
    val isEnabled = enabled ?: decoration?.enabled ?: true
    var focused by remember { mutableStateOf(false) }
    var hovering by remember { mutableStateOf(false) }
    val text = state.text.toString()
    val length = text.codePointCount(0, text.length)
    val intrinsicError = maxLength != null && maxLength > 0 && length > maxLength
    val hasError = decoration?.errorText != null || decoration?.error != null || intrinsicError
    val baseStyle = AppTextStyle.Body.of().copy(color = if (isEnabled) cs.onSurface else cs.onSurface.copy(alpha = 0.38f)).merge(style)
    val selectionColor = textSelectionColorOf(cs)
    val caretColor = if (hasError) cs.error else cursorColor ?: cs.primary
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(autofocus) { if (autofocus) focusRequester.requestFocus() }
    val currentOnChanged = androidx.compose.runtime.rememberUpdatedState(onChanged)
    LaunchedEffect(state) {
        var last = state.text.toString()
        snapshotFlow { state.text.toString() }.collect { if (it != last) { last = it; currentOnChanged.value?.invoke(it) } }
    }
    // The caret blinks from where the selection last moved.
    var blinkOrigin by remember { mutableStateOf(0L) }
    var now by remember { mutableStateOf(0L) }
    LaunchedEffect(state.selection, focused) {
        blinkOrigin = System.nanoTime()
        while (focused) { withFrameNanos { now = System.nanoTime() } }
    }

    val effectiveDecoration = decoration?.let { dec ->
        var d = dec.copy(enabled = isEnabled, hintMaxLines = dec.hintMaxLines ?: maxLines)
        if (d.counter == null && d.counterText == null && maxLength != null) {
            val ct = if (maxLength > 0) "$length/$maxLength" else "$length"
            d = if (intrinsicError) d.copy(errorText = d.errorText ?: "", counterStyle = d.errorStyle ?: TextStyle(color = cs.error), counterText = ct)
            else d.copy(counterText = ct)
        }
        d
    }

    val lineLimits = if (maxLines == 1 && !expands) TextFieldLineLimits.SingleLine
    else TextFieldLineLimits.MultiLine(minHeightInLines = minLines ?: 1, maxHeightInLines = maxLines ?: Int.MAX_VALUE)
    val maxLenTransform = remember(maxLength) {
        if (maxLength != null && maxLength > 0) maxLengthInputTransformation(maxLength) else null
    }
    val transformation = if (maxLenTransform != null) (inputTransformation?.then(maxLenTransform) ?: maxLenTransform) else inputTransformation

    val editingTracker = LocalEditingTextTracker.current
    val keyboardDeparture = LocalKeyboardDeparture.current
    val activelyEditing = focused && !readOnly && isEnabled
    androidx.compose.runtime.DisposableEffect(activelyEditing, editingTracker, keyboardDeparture) {
        if (activelyEditing) {
            editingTracker?.enter()
            keyboardDeparture?.onFocusChanged()
        }
        onDispose {
            if (activelyEditing) {
                editingTracker?.exit()
                keyboardDeparture?.onFocusChanged()
            }
        }
    }

    val chrome = Modifier.drawWithContent {
        drawContent()
        val l = layout ?: return@drawWithContent
        val sel = state.selection
        val d = density
        if (!focused) return@drawWithContent
        if (sel.collapsed) {
            // Android's caret: the line's height less 2 px top and bottom, 2 wide,
            // its top left on a physical pixel.
            val t = (((now - blinkOrigin) / 1e9) % 1.0)
            val alpha = blinkOpacity(t)
            if (alpha <= 0f || readOnly) return@drawWithContent
            val line = l.getLineForOffset(sel.start.coerceIn(0, l.layoutInput.text.length))
            val x = l.getHorizontalPosition(sel.start.coerceIn(0, l.layoutInput.text.length), true)
            val lineTop = l.getLineTop(line)
            val lineHeight = run {
                val st = l.layoutInput.style
                val fontPx = if (st.fontSize.isSp) st.fontSize.toPx() else 14f * d
                if (st.lineHeight.isEm) fontPx * st.lineHeight.value else l.getLineBottom(line) - lineTop
            }
            val top = (lineTop + CARET_HEIGHT_OFFSET * d).roundToInt().toFloat()
            drawRect(caretColor.copy(alpha = caretColor.alpha * alpha), Offset(x.roundToInt().toFloat(), top), Size(2 * d, lineHeight - 2 * CARET_HEIGHT_OFFSET * d))
        } else {
            val start = l.getBoundingBox(sel.min.coerceIn(0, maxOf(0, l.layoutInput.text.length - 1)))
            val endIdx = (sel.max - 1).coerceIn(0, maxOf(0, l.layoutInput.text.length - 1))
            val end = l.getBoundingBox(endIdx)
            val lineH = l.getLineBottom(l.getLineForOffset(sel.min)) - l.getLineTop(l.getLineForOffset(sel.min))
            drawKnobHandle(Offset(start.left, start.bottom), lineH, left = true, color = cs.primary)
            drawKnobHandle(Offset(end.right, end.bottom), lineH, left = false, color = cs.primary)
        }
    }

    CompositionLocalProvider(
        // Compose's own handles hide under prism's; its selection takes iOS's color.
        LocalTextSelectionColors provides TextSelectionColors(handleColor = Color.Transparent, backgroundColor = selectionColor),
    ) {
        val lineExact = remember { ExactSize() }
        val fieldExact = remember { ExactSize() }
        val field: @Composable (inner: @Composable () -> Unit) -> Unit = { inner -> ReportExact(fieldExact) {
            if (effectiveDecoration == null) EditableLine(lineExact) { inner() }
            else InputDecorator(
                decoration = effectiveDecoration,
                baseStyle = style,
                textAlign = textAlign,
                textAlignVertical = textAlignVertical,
                isHovering = hovering,
                isFocused = focused,
                isEmpty = text.isEmpty(),
                expands = expands,
            ) { ExactBox(chrome) { EditableLine(lineExact) { inner() } } }
        } }
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        val selectLabel = LocalUiLocalizations.current?.select ?: "Select"
        val remote = isRemoteFocus
        // Under a remote the keyboard waits for select, which lets the field's session show it.
        var remoteKeyboard by remember { mutableStateOf(false) }
        val fieldScope = androidx.compose.runtime.rememberCoroutineScope()
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        val loupeDensity = androidx.compose.ui.platform.LocalDensity.current
        val loupeLine = baseStyle.let { st -> if (st.lineHeight.isSp) st.lineHeight.value else st.fontSize.value * 1.2f } * loupeDensity.fontScale * loupeDensity.density
        val common = modifier
            .prismLoupe(LocalLoupe.current) { loupeLine }
            // Flutter's field takes focus once a press holds long enough to select, not on release.
            .pointerInput(isEnabled) {
                if (!isEnabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            val c = e.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                            if (!c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull false
                        }
                        @Suppress("UNREACHABLE_CODE") false
                    }
                    if (held == null && !focused) {
                        val unused = runCatching { focusRequester.requestFocus() }
                    }
                }
            }
            .remoteFieldKeys(
                enabled = remote,
                atStart = { state.selection.collapsed && state.selection.start == 0 },
                atEnd = { state.selection.collapsed && state.selection.end == state.text.length },
                moveFocus = { focusManager.moveFocus(it) },
                openKeyboard = {
                    if (!readOnly) {
                        remoteKeyboard = true
                        fieldScope.launch { androidx.compose.runtime.withFrameNanos { }; keyboard?.show() }
                    }
                },
            )
            // iOS offers select (the word at the caret) beside select all while nothing is selected.
            .then(if (obscureText) Modifier else Modifier.appendTextContextMenuComponents {
                val sel = state.selection
                if (sel.collapsed && state.text.isNotEmpty()) {
                    item(SelectWordKey, selectLabel) {
                        val text = state.text.toString()
                        val (start, end) = wordBoundaryAt(text, sel.start)
                        state.edit { selection = androidx.compose.ui.text.TextRange(start, end) }
                        close()
                    }
                }
            })
            .focusRequester(focusRequester)
            .onFocusChanged {
                // Flutter brings the keyboard up whenever a field takes focus; under a remote, only on select.
                if (it.isFocused && !focused && !readOnly && !remote) keyboard?.show()
                if (!it.isFocused) remoteKeyboard = false
                focused = it.isFocused
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (e.type == PointerEventType.Enter) hovering = true
                        if (e.type == PointerEventType.Exit) hovering = false
                    }
                }
            }
        CarryExact(fieldExact) { if (obscureText) {
            BasicSecureTextField(
                state = state,
                modifier = common,
                enabled = isEnabled,
                readOnly = readOnly,
                inputTransformation = transformation,
                textStyle = baseStyle.copy(textAlign = textAlign),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction, autoCorrectEnabled = false, showKeyboardOnFocus = !remote || remoteKeyboard),
                onKeyboardAction = KeyboardActionHandler { onSubmitted?.invoke(state.text.toString()); it() },
                onTextLayout = { layout = it(); layout?.let { r -> lineExact.record(r) } },
                cursorBrush = SolidColor(Color.Transparent),
                textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                textObfuscationCharacter = '•',
                decorator = { inner -> field(inner) },
            )
        } else {
            BasicTextField(
                state = state,
                modifier = common,
                enabled = isEnabled,
                readOnly = readOnly,
                inputTransformation = transformation,
                textStyle = baseStyle.copy(textAlign = textAlign),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction, autoCorrectEnabled = autocorrect, showKeyboardOnFocus = !remote || remoteKeyboard),
                onKeyboardAction = KeyboardActionHandler { onSubmitted?.invoke(state.text.toString()); it() },
                lineLimits = lineLimits,
                onTextLayout = { layout = it(); layout?.let { r -> lineExact.record(r) } },
                cursorBrush = SolidColor(Color.Transparent),
                decorator = { inner -> field(inner) },
            )
        } }
    }
}

/** The key of the edit menu's select item, which selects the word at the caret. */
object SelectWordKey

/** The word around [offset], as ICU breaks it; the text itself when there is none. */
internal fun wordBoundaryAt(text: String, offset: Int): Pair<Int, Int> {
    val it = java.text.BreakIterator.getWordInstance()
    it.setText(text)
    val at = offset.coerceIn(0, text.length)
    var end = it.following((at - 1).coerceAtLeast(0)).let { e -> if (e == java.text.BreakIterator.DONE) text.length else e }
    var start = it.previous().let { b -> if (b == java.text.BreakIterator.DONE) 0 else b }
    if (start >= end) { start = 0; end = text.length }
    return start to end
}

/** Copies the exact size of the one child into [into]. */
@Composable
private fun ReportExact(into: ExactSize, content: @Composable () -> Unit) {
    Layout(content = content) { ms, c ->
        val p = ms.first().measure(c)
        into.width = p.exactWidth(p.width)
        into.height = p.exactHeight(p.height)
        layout(p.width, p.height) { p.place(0, 0) }
    }
}

/**
 * Publishes [from], filled while the child measures, as this node's exact
 * size: the text field's own layout nodes between hide the decorator's.
 */
@Composable
private fun CarryExact(from: ExactSize, content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    Layout(content = content, modifier = Modifier.exactSize(exact)) { ms, c ->
        from.width = -1f; from.height = -1f
        val p = ms.first().measure(c)
        exact.width = if (from.width >= 0) from.width else p.width.toFloat()
        exact.height = if (from.height >= 0) from.height else p.height.toFloat()
        layout(p.width, p.height) { p.place(0, 0) }
    }
}

// ---- Forms ----

@Stable
class FormState {
    internal val fields = mutableStateListOf<FormFieldState>()

    /** Validates every field, showing their errors; true if all pass. */
    fun validate(): Boolean = fields.map { it.validate() }.all { it }
}

@Stable
class FormFieldState(var validator: ((String) -> String?)?, val text: () -> String) {
    var errorText by mutableStateOf<String?>(null)
    var interacted = false
    fun validate(): Boolean { errorText = validator?.invoke(text()); return errorText == null }
}

enum class AutovalidateMode { Disabled, Always, OnUserInteraction }

internal val LocalForm = compositionLocalOf<Pair<FormState, AutovalidateMode>?> { null }

@Composable
fun Form(state: FormState, autovalidateMode: AutovalidateMode = AutovalidateMode.Disabled, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalForm provides (state to autovalidateMode), content = content)

/** A [TextField] in a [Form], showing its validator's error. */
@Composable
fun TextFormField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    decoration: InputDecoration = InputDecoration(),
    validator: ((String) -> String?)? = null,
    autovalidateMode: AutovalidateMode? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Default,
    obscureText: Boolean = false,
    autocorrect: Boolean = true,
    autofocus: Boolean = false,
    maxLines: Int? = 1,
    minLines: Int? = null,
    maxLength: Int? = null,
    enabled: Boolean? = null,
    onChanged: ((String) -> Unit)? = null,
    onFieldSubmitted: ((String) -> Unit)? = null,
) {
    val form = LocalForm.current
    val field = remember { FormFieldState(validator) { state.text.toString() } }
    field.validator = validator
    DisposableEffect(form) {
        form?.first?.fields?.add(field)
        onDispose { form?.first?.fields?.remove(field) }
    }
    val mode = autovalidateMode ?: form?.second ?: AutovalidateMode.Disabled
    if (mode == AutovalidateMode.Always) field.validate()
    TextField(
        state = state,
        modifier = modifier,
        decoration = field.errorText?.let { decoration.copy(errorText = it) } ?: decoration,
        keyboardType = keyboardType,
        imeAction = imeAction,
        obscureText = obscureText,
        autocorrect = autocorrect,
        autofocus = autofocus,
        maxLines = maxLines,
        minLines = minLines,
        maxLength = maxLength,
        enabled = enabled,
        onChanged = {
            field.interacted = true
            if (mode == AutovalidateMode.OnUserInteraction) field.validate()
            onChanged?.invoke(it)
        },
        onSubmitted = onFieldSubmitted,
    )
}

/** Single-line while hidden; an eye button shows or hides it. */
@Composable
fun SecretTextFormField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    decoration: InputDecoration = InputDecoration(),
    maxLines: Int? = 1,
    maxLength: Int? = null,
    imeAction: ImeAction = ImeAction.Default,
    onFieldSubmitted: ((String) -> Unit)? = null,
    validator: ((String) -> String?)? = null,
    autofocus: Boolean = false,
) {
    var obscure by remember { mutableStateOf(true) }
    val strings = UiStrings.current
    TextFormField(
        state = state,
        modifier = modifier,
        autofocus = autofocus,
        obscureText = obscure,
        autocorrect = false,
        keyboardType = KeyboardType.Password,
        maxLines = if (obscure) 1 else maxLines,
        minLines = 1,
        maxLength = maxLength,
        imeAction = imeAction,
        onFieldSubmitted = onFieldSubmitted,
        validator = validator,
        decoration = decoration.copy(
            suffixIcon = {
                IconButton(
                    tooltip = if (obscure) strings.showPassword else strings.hidePassword,
                    icon = { GlyphIcon(if (obscure) Glyphs.eye else Glyphs.eyeOff) },
                    onPressed = { obscure = !obscure },
                )
            },
        ),
    )
}


/**
 * The editable text's box at Flutter's size, lines × fontSize × height,
 * with its glyphs nudged onto Flutter's baseline as [Text] does.
 */
@Composable
private fun EditableLine(line: ExactSize, content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    Layout(content = content, modifier = Modifier.exactSize(exact).graphicsLayer { translationY = line.baselineShift }) { ms, c ->
        val p = ms.first().measure(c)
        val h = if (line.height > 0f) line.height else p.height.toFloat()
        exact.width = p.width.toFloat()
        exact.height = h
        layout(p.width, h.roundToInt().coerceIn(c.minHeight, c.maxHeight)) { p.place(0, 0) }
    }
}
