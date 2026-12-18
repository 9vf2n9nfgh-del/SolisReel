package com.solisreel.android

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

@Composable
fun FavoritesListSection(onQuickSearch: (String) -> Unit) {
    val context = LocalContext.current
    var favorites by remember { mutableStateOf(PlayerPrefs.listFavorites(context)) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "收藏影片",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        if (favorites.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Text(
                    text = "暂无收藏影片，可在影片详情页右上角点收藏",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            favorites.forEach { fav ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = buildPosterRequest(context, fav.poster),
                            contentDescription = fav.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(width = 56.dp, height = 78.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = fav.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onQuickSearch(fav.title) }) {
                                    Text("搜片")
                                }
                                TextButton(onClick = {
                                    PlayerPrefs.toggleFavorite(context, fav)
                                    favorites = PlayerPrefs.listFavorites(context)
                                }) {
                                    Text("移除")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobilePlayerSettingsCard() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { SolisMotionPrefs.init(context) }
    var playerEngine by remember { mutableStateOf(PlayerPrefs.getPlayerEngine(context)) }
    var defaultSpeed by remember { mutableStateOf(PlayerPrefs.getDefaultSpeed(context)) }
    var resizeMode by remember { mutableStateOf(PlayerPrefs.getResizeMode(context)) }
    var skipIntroSec by remember { mutableStateOf(PlayerPrefs.getSkipIntroSec(context)) }
    var skipOutroSec by remember { mutableStateOf(PlayerPrefs.getSkipOutroSec(context)) }
    var autoNext by remember { mutableStateOf(PlayerPrefs.getAutoNext(context)) }
    var motionEnabled by remember { mutableStateOf(SolisMotionPrefs.isEnabled(context)) }
    var gesturesEnabled by remember { mutableStateOf(PlayerPrefs.getGesturesEnabled(context)) }
    var danmakuApiUrl by remember { mutableStateOf(PlayerPrefs.getDanmakuApiUrl(context)) }

    val speedOptions = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    val resizeOptions = listOf(0 to "自适应", 1 to "铺满", 2 to "拉伸")
    val skipOptions = listOf(0, 30, 60, 90, 120)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "播放器默认设置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = "默认播放内核",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "auto" to "智能切换",
                    "exo" to "EXO",
                    "mpv" to "MPV"
                ).forEach { (eng, label) ->
                    FilterChip(
                        selected = playerEngine == eng,
                        onClick = {
                            playerEngine = eng
                            PlayerPrefs.setPlayerEngine(context, eng)
                        },
                        label = { Text(label) }
                    )
                }
            }
            Text(
                text = "智能切换：常规片源走 EXO 省电流畅，遇杜比视界(DV)或不支持编码自动切 MPV；低版本安卓可手动固定 EXO（播放页也可随时热切换）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = "默认倍速",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                speedOptions.forEach { speed ->
                    FilterChip(
                        selected = defaultSpeed == speed,
                        onClick = {
                            defaultSpeed = speed
                            PlayerPrefs.setDefaultSpeed(context, speed)
                        },
                        label = { Text("${speed}x") }
                    )
                }
            }

            Text(
                text = "默认画面比例",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                resizeOptions.forEach { (mode, label) ->
                    FilterChip(
                        selected = resizeMode == mode,
                        onClick = {
                            resizeMode = mode
                            PlayerPrefs.setResizeMode(context, mode)
                        },
                        label = { Text(label) }
                    )
                }
            }

            Text(
                text = "默认跳过片头",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                skipOptions.forEach { sec ->
                    FilterChip(
                        selected = skipIntroSec == sec,
                        onClick = {
                            skipIntroSec = sec
                            PlayerPrefs.setSkipIntroSec(context, sec)
                        },
                        label = { Text("${sec}s") }
                    )
                }
            }

            Text(
                text = "默认跳过片尾",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                skipOptions.forEach { sec ->
                    FilterChip(
                        selected = skipOutroSec == sec,
                        onClick = {
                            skipOutroSec = sec
                            PlayerPrefs.setSkipOutroSec(context, sec)
                        },
                        label = { Text("${sec}s") }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "自动连播下一集",
                    style = MaterialTheme.typography.bodyMedium
                )
                Switch(
                    checked = autoNext,
                    onCheckedChange = { checked ->
                        autoNext = checked
                        PlayerPrefs.setAutoNext(context, checked)
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "动态特效与动画",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "极光背景、骨架屏、导航弹跳与播放器动效",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = motionEnabled,
                    onCheckedChange = { checked ->
                        motionEnabled = checked
                        SolisMotionPrefs.setEnabled(context, checked)
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "播放器手势控制",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "双击/长按2x/滑动快进亮度音量",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = gesturesEnabled,
                    onCheckedChange = { checked ->
                        gesturesEnabled = checked
                        PlayerPrefs.setGesturesEnabled(context, checked)
                    }
                )
            }

            Text(
                text = "弹幕 API 地址（兼容 danmu_api / 弹弹play）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = danmakuApiUrl,
                    onValueChange = { danmakuApiUrl = it },
                    placeholder = { Text("留空内置腾讯/B站弹幕，可填自建 danmu_api") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    PlayerPrefs.setDanmakuApiUrl(context, danmakuApiUrl)
                    Toast.makeText(context, "弹幕 API 已保存", Toast.LENGTH_SHORT).show()
                }) {
                    Text("保存")
                }
            }
        }
    }
}

@Composable
fun MobileCacheManagementCard() {
    val context = LocalContext.current
    var cacheSize by remember { mutableStateOf(PlayerPrefs.computeCacheSizeMb(context)) }

    SolisGlassCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "缓存管理",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "当前缓存大小",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = cacheSize,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                }
                Button(onClick = {
                    PlayerPrefs.clearAppCache(context)
                    cacheSize = PlayerPrefs.computeCacheSizeMb(context)
                    Toast.makeText(context, "缓存已清理", Toast.LENGTH_SHORT).show()
                }) {
                    Text("一键清理缓存")
                }
            }
        }
    }
}
