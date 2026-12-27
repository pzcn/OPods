package dev.pedroz.opods

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Keep the two time windows and detail destinations independent inside one draggable card.
@Composable internal fun Screen.UsageCard(modifier: Modifier, editPreview: Boolean) {
    val c = colors
    BoxWithConstraints(modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.card)) {
        val divider = c.text.copy(.1f)
        if (dashboardColumns(maxWidth, LocalDensity.current.fontScale) == 4) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { UsageListening(editPreview) }
                Spacer(Modifier.width(.66.dp).height(60.dp).background(divider))
                BatteryTrendCard(Modifier.weight(1f), editPreview, combined = true)
            }
        } else Column {
            UsageListening(editPreview)
            Spacer(Modifier.padding(horizontal = 17.dp).fillMaxWidth().height(.66.dp).background(divider))
            BatteryTrendCard(Modifier, editPreview, combined = true)
        }
    }
}

@Composable private fun Screen.UsageListening(editPreview: Boolean) {
    val history = if (editPreview) null else dashboardHistory("listening")
    val totals = listeningToday(history)
    val c = colors
    val open: (() -> Unit)? = if (editPreview) null else ({ go(Page.Listening) })
    if (totals == null) {
        val status = when {
            editPreview -> Page.Listening.title
            history == null && !s.preview && s.saved != null -> "—"
            else -> tr("暂无记录", "No records yet")
        }
        UsagePlaceholder(Modifier, "listening", status, open)
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth().tilePress(open).padding(horizontal = 17.dp, vertical = 14.dp)) {
        val stack = maxWidth < 300.dp * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                ListeningRing(totals, 40.dp)
                Glyph(cardIcon("usage"), c.text, 19.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                kit.Label(cardTitle("listening"), size = 15, color = c.text, bold = true)
                UsageDuration(healthDuration(totals.duration))
                if (stack) kit.Label(totals.highLabel, size = 13, color = c.muted)
            }
            if (!stack) kit.Label(totals.highLabel, size = 13, color = c.muted)
            Glyph(R.drawable.ic_card_go, c.muted, 15.dp)
        }
    }
}

@Composable internal fun UsagePlaceholder(modifier: Modifier, id: String, message: String, open: (() -> Unit)?) {
    Row(modifier.fillMaxWidth().tilePress(open).padding(horizontal = 17.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).background(colors.primary.copy(.1f), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(cardIcon(id), colors.primary, 19.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            kit.Label(cardTitle(id), size = 15, color = colors.text, bold = true)
            kit.Label(message, size = 13, color = colors.muted)
        }
        if (open != null) Glyph(R.drawable.ic_card_go, colors.muted, 15.dp)
    }
}

@Composable private fun UsageDuration(duration: String) {
    val c = colors
    val text = remember(duration, c.text) {
        buildAnnotatedString {
            append(duration)
            val digits = SpanStyle(color = c.text, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.65).sp)
            Regex("[0-9]+").findAll(duration).forEach { addStyle(digits, it.range.first, it.range.last + 1) }
        }
    }
    BasicText(text, style = TextStyle(color = c.muted, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        letterSpacing = .35.sp, fontFeatureSettings = "tnum"))
}
