package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

// The window may already have consumed the system bars and keyboard insets.
@Composable internal fun Modifier.dialogSafeArea(): Modifier = windowInsetsPadding(
    WindowInsets.safeDrawing
        .union(WindowInsets.mandatorySystemGestures.only(WindowInsetsSides.Bottom)),
)

/** Keep the footer reachable even at the start of a long guide. Short dialogs wrap their content. */
@Composable internal fun DialogBody(
    actions: (@Composable () -> Unit)?,
    heading: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // In a very short window (e.g. a landscape keyboard), the title and buttons alone
        // can occupy all the available space. Keep the field mounted when the IME opens.
        val tight = maxHeight < 196.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val bodyScroll = rememberScrollState()
        val windowScroll = rememberScrollState()
        val line = colors.divider
        Column(if (tight) Modifier.verticalScroll(windowScroll) else Modifier) {
            heading()
            val body = if (tight) Modifier else Modifier.weight(1f, fill = false)
                .drawWithContent {
                    drawContent()
                    if (bodyScroll.canScrollBackward) drawLine(line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
                    if (bodyScroll.canScrollForward) drawLine(line, Offset(0f, size.height),
                        Offset(size.width, size.height), 1.dp.toPx())
                }
                .verticalScroll(bodyScroll)
            Column(body.fillMaxWidth()) { content() }
            if (actions != null) {
                Spacer(Modifier.height(16.dp))
                actions()
            }
        }
    }
}

@Composable internal fun DialogDone(onClick: () -> Unit) {
    kit.Action(tr("完成", "Done"), Modifier.fillMaxWidth(), primary = true, click = onClick)
}

@Composable internal fun DialogActions(
    cancelLabel: String, confirmLabel: String, onCancel: () -> Unit, onConfirm: () -> Unit,
    enabled: Boolean = true,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fits = segmentsFit(listOf(cancelLabel, confirmLabel), maxWidth - 10.dp, 36.dp, 16)
        if (fits) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                kit.Action(cancelLabel, Modifier.weight(1f), click = onCancel)
                kit.Action(confirmLabel, Modifier.weight(1f), enabled = enabled, primary = true, click = onConfirm)
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                kit.Action(confirmLabel, Modifier.fillMaxWidth(), enabled = enabled, primary = true, click = onConfirm)
                kit.Action(cancelLabel, Modifier.fillMaxWidth(), click = onCancel)
            }
        }
    }
}
