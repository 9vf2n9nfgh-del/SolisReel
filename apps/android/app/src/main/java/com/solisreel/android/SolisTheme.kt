package com.solisreel.android

import android.content.Context
import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
data class SolisThemeSpec(
    val id: String,
    val name: String,
    val isDark: Boolean,
    val previewColor: Color,
    val accentEnd: Color,
    val scheme: ColorScheme
)

val SOLIS_THEMES: List<SolisThemeSpec> = listOf(
    SolisThemeSpec(
        id = "frost",
        name = "晨雾琉璃",
        isDark = false,
        previewColor = Color(0xFF2563EB),
        accentEnd = Color(0xFF4F46E5),
        scheme = lightColorScheme(
            primary = Color(0xFF2563EB),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFDBEAFE),
            onPrimaryContainer = Color(0xFF1E3A8A),
            secondary = Color(0xFFF59E0B),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFFEF3C7),
            onSecondaryContainer = Color(0xFF78350F),
            tertiary = Color(0xFF4F46E5),
            onTertiary = Color.White,
            background = Color(0xFFF5F7FC),
            onBackground = Color(0xFF0F172A),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF0F172A),
            surfaceVariant = Color(0xFFEEF2FA),
            onSurfaceVariant = Color(0xFF475569),
            outline = Color(0xFFE3E9F4),
            outlineVariant = Color(0xFFE3E9F4),
            surfaceContainer = Color(0xFFFFFFFF),
            surfaceContainerHighest = Color(0xFFEEF2FA)
        )
    ),
    SolisThemeSpec(
        id = "mint",
        name = "晴空薄荷",
        isDark = false,
        previewColor = Color(0xFF0D9488),
        accentEnd = Color(0xFF059669),
        scheme = lightColorScheme(
            primary = Color(0xFF0D9488),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFCCFBF1),
            onPrimaryContainer = Color(0xFF134E4A),
            secondary = Color(0xFF059669),
            onSecondary = Color.White,
            tertiary = Color(0xFF059669),
            onTertiary = Color.White,
            background = Color(0xFFF3FAF8),
            onBackground = Color(0xFF0F172A),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF0F172A),
            surfaceVariant = Color(0xFFE8F5F1),
            onSurfaceVariant = Color(0xFF475569),
            outline = Color(0xFFDDF0EA),
            outlineVariant = Color(0xFFDDF0EA),
            surfaceContainer = Color(0xFFFFFFFF),
            surfaceContainerHighest = Color(0xFFE8F5F1)
        )
    ),
    SolisThemeSpec(
        id = "linen",
        name = "暖阳米白",
        isDark = false,
        previewColor = Color(0xFFD97706),
        accentEnd = Color(0xFFEA580C),
        scheme = lightColorScheme(
            primary = Color(0xFFD97706),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFFEF3C7),
            onPrimaryContainer = Color(0xFF78350F),
            secondary = Color(0xFFEA580C),
            onSecondary = Color.White,
            tertiary = Color(0xFFEA580C),
            onTertiary = Color.White,
            background = Color(0xFFFAF7F2),
            onBackground = Color(0xFF1C1917),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF1C1917),
            surfaceVariant = Color(0xFFF3ECE1),
            onSurfaceVariant = Color(0xFF57534E),
            outline = Color(0xFFEFE6D8),
            outlineVariant = Color(0xFFEFE6D8),
            surfaceContainer = Color(0xFFFFFFFF),
            surfaceContainerHighest = Color(0xFFF3ECE1)
        )
    ),
    SolisThemeSpec(
        id = "iris",
        name = "樱云浅紫",
        isDark = false,
        previewColor = Color(0xFF7C3AED),
        accentEnd = Color(0xFFEC4899),
        scheme = lightColorScheme(
            primary = Color(0xFF7C3AED),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFEDE9FE),
            onPrimaryContainer = Color(0xFF4C1D95),
            secondary = Color(0xFFEC4899),
            onSecondary = Color.White,
            tertiary = Color(0xFFEC4899),
            onTertiary = Color.White,
            background = Color(0xFFF7F5FC),
            onBackground = Color(0xFF1E1B4B),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF1E1B4B),
            surfaceVariant = Color(0xFFF0ECF9),
            onSurfaceVariant = Color(0xFF475569),
            outline = Color(0xFFE9E3F5),
            outlineVariant = Color(0xFFE9E3F5),
            surfaceContainer = Color(0xFFFFFFFF),
            surfaceContainerHighest = Color(0xFFF0ECF9)
        )
    ),
    SolisThemeSpec(
        id = "paper",
        name = "极简纯白",
        isDark = false,
        previewColor = Color(0xFF18181B),
        accentEnd = Color(0xFF3F3F46),
        scheme = lightColorScheme(
            primary = Color(0xFF18181B),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFE4E4E7),
            onPrimaryContainer = Color(0xFF18181B),
            secondary = Color(0xFF3F3F46),
            onSecondary = Color.White,
            tertiary = Color(0xFF3F3F46),
            onTertiary = Color.White,
            background = Color(0xFFF8F9FA),
            onBackground = Color(0xFF18181B),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF18181B),
            surfaceVariant = Color(0xFFF1F2F4),
            onSurfaceVariant = Color(0xFF52525B),
            outline = Color(0xFFE4E4E7),
            outlineVariant = Color(0xFFE4E4E7),
            surfaceContainer = Color(0xFFFFFFFF),
            surfaceContainerHighest = Color(0xFFF1F2F4)
        )
    ),
    SolisThemeSpec(
        id = "obsidian",
        name = "曜石金辉",
        isDark = true,
        previewColor = Color(0xFFF5B841),
        accentEnd = Color(0xFFF97316),
        scheme = darkColorScheme(
            primary = Color(0xFFF5B841),
            onPrimary = Color(0xFF0D1117),
            primaryContainer = Color(0xFF3B2D12),
            onPrimaryContainer = Color(0xFFFDE68A),
            secondary = Color(0xFFF97316),
            onSecondary = Color.White,
            tertiary = Color(0xFFF97316),
            onTertiary = Color.White,
            background = Color(0xFF0D1117),
            onBackground = Color(0xFFF1F5F9),
            surface = Color(0xFF161B24),
            onSurface = Color(0xFFF1F5F9),
            surfaceVariant = Color(0xFF1E2532),
            onSurfaceVariant = Color(0xFF94A3B8),
            outline = Color(0xFF262F3F),
            outlineVariant = Color(0xFF262F3F),
            surfaceContainer = Color(0xFF161B24),
            surfaceContainerHighest = Color(0xFF1E2532)
        )
    ),
    SolisThemeSpec(
        id = "abyss",
        name = "深海极光",
        isDark = true,
        previewColor = Color(0xFF38BDF8),
        accentEnd = Color(0xFF6366F1),
        scheme = darkColorScheme(
            primary = Color(0xFF38BDF8),
            onPrimary = Color(0xFF0B1220),
            primaryContainer = Color(0xFF14314B),
            onPrimaryContainer = Color(0xFFBAE6FD),
            secondary = Color(0xFF6366F1),
            onSecondary = Color.White,
            tertiary = Color(0xFF6366F1),
            onTertiary = Color.White,
            background = Color(0xFF0B1220),
            onBackground = Color(0xFFF1F5F9),
            surface = Color(0xFF131E33),
            onSurface = Color(0xFFF1F5F9),
            surfaceVariant = Color(0xFF1A2842),
            onSurfaceVariant = Color(0xFF94A3B8),
            outline = Color(0xFF22324F),
            outlineVariant = Color(0xFF22324F),
            surfaceContainer = Color(0xFF131E33),
            surfaceContainerHighest = Color(0xFF1A2842)
        )
    ),
    SolisThemeSpec(
        id = "neon_cyber",
        name = "赛博霓虹",
        isDark = true,
        previewColor = Color(0xFF00F0FF),
        accentEnd = Color(0xFFFF2E93),
        scheme = darkColorScheme(
            primary = Color(0xFF00F0FF),
            onPrimary = Color(0xFF061018),
            primaryContainer = Color(0xFF0B2F3A),
            onPrimaryContainer = Color(0xFFA5F3FC),
            secondary = Color(0xFFFF2E93),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFF3E0F2A),
            onSecondaryContainer = Color(0xFFFBCFE8),
            tertiary = Color(0xFFA855F7),
            onTertiary = Color.White,
            background = Color(0xFF070614),
            onBackground = Color(0xFFF0F9FF),
            surface = Color(0xFF100E24),
            onSurface = Color(0xFFF0F9FF),
            surfaceVariant = Color(0xFF191536),
            onSurfaceVariant = Color(0xFFA5B4FC),
            outline = Color(0xFF2D255C),
            outlineVariant = Color(0xFF2D255C),
            surfaceContainer = Color(0xFF100E24),
            surfaceContainerHighest = Color(0xFF191536)
        )
    ),
    SolisThemeSpec(
        id = "neon_violet",
        name = "幻夜霓虹",
        isDark = true,
        previewColor = Color(0xFFFF3DF0),
        accentEnd = Color(0xFF22D3EE),
        scheme = darkColorScheme(
            primary = Color(0xFFFF3DF0),
            onPrimary = Color(0xFF1A061C),
            primaryContainer = Color(0xFF3F1042),
            onPrimaryContainer = Color(0xFFF5D0FE),
            secondary = Color(0xFF22D3EE),
            onSecondary = Color(0xFF061820),
            tertiary = Color(0xFF8B5CF6),
            onTertiary = Color.White,
            background = Color(0xFF0B0718),
            onBackground = Color(0xFFFAF5FF),
            surface = Color(0xFF150F2B),
            onSurface = Color(0xFFFAF5FF),
            surfaceVariant = Color(0xFF211840),
            onSurfaceVariant = Color(0xFFC4B5FD),
            outline = Color(0xFF38276B),
            outlineVariant = Color(0xFF38276B),
            surfaceContainer = Color(0xFF150F2B),
            surfaceContainerHighest = Color(0xFF211840)
        )
    ),
    SolisThemeSpec(
        id = "emerald_night",
        name = "暗夜翡翠",
        isDark = true,
        previewColor = Color(0xFF10B981),
        accentEnd = Color(0xFF14B8A6),
        scheme = darkColorScheme(
            primary = Color(0xFF10B981),
            onPrimary = Color(0xFF042016),
            primaryContainer = Color(0xFF0F3528),
            onPrimaryContainer = Color(0xFFA7F3D0),
            secondary = Color(0xFF14B8A6),
            onSecondary = Color(0xFF04201E),
            tertiary = Color(0xFF34D399),
            onTertiary = Color(0xFF042016),
            background = Color(0xFF071310),
            onBackground = Color(0xFFECFDF5),
            surface = Color(0xFF0E1F1B),
            onSurface = Color(0xFFECFDF5),
            surfaceVariant = Color(0xFF152C26),
            onSurfaceVariant = Color(0xFF86B8A8),
            outline = Color(0xFF1F3D35),
            outlineVariant = Color(0xFF1F3D35),
            surfaceContainer = Color(0xFF0E1F1B),
            surfaceContainerHighest = Color(0xFF152C26)
        )
    ),
    SolisThemeSpec(
        id = "crimson_noir",
        name = "绯红暗影",
        isDark = true,
        previewColor = Color(0xFFF43F5E),
        accentEnd = Color(0xFFFB923C),
        scheme = darkColorScheme(
            primary = Color(0xFFF43F5E),
            onPrimary = Color.White,
            primaryContainer = Color(0xFF45121E),
            onPrimaryContainer = Color(0xFFFECDD3),
            secondary = Color(0xFFFB923C),
            onSecondary = Color(0xFF1F0D04),
            tertiary = Color(0xFFFB7185),
            onTertiary = Color(0xFF22080E),
            background = Color(0xFF120A0D),
            onBackground = Color(0xFFFFF1F2),
            surface = Color(0xFF1C1015),
            onSurface = Color(0xFFFFF1F2),
            surfaceVariant = Color(0xFF28181E),
            onSurfaceVariant = Color(0xFFC4A0A9),
            outline = Color(0xFF3D242E),
            outlineVariant = Color(0xFF3D242E),
            surfaceContainer = Color(0xFF1C1015),
            surfaceContainerHighest = Color(0xFF28181E)
        )
    ),
    SolisThemeSpec(
        id = "amoled_void",
        name = "纯黑极夜",
        isDark = true,
        previewColor = Color(0xFF818CF8),
        accentEnd = Color(0xFF38BDF8),
        scheme = darkColorScheme(
            primary = Color(0xFF818CF8),
            onPrimary = Color(0xFF0A0B14),
            primaryContainer = Color(0xFF1E2242),
            onPrimaryContainer = Color(0xFFE0E7FF),
            secondary = Color(0xFF38BDF8),
            onSecondary = Color(0xFF05131C),
            tertiary = Color(0xFFA78BFA),
            onTertiary = Color(0xFF0D0818),
            background = Color(0xFF000000),
            onBackground = Color(0xFFF4F4F5),
            surface = Color(0xFF0C0D12),
            onSurface = Color(0xFFF4F4F5),
            surfaceVariant = Color(0xFF161822),
            onSurfaceVariant = Color(0xFF9CA3AF),
            outline = Color(0xFF252836),
            outlineVariant = Color(0xFF252836),
            surfaceContainer = Color(0xFF0C0D12),
            surfaceContainerHighest = Color(0xFF161822)
        )
    )
)

