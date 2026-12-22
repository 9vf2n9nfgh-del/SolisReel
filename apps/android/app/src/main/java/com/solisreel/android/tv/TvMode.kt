package com.solisreel.android.tv

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.solisreel.android.BuildConfig

object TvMode {
    fun isTv(context: Context): Boolean {
        if (BuildConfig.IS_TV_FLAVOR) return true
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return true
        val pm = context.packageManager
        if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return true
        return !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }

    fun isCar(context: Context): Boolean {
        if (BuildConfig.IS_CAR_FLAVOR) return true
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (uiMode?.currentModeType == Configuration.UI_MODE_TYPE_CAR) return true
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
    }

    fun isWideRailLayout(context: Context): Boolean = isTv(context) || isCar(context)

    val isTvFlavor: Boolean
        get() = BuildConfig.IS_TV_FLAVOR

    val isCarFlavor: Boolean
        get() = BuildConfig.IS_CAR_FLAVOR

    val abiTag: String
        get() = BuildConfig.SOLIS_ABI_TAG
}

fun Modifier.tvFocusableCard(
    cornerRadius: Dp = 12.dp,
    focusedScale: Float = 1.045f,
    focusedBorderColor: Color = Color(0xFF34D399),
    onClick: () -> Unit
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "tvFocusScale"
    )
    val shape = RoundedCornerShape(cornerRadius)
    this
        .scale(scale)
        .onFocusChanged { focused = it.isFocused }
        .then(
            if (focused) {
                Modifier.border(2.5.dp, focusedBorderColor, shape)
            } else {
                Modifier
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
        .focusable()
        .clickable(onClick = onClick)
}

data class TvNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

@Composable
fun TvSideRail(
    currentRoute: String,
    onSelectRoute: (String) -> Unit,
    onOpenQrPush: () -> Unit,
    appVersion: String,
    isCarMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val navItems = remember(isCarMode) {
        val all = listOf(
            TvNavItem("home", "首页", Icons.Default.Home),
            TvNavItem("search", "搜索", Icons.Default.Search),
            TvNavItem("live", "直播", Icons.Default.LiveTv),
            TvNavItem("music", "音乐", Icons.Default.MusicNote),
            TvNavItem("history", "历史", Icons.Default.History),
            TvNavItem("library", "片库", Icons.Default.Bookmark),
            TvNavItem("settings", "设置", Icons.Default.Settings)
        )
        if (isCarMode) all.filterNot { it.route == "music" || it.route == "library" } else all
    }
    val cs = MaterialTheme.colorScheme
    val railBrush = if (isCarMode) {
        Brush.verticalGradient(listOf(cs.surface.copy(alpha = 0.96f), cs.surfaceVariant.copy(alpha = 0.72f)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFF0A141C), Color(0xFF071017)))
    }

    Column(
        modifier = modifier
            .width(if (isCarMode) 136.dp else 126.dp)
            .fillMaxHeight()
            .background(railBrush)
            .padding(vertical = 10.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 10.dp)
        ) {
            Surface(
                modifier = Modifier.size(32.dp),
                shape = RoundedCornerShape(9.dp),
                color = if (isCarMode) cs.primary else Color(0xFF10B981)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (isCarMode) cs.onPrimary else Color(0xFF052017),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column {
                Text(
                    text = if (isCarMode) "曜影 车机" else "曜影 TV",
                    color = if (isCarMode) cs.onSurface else Color(0xFFF1F8FF),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "v$appVersion",
                    color = if (isCarMode) cs.onSurfaceVariant else Color(0xFF8FB3C8),
                    fontSize = 10.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            navItems.forEach { item ->
                val selected = currentRoute == item.route
                var focused by remember { mutableStateOf(false) }
                val focusScale by animateFloatAsState(
                    targetValue = if (focused) 1.06f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "rail_item_bounce"
                )
                val bg = if (isCarMode) {
                    when {
                        focused -> cs.primary
                        selected -> cs.primaryContainer
                        else -> Color.Transparent
                    }
                } else {
                    when {
                        focused -> Color(0xFF00E5B0)
                        selected -> Color(0xFF10B981).copy(alpha = 0.22f)
                        else -> Color.Transparent
                    }
                }
                val borderStroke = if (isCarMode) {
                    when {
                        focused -> BorderStroke(2.dp, cs.onPrimary)
                        selected -> BorderStroke(1.2.dp, cs.primary.copy(alpha = 0.55f))
                        else -> null
                    }
                } else {
                    when {
                        focused -> BorderStroke(3.dp, Color.White)
                        selected -> BorderStroke(1.2.dp, Color(0xFF34D399).copy(alpha = 0.55f))
                        else -> null
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bg,
                    border = borderStroke,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .scale(focusScale)
                        .clip(RoundedCornerShape(12.dp))
                        .onFocusChanged { focused = it.isFocused || it.hasFocus }
                        .clickable { onSelectRoute(item.route) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = if (isCarMode) {
                                when {
                                    focused -> cs.onPrimary
                                    selected -> cs.primary
                                    else -> cs.onSurfaceVariant
                                }
                            } else {
                                when {
                                    focused -> Color(0xFF042219)
                                    selected -> Color(0xFF6EE7B7)
                                    else -> Color(0xFFB4C9D8)
                                }
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = item.label,
                            color = if (isCarMode) {
                                when {
                                    focused -> cs.onPrimary
                                    selected -> cs.onPrimaryContainer
                                    else -> cs.onSurface
                                }
                            } else {
                                when {
                                    focused -> Color(0xFF042219)
                                    selected -> Color.White
                                    else -> Color(0xFFC9DAE6)
                                }
                            },
                            fontSize = 14.sp,
                            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        var qrFocused by remember { mutableStateOf(false) }
        val qrScale by animateFloatAsState(
            targetValue = if (qrFocused) 1.06f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "rail_qr_bounce"
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (isCarMode) {
                if (qrFocused) cs.primary else cs.primaryContainer.copy(alpha = 0.55f)
            } else {
                if (qrFocused) Color(0xFF00E5B0) else Color.White.copy(alpha = 0.06f)
            },
            border = if (isCarMode) {
                if (qrFocused) BorderStroke(2.dp, cs.onPrimary) else BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.65f))
            } else {
                if (qrFocused) BorderStroke(3.dp, Color.White) else BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .scale(qrScale)
                .clip(RoundedCornerShape(12.dp))
                .onFocusChanged { qrFocused = it.isFocused || it.hasFocus }
                .clickable(onClick = onOpenQrPush)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.QrCode2,
                    contentDescription = "扫码推源",
                    tint = if (isCarMode) {
                        if (qrFocused) cs.onPrimary else cs.primary
                    } else {
                        if (qrFocused) Color(0xFF042219) else Color(0xFF6EE7B7)
                    },
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "扫码推源",
                    color = if (isCarMode) {
                        if (qrFocused) cs.onPrimary else cs.onSurface
                    } else {
                        if (qrFocused) Color(0xFF042219) else Color(0xFFE6F4FA)
                    },
                    fontSize = 12.sp,
                    fontWeight = if (qrFocused) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = TvMode.abiTag,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            fontSize = 10.sp
        )
    }
}
