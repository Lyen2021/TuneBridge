package com.tunebridge.app.ui.theme

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class IosColors(
    val isDark: Boolean,
    val groupedBackground: Color,
    val cardBackground: Color,
    val glassSurface: Color,
    val glassBorderTop: Color,
    val glassBorderBottom: Color,
    val separator: Color,
    val accentRed: Color,
    val systemBlue: Color,
    val systemGreen: Color,
    val systemOrange: Color,
    val labelPrimary: Color,
    val labelSecondary: Color,
    val fillTertiary: Color
)

private val LightIosColors = IosColors(
    isDark = false,
    groupedBackground = Color(0xFFF3F4F9),
    cardBackground = Color(0xFFFFFFFF),
    glassSurface = Color(0xB8FFFFFF),
    glassBorderTop = Color(0xE6FFFFFF),
    glassBorderBottom = Color(0x33FFFFFF),
    separator = Color(0x26000000),
    accentRed = Color(0xFFFA2D48),
    systemBlue = Color(0xFF007AFF),
    systemGreen = Color(0xFF34C759),
    systemOrange = Color(0xFFFF9500),
    labelPrimary = Color(0xFF111114),
    labelSecondary = Color(0xFF6E6E73),
    fillTertiary = Color(0x1A767680)
)

private val DarkIosColors = IosColors(
    isDark = true,
    groupedBackground = Color(0xFF08090E),
    cardBackground = Color(0xFF1C1C22),
    glassSurface = Color(0x8F23242E),
    glassBorderTop = Color(0x3DFFFFFF),
    glassBorderBottom = Color(0x12FFFFFF),
    separator = Color(0x29FFFFFF),
    accentRed = Color(0xFFFF375F),
    systemBlue = Color(0xFF0A84FF),
    systemGreen = Color(0xFF30D158),
    systemOrange = Color(0xFFFF9F0A),
    labelPrimary = Color(0xFFF5F5F7),
    labelSecondary = Color(0xFF98989F),
    fillTertiary = Color(0x38767680)
)

val LocalIosColors = staticCompositionLocalOf { LightIosColors }

@Composable
fun TuneBridgeIosTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val iosColors = if (darkTheme) DarkIosColors else LightIosColors
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = iosColors.accentRed,
            onPrimary = Color.White,
            secondary = iosColors.systemBlue,
            background = iosColors.groupedBackground,
            surface = iosColors.cardBackground,
            onBackground = iosColors.labelPrimary,
            onSurface = iosColors.labelPrimary,
            onSurfaceVariant = iosColors.labelSecondary,
            outline = iosColors.separator,
            error = Color(0xFFFF453A)
        )
    } else {
        lightColorScheme(
            primary = iosColors.accentRed,
            onPrimary = Color.White,
            secondary = iosColors.systemBlue,
            background = iosColors.groupedBackground,
            surface = iosColors.cardBackground,
            onBackground = iosColors.labelPrimary,
            onSurface = iosColors.labelPrimary,
            onSurfaceVariant = iosColors.labelSecondary,
            outline = iosColors.separator,
            error = Color(0xFFFF3B30)
        )
    }

    CompositionLocalProvider(LocalIosColors provides iosColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}

/**
 * 柔和的 iOS 磨砂氛围光晕背景，让上层半透明玻璃卡片自然透光
 */
@Composable
fun AmbientGlassBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = LocalIosColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
    ) {
        val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Modifier.fillMaxSize().blur(52.dp)
        } else {
            Modifier.fillMaxSize()
        }

        Canvas(modifier = blurModifier) {
            val w = size.width
            val h = size.height
            val orb1 = if (colors.isDark) Color(0x3BFA2D48) else Color(0x2EFF5E7E)
            val orb2 = if (colors.isDark) Color(0x330A84FF) else Color(0x295AC8FA)
            val orb3 = if (colors.isDark) Color(0x2930D158) else Color(0x2234C759)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orb1, Color.Transparent),
                    center = Offset(w * 0.18f, h * 0.12f),
                    radius = w * 0.72f
                ),
                radius = w * 0.72f,
                center = Offset(w * 0.18f, h * 0.12f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orb2, Color.Transparent),
                    center = Offset(w * 0.88f, h * 0.34f),
                    radius = w * 0.68f
                ),
                radius = w * 0.68f,
                center = Offset(w * 0.88f, h * 0.34f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orb3, Color.Transparent),
                    center = Offset(w * 0.30f, h * 0.82f),
                    radius = w * 0.65f
                ),
                radius = w * 0.65f,
                center = Offset(w * 0.30f, h * 0.82f)
            )
        }

        content()
    }
}

@Composable
fun IosSectionHeader(title: String, modifier: Modifier = Modifier) {
    val colors = LocalIosColors.current
    Text(
        text = title,
        color = colors.labelSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.3.sp,
        modifier = modifier.padding(start = 18.dp, bottom = 8.dp, top = 4.dp)
    )
}

/**
 * 圆润的透明磨砂玻璃分组卡片（24dp 大圆角 + 顶部微高光玻璃描边）
 */
@Composable
fun IosGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalIosColors.current
    val shape = RoundedCornerShape(cornerRadius)
    val borderBrush = Brush.verticalGradient(
        colors = listOf(colors.glassBorderTop, colors.glassBorderBottom)
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = colors.glassSurface,
        border = BorderStroke(0.85.dp, borderBrush),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
fun IosDivider(startIndent: Dp = 18.dp) {
    val colors = LocalIosColors.current
    HorizontalDivider(
        modifier = Modifier.padding(start = startIndent, end = 16.dp),
        thickness = 0.5.dp,
        color = colors.separator
    )
}

@Composable
fun IosSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalIosColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(colors.glassSurface)
            .border(
                width = 0.75.dp,
                brush = Brush.verticalGradient(listOf(colors.glassBorderTop, colors.glassBorderBottom)),
                shape = CircleShape
            )
            .padding(3.dp)
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(if (selected) colors.cardBackground else Color.Transparent)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) colors.labelPrimary else colors.labelSecondary
                )
            }
        }
    }
}