fun resolveSolisTheme(id: String): SolisThemeSpec {
    val normalized = when (id.trim().lowercase()) {
        "frost", "light", "blue" -> "frost"
        "mint", "green" -> "mint"
        "linen" -> "linen"
        "iris", "purple" -> "iris"
        "paper" -> "paper"
        "obsidian", "dark" -> "obsidian"
        "abyss" -> "abyss"
        "neon_cyber", "neon", "cyber" -> "neon_cyber"
        "neon_violet", "synthwave" -> "neon_violet"
        "emerald_night", "emerald" -> "emerald_night"
        "crimson_noir", "crimson" -> "crimson_noir"
        "amoled_void", "amoled", "oled" -> "amoled_void"
        else -> "frost"
    }
    return SOLIS_THEMES.firstOrNull { it.id == normalized } ?: SOLIS_THEMES.first()
}

@Composable
fun SolisPillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    accentEnd: Color = MaterialTheme.colorScheme.tertiary,
    leadingCheck: Boolean = false,
    fontSize: androidx.compose.ui.unit.TextUnit = 13.sp,
    horizontalPadding: Dp = 14.dp,
    verticalPadding: Dp = 7.dp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(50)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.95f
            focused -> 1.07f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "solis_pill_scale"
    )
    val baseModifier = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clip(shape)
        .then(
            when {
                selected && focused -> Modifier
                    .background(
                        Brush.horizontalGradient(
                            listOf(MaterialTheme.colorScheme.primary, accentEnd)
                        )
                    )
                    .border(width = 2.5.dp, color = Color.White, shape = shape)
                selected -> Modifier.background(
                    Brush.horizontalGradient(
                        listOf(MaterialTheme.colorScheme.primary, accentEnd)
                    )
                )
                focused -> Modifier
                    .background(Color(0xFF10B981).copy(alpha = 0.34f))
                    .border(width = 2.5.dp, color = Color(0xFF34D399), shape = shape)
                else -> Modifier
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                    .border(
                        width = 0.8.dp,
                        color = MaterialTheme.colorScheme.outline,
                        shape = shape
                    )
            }
        )
        .onKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyUp &&
                (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
            ) {
                onClick()
                true
            } else {
                false
            }
        }
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            role = Role.Button,
            onClick = onClick
        )
        .padding(horizontal = horizontalPadding, vertical = verticalPadding)

    Row(
        modifier = baseModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (leadingCheck && selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = text,
            color = if (selected || focused) Color.White else MaterialTheme.colorScheme.onSurface,
            fontSize = fontSize,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}


data class SolisUniformChipItem(
    val label: String,
    val selected: Boolean,
    val dotColor: Color? = null,
    val onClick: () -> Unit
)

@Composable
fun SolisUniformChipGrid(
    items: List<SolisUniformChipItem>,
    columns: Int,
    modifier: Modifier = Modifier,
    chipHeight: Dp = 40.dp,
    horizontalSpacing: Dp = 8.dp,
    verticalSpacing: Dp = 8.dp
) {
    val safeCols = columns.coerceAtLeast(1)
    val rows = items.chunked(safeCols)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing)
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
                verticalAlignment = Alignment.CenterVertically
            ) {
                rowItems.forEach { item ->
                    val shape = RoundedCornerShape(50)
                    val interactionSource = remember { MutableInteractionSource() }
                    val pressed by interactionSource.collectIsPressedAsState()
                    val focused by interactionSource.collectIsFocusedAsState()
                    val scale by animateFloatAsState(
                        targetValue = when {
                            pressed -> 0.96f
                            focused -> 1.05f
                            else -> 1f
                        },
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "solis_uniform_chip_scale"
                    )
                    val bgModifier = when {
                        item.selected && focused -> Modifier
                            .background(MaterialTheme.colorScheme.primary)
                            .border(2.5.dp, Color.White, shape)
                        item.selected -> Modifier
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .border(1.2.dp, MaterialTheme.colorScheme.primary, shape)
                        focused -> Modifier
                            .background(Color(0xFF10B981).copy(alpha = 0.28f))
                            .border(2.5.dp, Color(0xFF34D399), shape)
                        else -> Modifier
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f))
                            .border(0.9.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                    }
                    val textColor = when {
                        item.selected && focused -> MaterialTheme.colorScheme.onPrimary
                        focused -> Color.White
                        item.selected -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(chipHeight)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .clip(shape)
                            .then(bgModifier)
                            .onKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyUp &&
                                    (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
                                ) {
                                    item.onClick()
                                    true
                                } else {
                                    false
                                }
                            }
                            .clickable(
                                interactionSource = interactionSource,
                                indication = LocalIndication.current,
                                role = Role.Button,
                                onClick = item.onClick
                            )
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (item.dotColor != null) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(item.dotColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = item.label,
                            color = textColor,
                            fontSize = 13.sp,
                            fontWeight = if (item.selected || focused) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                repeat(safeCols - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun SolisTvActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPrimary: Boolean = false,
    isDestructive: Boolean = false,
    isPositive: Boolean = false,
    height: androidx.compose.ui.unit.Dp = 36.dp
) {
    val shape = RoundedCornerShape(10.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.95f
            focused -> 1.08f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "solis_tv_action_scale"
    )
    val bgColor = when {
        focused && isDestructive -> Color(0xFFEF4444)
        focused -> Color(0xFF10B981)
        isDestructive -> Color(0xFFEF4444).copy(alpha = 0.16f)
        isPositive -> Color(0xFF10B981).copy(alpha = 0.20f)
        isPrimary -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    }
    val borderColor = when {
        focused && isDestructive -> Color(0xFFFFE4E6)
        focused -> Color.White
        isDestructive -> Color(0xFFF87171).copy(alpha = 0.75f)
        isPositive -> Color(0xFF34D399).copy(alpha = 0.75f)
        isPrimary -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)
    }
    val contentColor = when {
        focused -> Color.White
        isDestructive -> Color(0xFFFCA5A5)
        isPositive -> Color(0xFF6EE7B7)
        isPrimary -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }

    Row(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bgColor)
            .border(if (focused) 2.5.dp else 1.dp, borderColor, shape)
            .onKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyUp &&
                    (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
                ) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = 13.sp,
            fontWeight = if (focused || isPrimary) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SolisGradientCtaButton(
    text: String,
    onClick: () -> Unit,
    accentEnd: Color = MaterialTheme.colorScheme.tertiary,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(25.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "solis_cta_scale"
    )
    Box(
        modifier = modifier
            .height(50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(MaterialTheme.colorScheme.primary, accentEnd)
                )
            )
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (SolisMotionPrefs.enabled) {
            val shimmerTransition = rememberInfiniteTransition(label = "solis_cta_shimmer")
            val shimmerProgress by shimmerTransition.animateFloat(
                initialValue = -0.35f,
                targetValue = 1.35f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 3600, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "solis_cta_shimmer_progress"
            )
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val bandWidth = w * 0.28f
                val startX = w * shimmerProgress - bandWidth
                val endX = startX + bandWidth
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.24f),
                            Color.Transparent
                        ),
                        start = Offset(startX, 0f),
                        end = Offset(endX, h)
                    )
                )
            }
        }
        Box(
            modifier = Modifier.padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SolisGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f)
        ),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Column(content = content)
    }
}

