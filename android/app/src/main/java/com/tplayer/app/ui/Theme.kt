package com.tplayer.app.ui

import android.app.Activity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tplayer.app.Prefs

/** TPlayer colours: the same green accent and neutral surfaces as the desktop version. */
class Palette(
    val dark: Boolean,
    val accent: Color,
    val background: Color,
    val backgroundEnd: Color,
    val panel: Color,
    val text: Color,
    val textSecondary: Color,
    val line: Color,
    val control: Color,
)

val DarkPalette = Palette(
    dark = true,
    accent = Color(0xFF2BBF5B),
    background = Color(0xFF1C1C1E),
    backgroundEnd = Color(0xFF101012),
    panel = Color(0xFF2A2A2D),
    text = Color(0xFFF5F5F7),
    textSecondary = Color(0xFF98989F),
    line = Color(0x1FFFFFFF),
    control = Color(0x1AFFFFFF),
)

val LightPalette = Palette(
    dark = false,
    accent = Color(0xFF1FAA4F),
    background = Color(0xFFF5F5F7),
    backgroundEnd = Color(0xFFE9E9EE),
    panel = Color(0xFFFFFFFF),
    text = Color(0xFF1D1D1F),
    textSecondary = Color(0xFF6E6E73),
    line = Color(0x1A000000),
    control = Color(0x0F000000),
)

val LocalPalette = staticCompositionLocalOf { DarkPalette }

@Composable
fun TPlayerTheme(forceDark: Boolean = false, content: @Composable () -> Unit) {
    val dark = forceDark || when (Prefs.theme) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val palette = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) {
        darkColorScheme(primary = palette.accent, background = palette.background, surface = palette.panel, onSurface = palette.text, onBackground = palette.text)
    } else {
        lightColorScheme(primary = palette.accent, background = palette.background, surface = palette.panel, onSurface = palette.text, onBackground = palette.text)
    }
    // Dark status/navigation bar icons on the light theme, light ones on the dark theme.
    val view = LocalView.current
    if (!view.isInEditMode && !forceDark) {
        SideEffect {
            (view.context as? Activity)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** Page background: a soft green glow at the top, like the desktop welcome screen. */
@Composable
fun Modifier.pageBackground(): Modifier {
    val p = LocalPalette.current
    return this.drawBehind {
        drawRect(Brush.verticalGradient(listOf(p.background, p.backgroundEnd)))
        drawRect(
            Brush.radialGradient(
                colors = listOf(p.accent.copy(alpha = 0.18f), Color.Transparent),
                center = Offset(size.width / 2f, 0f),
                radius = size.maxDimension * 0.6f,
            )
        )
    }
}

/** Visible focus ring for remote-control (D-pad) navigation on Android TV. */
fun Modifier.focusRing(shape: Shape, width: Dp = 2.dp, color: Color? = null): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val ring = color ?: LocalPalette.current.text
    onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(BorderStroke(width, ring), shape) else Modifier)
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    icon: Int? = null,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .focusRing(shape)
            .clip(shape)
            .background(if (primary) p.accent else p.control)
            .clickable(onClick = onClick)
            .defaultMinSize(minHeight = 46.dp)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val content = if (primary) Color.White else p.text
        if (icon != null) {
            Icon(painterResource(icon), null, Modifier.size(20.dp), tint = content)
            Spacer(Modifier.width(10.dp))
        }
        Text(text, color = content, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun IconBtn(
    icon: Int,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    tint: Color = LocalPalette.current.text,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(size)
            .focusRing(CircleShape)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            description,
            Modifier.size(size * 0.55f),
            tint = if (enabled) tint else tint.copy(alpha = 0.3f),
        )
    }
}

/** A row of a list or of a settings page. */
@Composable
fun ListRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: Int? = null,
    selected: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .focusRing(shape)
            .clip(shape)
            .background(if (selected) p.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val content = if (selected) Color.White else p.text
        if (icon != null) {
            Icon(painterResource(icon), null, Modifier.size(22.dp), tint = if (selected) Color.White else p.textSecondary)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = content, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, color = if (selected) Color.White.copy(alpha = 0.8f) else p.textSecondary, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/** macOS-style switch in the accent colour (display only; the row handles the click). */
@Composable
fun Toggle(checked: Boolean) {
    val p = LocalPalette.current
    Box(
        Modifier
            .size(width = 46.dp, height = 27.dp)
            .clip(CircleShape)
            .background(if (checked) p.accent else p.control.copy(alpha = 0.25f))
            .padding(2.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(23.dp).clip(CircleShape).background(Color.White))
    }
}
