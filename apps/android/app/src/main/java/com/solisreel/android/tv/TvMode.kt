package com.solisreel.android.tv

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import kotlinx.coroutines.launch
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

object TvFocusIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        TvFocusIndicationNode(interactionSource)

    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = System.identityHashCode(this)

    private class TvFocusIndicationNode(
        private val interactionSource: InteractionSource
    ) : androidx.compose.ui.Modifier.Node(), DrawModifierNode {
        private var isFocused = false
        private var isPressed = false

        override fun onAttach() {
            coroutineScope.launch {
                var focusCount = 0
                var pressCount = 0
                interactionSource.interactions.collect { interaction ->
                    when (interaction) {
                        is FocusInteraction.Focus -> focusCount++
                        is FocusInteraction.Unfocus -> focusCount = (focusCount - 1).coerceAtLeast(0)
                        is PressInteraction.Press -> pressCount++
                        is PressInteraction.Release, is PressInteraction.Cancel ->
                            pressCount = (pressCount - 1).coerceAtLeast(0)
                    }
                    val nextFocused = focusCount > 0
                    val nextPressed = pressCount > 0
                    if (nextFocused != isFocused || nextPressed != isPressed) {
                        isFocused = nextFocused
                        isPressed = nextPressed
                        invalidateDraw()
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            if (isFocused || isPressed) {
                val r = 10.dp.toPx().coerceAtMost(minOf(size.width, size.height) * 0.48f)
                val cr = CornerRadius(r, r)
                // 1. 高辨识度提亮罩层，确保深浅底色/图标上都能远距离一眼锁定
                drawRoundRect(
                    color = if (isPressed) Color(0x66FFFFFF) else Color(0x4D00F5D4),
                    cornerRadius = cr
                )
                // 2. 外层荧光青宽发光框
                val outerStroke = 5.5.dp.toPx()
                drawRoundRect(
                    color = Color(0xEE00F5D4),
                    topLeft = Offset(outerStroke * 0.35f, outerStroke * 0.35f),
                    size = Size(
                        (size.width - outerStroke * 0.7f).coerceAtLeast(1f),
                        (size.height - outerStroke * 0.7f).coerceAtLeast(1f)
                    ),
                    cornerRadius = cr,
                    style = Stroke(width = outerStroke)
                )
                // 3. 中层纯白超高对比实心粗框
                val innerStroke = 3.dp.toPx()
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(innerStroke * 0.5f, innerStroke * 0.5f),
                    size = Size(
                        (size.width - innerStroke).coerceAtLeast(1f),
                        (size.height - innerStroke).coerceAtLeast(1f)
                    ),
                    cornerRadius = cr,
                    style = Stroke(width = innerStroke)
                )
            }
        }
    }
}

fun Modifier.tvFocusableCard(
    cornerRadius: Dp = 12.dp,
    focusedScale: Float = 1.045f,
    focusedBorderColor: Color = Color.White,
    onClick: () -> Unit
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = tween(durationMillis = 80),
        label = "tvFocusScale"
    )
    val shape = RoundedCornerShape(cornerRadius)
    this
        .scale(scale)
        .onFocusChanged { focused = it.isFocused }
        .then(
            if (focused) {
                Modifier
                    .border(3.5.dp, Color(0xFF00F5D4), shape)
                    .border(2.dp, focusedBorderColor, shape)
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
    val navItems = remember {
        listOf(
            TvNavItem("home", "首页", Icons.Default.Home),
            TvNavItem("search", "搜索", Icons.Default.Search),
            TvNavItem("live", "直播", Icons.Default.LiveTv),
            TvNavItem("music", "音乐", Icons.Default.MusicNote),
            TvNavItem("history", "历史", Icons.Default.History),
            TvNavItem("library", "片库", Icons.Default.Bookmark),
            TvNavItem("settings", "设置", Icons.Default.Settings)
        )
    }

    Column(
        modifier = modifier
            .width(if (isCarMode) 140.dp else 126.dp)
            .fillMaxHeight()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A141C), Color(0xFF071017))
                )
            )
            .padding(vertical = 18.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 18.dp)
        ) {
            Surface(
                modifier = Modifier.size(32.dp),
                shape = RoundedCornerShape(9.dp),
                color = Color(0xFF10B981)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color(0xFF052017),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column {
                Text(
                    text = if (isCarMode) "曜影 车机" else "曜影 TV",
                    color = Color(0xFFF1F8FF),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "v$appVersion",
                    color = Color(0xFF8FB3C8),
                    fontSize = 10.sp
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            navItems.forEach { item ->
                val selected = currentRoute == item.route
                var focused by remember { mutableStateOf(false) }
                val bg = when {
                    focused -> Color(0xFF00E5B0)
                    selected -> Color(0xFF10B981).copy(alpha = 0.22f)
                    else -> Color.Transparent
                }
                val borderStroke = when {
                    focused -> BorderStroke(3.dp, Color.White)
                    selected -> BorderStroke(1.5.dp, Color(0xFF34D399).copy(alpha = 0.65f))
                    else -> null
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bg,
                    border = borderStroke,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isCarMode) 52.dp else 44.dp)
                        .scale(if (focused) 1.04f else 1f)
                        .clip(RoundedCornerShape(12.dp))
                        .onFocusChanged { focused = it.isFocused }
                        .onKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyUp &&
                                (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
                            ) {
                                onSelectRoute(item.route)
                                true
                            } else false
                        }
                        .focusable()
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
                            tint = when {
                                focused -> Color(0xFF042219)
                                selected -> Color(0xFF6EE7B7)
                                else -> Color(0xFFB4C9D8)
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = item.label,
                            color = when {
                                focused -> Color(0xFF042219)
                                selected -> Color.White
                                else -> Color(0xFFC9DAE6)
                            },
                            fontSize = 14.sp,
                            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        var qrFocused by remember { mutableStateOf(false) }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (qrFocused) Color(0xFF00E5B0) else Color.White.copy(alpha = 0.08f),
            border = if (qrFocused) BorderStroke(3.dp, Color.White) else BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .scale(if (qrFocused) 1.04f else 1f)
                .clip(RoundedCornerShape(12.dp))
                .onFocusChanged { qrFocused = it.isFocused }
                .onKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyUp &&
                        (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)
                    ) {
                        onOpenQrPush()
                        true
                    } else false
                }
                .focusable()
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
                    tint = if (qrFocused) Color(0xFF042219) else Color(0xFF6EE7B7),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "扫码推源",
                    color = if (qrFocused) Color(0xFF042219) else Color(0xFFE6F4FA),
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