object SolisBgPrefs {
    private const val PREF_NAME = "solis_theme_bg"
    private const val KEY_BG_PATH = "custom_bg_path"
    private const val KEY_SCRIM_ALPHA = "bg_scrim_alpha"
    private const val DEFAULT_SCRIM_ALPHA = 0.76f

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getCustomBgPath(context: Context): String =
        prefs(context).getString(KEY_BG_PATH, "") ?: ""

    fun setCustomBgPath(context: Context, path: String) {
        prefs(context).edit().putString(KEY_BG_PATH, path).apply()
    }

    fun getBgScrimAlpha(context: Context): Float =
        prefs(context).getFloat(KEY_SCRIM_ALPHA, DEFAULT_SCRIM_ALPHA).coerceIn(0.42f, 0.94f)

    fun setBgScrimAlpha(context: Context, alpha: Float) {
        prefs(context).edit().putFloat(KEY_SCRIM_ALPHA, alpha.coerceIn(0.42f, 0.94f)).apply()
    }

    fun copyUriToCustomBg(context: Context, uri: Uri): String? {
        return try {
            val dest = File(context.filesDir, "solis_custom_bg.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            val path = dest.absolutePath
            setCustomBgPath(context, path)
            path
        } catch (_: Throwable) {
            null
        }
    }
}

object SolisMotionPrefs {
    private const val PREF_NAME = "solis_theme_bg"
    private const val KEY_MOTION_ENABLED = "motion_enabled"
    private var loaded = false
    var enabled by mutableStateOf(true)
        private set

