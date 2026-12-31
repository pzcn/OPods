package dev.pedroz.opods

import android.graphics.drawable.AdaptiveIconDrawable
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton

@Composable internal fun Glyph(@DrawableRes icon: Int, tint: Color, size: Dp = 20.dp) {
    Image(painterResource(icon), null, Modifier.size(size), colorFilter = ColorFilter.tint(tint))
}

internal enum class BrandSize(val icon: Dp, val gap: Dp, val wordmark: Dp) {
    Regular(96.dp, 18.dp, 222.dp),
    Compact(60.dp, 8.dp, 174.dp);

    companion object {
        fun forHeight(available: Dp) = if (available < 230.dp) Compact else Regular
    }
}

@Composable internal fun Screen.BrandIcon(side: Dp) {
    val resources = LocalResources.current
    val selected = env.str("appIcon", "default")
    val icon = remember(LocalConfiguration.current, selected) {
        val choice = LauncherIcons.choices.firstOrNull { it.id == selected } ?: LauncherIcons.choices.first()
        resources.getDrawable(choice.resource, null) as AdaptiveIconDrawable
    }
    val c = colors
    Canvas(
        Modifier.size(side).shadow(
            elevation = if (c.surface.luminance() < .35f) 18.dp else 12.dp,
            shape = RoundedCornerShape(25),
            ambientColor = c.primary,
            spotColor = c.primary,
        ),
    ) {
        LauncherIcons.drawPreview(icon, drawContext.canvas.nativeCanvas, size.minDimension.roundToInt())
    }
}

@Composable internal fun HeaderIcon(
    @DrawableRes icon: Int,
    label: String,
    backdrop: Backdrop? = LocalPageBackdrop.current,
    click: () -> Unit,
) {
    if (kit === PrismKit) {
        com.prismui.TonalButtonTheme(size = com.prismui.TonalButtonSize.Bar) {
            com.prismui.ElasticPress {
                com.prismui.IconButton(
                    onPressed = click,
                    tooltip = label,
                    modifier = Modifier.semantics { contentDescription = label },
                    icon = { Glyph(icon, colors.text.copy(.90f), 19.dp) },
                )
            }
        }
        return
    }
    val glassMode = LocalGlassMode.current
    val dark = colors.surface.luminance() < .35f
    if (backdrop != null && glassMode == GlassMode.Ultra && glassAvailable) {
        IosLiquidButton(icon, label, backdrop, dark, click)
        return
    }
    if (backdrop != null && glassMode == GlassMode.Standard && glassAvailable) {
        GlassIconButton(
            onClick = click,
            backdrop = backdrop,
            style = bionicGlassStyle,
            material = null,
            size = 42.dp,
            modifier = Modifier.semantics { contentDescription = label },
        ) {
            Glyph(icon, colors.text.copy(.90f), 19.dp)
        }
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val down by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .88f else 1f, spring(.65f, 640f), label = "HeaderIconScale")
    Box(
        Modifier.size(44.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = click)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).background(colors.card.copy(.84f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(icon, colors.text.copy(.86f), 19.dp)
        }
    }
}
