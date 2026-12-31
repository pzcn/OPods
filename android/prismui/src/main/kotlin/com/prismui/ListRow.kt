package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import com.prismui.foundation.BoxConstraints
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ListRowAlignment { Center, Top }

private enum class Slot { Leading, Title, Subtitle, Trailing }

private const val MIN_TRAILING_WIDTH = 32f
private const val MAX_SIDE_HEIGHT = 56f
private const val TITLE_MAX_WIDTH_FACTOR = 0.5f

/**
 * A row laid out as an iOS 27 inset grouped cell, without ink, focus or
 * semantics: the card or row around it answers presses.
 */
@Composable
fun ListRow(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    useItemIcon: Boolean = false,
    /** For a leading that a row's own press must not give way to. */
    leadingIgnoresPointer: Boolean = false,
    subtitle: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    padding: EdgeInsets = EdgeInsets.symmetric(horizontal = 16f),
    /** Between the title and the trailing; the leading declares its own gap to the title. */
    horizontalTitleGap: Float? = null,
    minVerticalPadding: Float? = null,
    minHeight: Float? = null,
    alignment: ListRowAlignment = ListRowAlignment.Center,
) {
    val cs = Theme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val safe = mediaPadding
    val pad = EdgeInsets(max(safe.left, padding.left), max(0f, padding.top), max(safe.right, padding.right), max(0f, padding.bottom))
    val titleStyle = listTitleStyle
    val subtitleStyle = listSubtitleStyle
    val sideStyle = AppTextStyle.Caption2.of(emphasized = true).copy(color = cs.onSurfaceVariant)
    val iconColor = cs.onSurfaceVariant
    val buttonTheme = LocalButtonTheme.current
    // As ListTile does: an icon theme a slot sets must not recolor a button.
    val iconButtonColor = buttonTheme.icon?.foregroundColor?.invoke(emptySet()) ?: iconColor
    val gap = horizontalTitleGap ?: listLeadingTitleGap
    val vPad = minVerticalPadding ?: if (subtitle == null) listRowVerticalPadding else listTwoLineRowVerticalPadding
    val minH = minHeight ?: listRowHeight
    val exact = remember { ExactSize() }
    val leadingFitSlot = ListLeadingFitSlot()
    val outerLeadingStyle = LocalListLeadingStyle.current
    val effectiveLeadingStyle = ListLeadingStyleData(toneOf = outerLeadingStyle?.toneOf, useItemIcon = useItemIcon)

    IconTheme(IconThemeData(color = iconColor)) {
        ButtonTheme(ButtonThemeData(icon = ButtonStyle(foregroundColor = { iconButtonColor })).merge(buttonTheme)) {
            Layout(
                content = {
                    if (leading != null) ExactBox(propagateMinConstraints = false, tag = Slot.Leading) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalListLeadingFitSlot provides leadingFitSlot,
                            LocalListLeadingStyle provides effectiveLeadingStyle,
                        ) {
                            DefaultTextStyle(sideStyle) {
                                if (leadingIgnoresPointer) ActivateBox(active = false, content = leading) else leading()
                            }
                        }
                    }
                    ExactBox(propagateMinConstraints = false, tag = Slot.Title) { DefaultTextStyle(titleStyle, content = title) }
                    if (subtitle != null) ExactBox(propagateMinConstraints = false, tag = Slot.Subtitle) { DefaultTextStyle(subtitleStyle, content = subtitle) }
                    if (trailing != null) ExactBox(propagateMinConstraints = false, tag = Slot.Trailing) {
                        DefaultTextStyle(sideStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, content = trailing)
                    }
                },
                modifier = modifier.exactSize(exact),
            ) { ms, constraints ->
                val d = density
                fun m(s: Slot): Measurable? = ms.firstOrNull { it.exactTag == s }
                fun px(v: Float) = v * d
                fun measure(meas: Measurable, c: BoxConstraints): Pair<Placeable, androidx.compose.ui.geometry.Size> {
                    val p = meas.measure(c.toConstraints(d))
                    return p to androidx.compose.ui.geometry.Size(p.exactWidth(p.width) / d, p.exactHeight(p.height) / d)
                }
                val c = BoxConstraints.from(constraints, d)
                val deflated = c.deflate(pad)
                val loose = deflated.loosen()
                val width = loose.maxWidth
                val side = loose.enforce(BoxConstraints(maxHeight = MAX_SIDE_HEIGHT))
                val leadingM = m(Slot.Leading)
                val titleM = m(Slot.Title)!!
                val subtitleM = m(Slot.Subtitle)
                val trailingM = m(Slot.Trailing)
                val leadFit = leadingFitSlot.fit
                fun titleStartFor(w: Float) = w - 2 * leadFit.ink + leadFit.titleGap
                val lead = leadingM?.let { measure(it, side) }
                val titleStart = if (lead == null) 0f else titleStartFor(lead.second.width)
                val trail = trailingM?.let { t ->
                    val available = width - titleStart
                    val share = max(0f, available - gap)
                    val half = share * TITLE_MAX_WIDTH_FACTOR
                    val sideMaxPx = if (side.maxHeight.isFinite()) px(side.maxHeight).roundToInt() else Constraints.Infinity
                    if (t.maxIntrinsicWidth(sideMaxPx) / d <= half) measure(t, side)
                    else {
                        val titleW = min(titleM.maxIntrinsicWidth(Constraints.Infinity) / d, share)
                        measure(t, side.copy(maxWidth = max(share - titleW, half)))
                    }
                }
                val trailingWidth = if (trail == null) 0f else max(trail.second.width + gap, MIN_TRAILING_WIDTH)
                val text = loose.tighten(width = width - titleStart - trailingWidth)
                val titleP = measure(titleM, text)
                val titleHeight = titleP.second.height
                val textX = if (!rtl) titleStart else trailingWidth
                val sub = subtitleM?.let { measure(it, text) }
                val subtitleHeight = sub?.second?.height
                fun sideExtent(h: Float?) = when {
                    h == null -> 0f
                    alignment == ListRowAlignment.Center -> h
                    else -> h + 2 * vPad
                }
                val rowHeight = max(
                    listRowExtent(titleHeight, subtitleHeight, minH, vPad),
                    max(sideExtent(lead?.second?.height), sideExtent(trail?.second?.height)),
                )
                val height = deflated.constrainHeight(rowHeight)
                val block = titleHeight + (subtitleHeight ?: 0f)
                val titleY = (height - block) / 2
                fun sideY(h: Float) = if (alignment == ListRowAlignment.Center) (height - h) / 2 else vPad
                val inner = deflated.constrain(androidx.compose.ui.geometry.Size(width, height))
                val total = c.constrain(androidx.compose.ui.geometry.Size(inner.width + pad.horizontal, inner.height + pad.vertical))
                exact.width = px(total.width)
                exact.height = px(total.height)
                layout(px(total.width).roundToInt(), px(total.height).roundToInt()) {
                    fun place(p: Placeable, x: Float, y: Float) = placeExact(p, px(pad.left + x), px(pad.top + y))
                    place(titleP.first, textX, titleY)
                    sub?.let { place(it.first, textX, titleY + titleHeight) }
                    lead?.let { (p, s) ->
                        place(p, if (!rtl) -leadFit.ink else width - s.width + leadFit.ink, sideY(s.height))
                    }
                    trail?.let { (p, s) -> place(p, if (!rtl) width - s.width else 0f, sideY(s.height)) }
                }
            }
        }
    }
}