    fun init(context: Context) {
        if (!loaded) {
            loaded = true
            enabled = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_MOTION_ENABLED, true)
        }
    }

    fun isEnabled(context: Context): Boolean {
        init(context)
        return enabled
    }

    fun setEnabled(context: Context, value: Boolean) {
        loaded = true
        enabled = value
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_MOTION_ENABLED, value)
            .apply()
    }
}

@Composable
fun SolisAmbientBackdrop(
    theme: SolisThemeSpec,
    customBgPath: String?,
    bgAlpha: Float = 0.76f,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { SolisMotionPrefs.init(ctx) }
    val hasCustomBg = !customBgPath.isNullOrBlank() && File(customBgPath).exists()
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(theme.scheme.background)
    ) {
        if (hasCustomBg) {
            AsyncImage(
                model = File(customBgPath!!),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(theme.scheme.background.copy(alpha = bgAlpha.coerceIn(0.42f, 0.94f)))
            )
        } else {
            val motionOn = SolisMotionPrefs.enabled && !com.solisreel.android.tv.TvMode.isTv(ctx)
            val phase16: Float
            val phase22: Float
            if (motionOn) {
                val infiniteTransition = rememberInfiniteTransition(label = "solis_aurora")
                val p16 by infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = (2.0 * PI).toFloat(),
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 16000, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "solis_aurora_16s"
                )
                val p22 by infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = (2.0 * PI).toFloat(),
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 22000, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "solis_aurora_22s"
                )
                phase16 = p16
                phase22 = p22
            } else {
                phase16 = 0f
                phase22 = 0f
            }
            val isNeon = theme.id.startsWith("neon_")
            val glow1Base = if (isNeon) 0.28f else 0.20f
            val glow2Base = if (isNeon) 0.24f else 0.17f
            val glow1 = theme.previewColor.copy(
                alpha = if (motionOn) (glow1Base + 0.05f * sin(phase16.toDouble()).toFloat()) else glow1Base
            )
            val glow2 = theme.accentEnd.copy(
                alpha = if (motionOn) (glow2Base + 0.05f * cos(phase22.toDouble()).toFloat()) else glow2Base
            )
            val glow3 = theme.scheme.tertiary.copy(
                alpha = if (motionOn) (0.15f + 0.03f * sin(phase22.toDouble()).toFloat()) else 0.15f
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val maxDim = size.maxDimension

                val center1 = Offset(
                    x = w * (0.24f + if (motionOn) 0.07f * cos(phase16.toDouble()).toFloat() else 0f),
                    y = h * (0.20f + if (motionOn) 0.06f * sin(phase16.toDouble()).toFloat() else 0f)
                )
                val radius1 = maxDim * 0.56f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glow1, Color.Transparent),
                        center = center1,
                        radius = radius1
                    ),
                    radius = radius1,
                    center = center1
                )

                val center2 = Offset(
                    x = w * (0.77f + if (motionOn) 0.08f * sin(phase22.toDouble()).toFloat() else 0f),
                    y = h * (0.41f + if (motionOn) 0.06f * cos(phase22.toDouble()).toFloat() else 0f)
                )
                val radius2 = maxDim * 0.50f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glow2, Color.Transparent),
                        center = center2,
                        radius = radius2
                    ),
                    radius = radius2,
                    center = center2
                )

                val center3 = Offset(
                    x = w * (0.50f + if (motionOn) 0.07f * cos((phase16 + phase22).toDouble() * 0.5).toFloat() else 0f),
                    y = h * (0.77f + if (motionOn) 0.05f * sin((phase22 - phase16).toDouble() * 0.5).toFloat() else 0f)
                )
                val radius3 = maxDim * 0.48f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glow3, Color.Transparent),
                        center = center3,
                        radius = radius3
                    ),
                    radius = radius3,
                    center = center3
                )
            }
        }
    }
}

@Composable
fun SolisPosterShimmerGrid(
    columns: Int,
    count: Int = 12,
    modifier: Modifier = Modifier
) {
    val motionOn = SolisMotionPrefs.enabled
    val progress = if (motionOn) {
        val transition = rememberInfiniteTransition(label = "solis_poster_shimmer")
        val anim by transition.animateFloat(
            initialValue = -0.5f,
            targetValue = 1.5f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "solis_poster_shimmer_progress"
        )
        anim
    } else {
        0f
    }
    val baseColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    val highlightColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns.coerceAtLeast(1)),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxSize()
    ) {
        items(count) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.72f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(baseColor)
                ) {
                    if (motionOn) {
                        Canvas(modifier = Modifier.matchParentSize()) {
                            val w = size.width
                            val h = size.height
                            val band = w * 0.65f
                            val startX = w * progress - band
                            drawRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(Color.Transparent, highlightColor, Color.Transparent),
                                    start = Offset(startX, 0f),
                                    end = Offset(startX + band, h)
                                )
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(baseColor)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.56f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(baseColor.copy(alpha = 0.40f))
                )
            }
        }
    }
}

@Composable
fun SolisAnimatedEqualizer(
    color: Color,
    modifier: Modifier = Modifier
) {
    val motionOn = SolisMotionPrefs.enabled
    val h1: Float
    val h2: Float
    val h3: Float
    if (motionOn) {
        val transition = rememberInfiniteTransition(label = "solis_eq")
        val a1 by transition.animateFloat(
            initialValue = 0.30f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "solis_eq_1"
        )
        val a2 by transition.animateFloat(
            initialValue = 0.95f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 560, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "solis_eq_2"
        )
        val a3 by transition.animateFloat(
            initialValue = 0.40f,
            targetValue = 0.90f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 490, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "solis_eq_3"
        )
        h1 = a1
        h2 = a2
        h3 = a3
    } else {
        h1 = 0.65f
        h2 = 0.95f
        h3 = 0.50f
    }

    Row(
        modifier = modifier.height(14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        listOf(h1, h2, h3).forEach { ratio ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(14.dp * ratio)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(color)
            )
        }
    }
}

fun Modifier.solisStaggeredEntrance(index: Int): Modifier = composed {
    if (!SolisMotionPrefs.enabled) return@composed this
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val delayMs = minOf(index.coerceAtLeast(0), 10) * 26
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = 320,
            delayMillis = delayMs,
            easing = FastOutSlowInEasing
        ),
        label = "solis_stagger_$index"
    )
    val density = androidx.compose.ui.platform.LocalDensity.current
    val offsetPx = with(density) { 14.dp.toPx() }
    this.graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * offsetPx
    }
}
