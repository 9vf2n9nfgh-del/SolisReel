package com.solisreel.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class CastMember(
    val name: String,
    val role: String
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VodDetailFullScreen(
    detail: VodDetail,
    onBack: () -> Unit,
    onPlayEpisode: (routeName: String, episodes: List<VodEpisode>, index: Int) -> Unit,
    onQuickSearch: (String) -> Unit,
    isLoadingRoutes: Boolean = false
) {
var scrapedMeta by remember(detail.title) { mutableStateOf<ScrapedMeta?>(null) }
LaunchedEffect(detail.title) {
    kotlinx.coroutines.delay(450L)
scrapedMeta = withContext(Dispatchers.IO) { MetadataScraper.fetchMetadata(detail.title) }
}
    val context = LocalContext.current
    var isFavorite by remember(detail.sourceKey, detail.id) {
        mutableStateOf(PlayerPrefs.isFavorite(context, detail.sourceKey, detail.id))
    }
       val savedHistory = remember(detail.sourceKey, detail.id, detail.title) { PlayerPrefs.getWatchHistoryItem(context, detail.sourceKey, detail.id, detail.title) }
    val routes = detail.routes
    val initialRouteIndex = remember(routes, savedHistory) { if (routes.isEmpty() || savedHistory == null) 0 else routes.indexOfFirst { it.name == savedHistory.routeName }.takeIf { it >= 0 } ?: 0 }
    val rememberedRoute = remember(routes, savedHistory) { if (savedHistory == null) null else routes.firstOrNull { it.name == savedHistory.routeName } }
    val rememberedEpIndex = remember(rememberedRoute, savedHistory) { if (rememberedRoute == null || savedHistory == null) -1 else rememberedRoute.episodes.indexOfFirst { (savedHistory.episodeUrl.isNotBlank() && it.url == savedHistory.episodeUrl) || (savedHistory.episodeName.isNotBlank() && it.name == savedHistory.episodeName) } }
    val playButtonText = remember(savedHistory, rememberedRoute, rememberedEpIndex) { val ep = rememberedRoute?.episodes?.getOrNull(rememberedEpIndex); if (savedHistory != null && ep != null) { val timeSuffix = if (savedHistory.positionMs > 3000L) " (${formatPlaybackTime(savedHistory.positionMs)})" else ""; "▶  继续播放 ${ep.name}$timeSuffix" } else "▶  播放" }
   var selectedRouteIndex by rememberSaveable(detail.id, detail.sourceKey) { mutableIntStateOf(initialRouteIndex) }
    var hasAppliedHistoryRoute by rememberSaveable(detail.id, detail.sourceKey) { mutableStateOf(false) }
    LaunchedEffect(routes, savedHistory) { if (!hasAppliedHistoryRoute && routes.isNotEmpty()) { hasAppliedHistoryRoute = true; if (savedHistory != null) { val matchedRouteIdx = routes.indexOfFirst { it.name == savedHistory.routeName }; if (matchedRouteIdx >= 0) selectedRouteIndex = matchedRouteIdx } } }
    val safeRouteIndex = selectedRouteIndex.coerceIn(0, (routes.size - 1).coerceAtLeast(0))
    val currentRoute = routes.getOrNull(safeRouteIndex)
    val episodes = currentRoute?.episodes.orEmpty()
    val savedEpIndex = remember(currentRoute, savedHistory) { if (currentRoute == null || savedHistory == null) 0 else currentRoute.episodes.indexOfFirst { (savedHistory.episodeUrl.isNotBlank() && it.url == savedHistory.episodeUrl) || (savedHistory.episodeName.isNotBlank() && it.name == savedHistory.episodeName) }.takeIf { it >= 0 } ?: 0 }
    var selectedEpisodeIndex by rememberSaveable(detail.id, detail.sourceKey, safeRouteIndex) { mutableIntStateOf(savedEpIndex) }
    LaunchedEffect(currentRoute, savedEpIndex) { if (currentRoute != null && currentRoute.episodes.isNotEmpty()) selectedEpisodeIndex = savedEpIndex }
    val safeEpisodeIndex = if (episodes.isEmpty()) {
        -1
    } else {
        selectedEpisodeIndex.coerceIn(0, episodes.lastIndex)
    }

    var selectedPageIndex by rememberSaveable(detail.id, detail.sourceKey, safeRouteIndex) {
        mutableIntStateOf(if (safeEpisodeIndex >= 0) safeEpisodeIndex / 50 else 0)
    }

    val cleanSynopsis = remember(detail.description) {
        detail.description
            .replace(Regex("<[^>]*>"), "")
            .replace("&nbsp;", " ")
            .trim()
    }
    var synopsisExpanded by rememberSaveable(detail.id, detail.sourceKey) { mutableStateOf(false) }
    var synopsisOverflow by remember { mutableStateOf(false) }

   val extractedYear: String = remember(cleanSynopsis) {
       Regex("""(?:年份|年代)\s*[:：]\s*([^\n\r|]+)""")
           .find(cleanSynopsis)?.groupValues?.getOrNull(1)?.trim().orEmpty()
           .ifEmpty { Regex("""\b(19\d{2}|20\d{2})\b""").find(cleanSynopsis)?.value.orEmpty() }
   }
   val extractedArea: String = remember(cleanSynopsis) {
       Regex("""(?:地区|国家)\s*[:：]\s*([^\n\r|]+)""").find(cleanSynopsis)?.groupValues?.getOrNull(1)?.trim().orEmpty()
   }
   val extractedType: String = remember(cleanSynopsis) {
       Regex("""(?:类型|分类)\s*[:：]\s*([^\n\r|]+)""").find(cleanSynopsis)?.groupValues?.getOrNull(1)?.trim().orEmpty()
   }
   val extractedRemarks: String = remember(cleanSynopsis) {
       Regex("""(?:状态|备注|更新|评分)\s*[:：]\s*([^\n\r|]+)""").find(cleanSynopsis)?.groupValues?.getOrNull(1)?.trim().orEmpty()
   }
   val extractedDirector: String = remember(cleanSynopsis) {
       Regex("""导演\s*[:：]\s*([^\n\r|]+)""").find(cleanSynopsis)?.groupValues?.getOrNull(1)?.trim().orEmpty()
   }
   val extractedActors: String = remember(cleanSynopsis) {
       Regex("""(?:主演|演员)\s*[:：]\s*([^\n\r|]+)""").find(cleanSynopsis)?.groupValues?.getOrNull(1)?.trim().orEmpty()
   }
   val metaTags: List<String> = remember(extractedYear, extractedArea, extractedType, extractedRemarks) {
        listOf<String>(extractedYear, extractedArea, extractedType, extractedRemarks)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    val castMembers = remember(extractedDirector, extractedActors) {
        val list = mutableListOf<CastMember>()
        val seen = mutableSetOf<String>()
        fun addTokens(raw: String, role: String) {
            raw.split(",", "，", "/", "、", ";", "|")
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals("未知", ignoreCase = true) }
                .forEach { name ->
                    if (seen.add("$role:$name")) {
                        list.add(CastMember(name = name, role = role))
                    }
                }
        }
        addTokens(extractedDirector, "导演")
        addTokens(extractedActors, "主演")
        list
    }
val displayYear = scrapedMeta?.year?.trim()?.takeIf { it.isNotEmpty() } ?: extractedYear
val displayArea = scrapedMeta?.area?.trim()?.takeIf { it.isNotEmpty() } ?: extractedArea
val displayGenres = scrapedMeta?.genres?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }?.joinToString(" · ") ?: extractedType
val doubanRatingTag = scrapedMeta?.rating?.trim()?.takeIf { it.isNotEmpty() }?.let { "豆瓣 $it" }
val mergedMetaTags: List<String> = remember(displayYear, displayArea, displayGenres, extractedRemarks, doubanRatingTag) {
    listOfNotNull(doubanRatingTag, displayYear, displayArea, displayGenres, extractedRemarks)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
}
val displaySynopsis = remember(cleanSynopsis, detail.description, scrapedMeta) {
    val scrapedSummary = scrapedMeta?.summary?.trim().orEmpty()
    if ((detail.description.trim().length < 20 || cleanSynopsis.length < 20) && scrapedSummary.isNotEmpty()) {
        scrapedSummary
    } else {
        cleanSynopsis
    }
}
val displayCast: List<CastAvatar> = remember(scrapedMeta, castMembers) {
    val scraped = scrapedMeta?.cast?.filter { it.name.isNotBlank() }.orEmpty()
    if (scraped.isNotEmpty()) {
        scraped
    } else {
        castMembers.map { CastAvatar(name = it.name, role = it.role, avatarUrl = "") }
    }
}

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (detail.poster.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp)
            ) {
                AsyncImage(
                    model = buildPosterRequest(context, detail.poster),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(4.dp)
                        .alpha(0.62f)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.15f),
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.62f),
                                    MaterialTheme.colorScheme.background
                                )
                            )
                        )
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                        modifier = Modifier.size(40.dp)
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.Filled.ArrowBack,
                                contentDescription = "返回",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                        modifier = Modifier.size(40.dp)
                    ) {
                        IconButton(
                            onClick = {
                                isFavorite = PlayerPrefs.toggleFavorite(
                                    context,
                                    FavoriteVod(
                                        id = detail.id,
                                        sourceKey = detail.sourceKey,
                                        title = detail.title,
                                        poster = detail.poster,
                                        savedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                        ) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = "收藏",
                                tint = if (isFavorite) Color(0xFFE53935) else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Surface(
                        modifier = Modifier
                            .width(114.dp)
                            .height(158.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        tonalElevation = 2.dp
                    ) {
                        AsyncImage(
                            model = buildPosterRequest(context, detail.poster),
                            contentDescription = detail.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp))
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = detail.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (mergedMetaTags.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                for (tag: String in mergedMetaTags) {
                                    val isRemarks = (tag == extractedRemarks.trim() && extractedRemarks.isNotBlank()) || tag == doubanRatingTag
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (isRemarks) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
                                        } else {
                                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.68f)
                                        }
                                    ) {
                                        Text(
                                            text = tag,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isRemarks) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            },
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        val crewSummary = remember(extractedDirector, extractedActors) {
                            buildList {
                                if (extractedDirector.isNotBlank()) add("导演：${extractedDirector.trim()}")
                                if (extractedActors.isNotBlank()) add("主演：${extractedActors.trim()}")
                            }.joinToString("\n")
                        }
                        if (crewSummary.isNotBlank()) {
                            Text(
                                text = crewSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            }

            if (displaySynopsis.isNotBlank()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = displaySynopsis,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (synopsisExpanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 20.sp,
                            onTextLayout = { result ->
                                if (!synopsisExpanded) {
                                    synopsisOverflow = result.hasVisualOverflow
                                }
                            }
                        )
                        if (synopsisOverflow || synopsisExpanded) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = if (synopsisExpanded) "收起" else "展开",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { synopsisExpanded = !synopsisExpanded }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        if (displayCast.isNotEmpty()) { item { Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, shadowElevation = 2.dp, border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)), modifier = Modifier.fillMaxWidth()) { Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text("演职员", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text("点击头像或名字全源搜索", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }; LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(displayCast) { member -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(84.dp).clickable { onQuickSearch(member.name) }) { Box(modifier = Modifier.size(84.dp, 110.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) { if (member.avatarUrl.isNotBlank()) { val req = remember(member.avatarUrl) { buildPosterRequest(context, member.avatarUrl) }; AsyncImage(model = req, contentDescription = member.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } else { Text(member.name.take(1), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) } }; Spacer(Modifier.height(6.dp)); Text(member.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center); Text(member.role, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) } } } } } } } 
        
            item {
                if (isLoadingRoutes && routes.isEmpty()) {
                    Button(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(25.dp)
                    ) {
                        Text("正在加载线路...")
                    }
                } else {
                SolisGradientCtaButton(text = playButtonText, modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (rememberedRoute != null && rememberedEpIndex >= 0) { onPlayEpisode(rememberedRoute.name, rememberedRoute.episodes, rememberedEpIndex) } else if (currentRoute != null && episodes.isNotEmpty()) { val playIdx = if (safeEpisodeIndex >= 0) safeEpisodeIndex else 0; onPlayEpisode(currentRoute.name, episodes, playIdx) }
                    },
                )
                }
            }
            if (isLoadingRoutes && routes.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 1.dp,
                        shadowElevation = 2.dp,
                        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("选集", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "正在解析网盘线路与选集...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (routes.isNotEmpty()) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 1.dp,
                       shadowElevation = 2.dp,
                       border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)) 
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        var routesExpanded by remember(detail.id) { mutableStateOf(false) }
                        Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "选集",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${routes.size} 条线路",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (routes.size > 3) {
                                    Text(
                                        text = if (routesExpanded) "收起 ▲" else "展开 (+${routes.size - 3}) ▼",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { routesExpanded = !routesExpanded }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            }

                            val visibleRoutes = if (routesExpanded) routes else routes.take(3)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            visibleRoutes.withIndex().chunked(3).forEach { rowRoutes ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowRoutes.forEach { (index, route) ->
                                        val selected = index == safeRouteIndex
                                        SolisPillChip(
                                            text = route.name,
                                            selected = selected,
                                            leadingCheck = true,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                selectedRouteIndex = index
                                                selectedEpisodeIndex = 0
                                                selectedPageIndex = 0
                                            }
                                        )
                                    }
                                    repeat(3 - rowRoutes.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                            var reverseEpisodes by remember(safeRouteIndex) { mutableStateOf(false) }
                            var showEpisodeGridDialog by remember { mutableStateOf(false) }

                            if (episodes.size > 1) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "共 ${episodes.size} 集",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SolisPillChip(
                                            text = if (reverseEpisodes) "倒序 ↑" else "正序 ↓",
                                            selected = reverseEpisodes,
                                            onClick = { reverseEpisodes = !reverseEpisodes }
                                        )
                                        SolisPillChip(
                                            text = "全部选集 (${episodes.size})",
                                            selected = showEpisodeGridDialog,
                                            onClick = { showEpisodeGridDialog = true }
                                        )
                                    }
                                }
                            }

                            if (showEpisodeGridDialog && currentRoute != null) {
                                androidx.compose.ui.window.Dialog(
                                    onDismissRequest = { showEpisodeGridDialog = false },
                                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(22.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        tonalElevation = 8.dp,
                                        modifier = Modifier
                                            .fillMaxWidth(0.94f)
                                            .heightIn(max = 520.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "全部选集 (${episodes.size})",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    SolisPillChip(
                                                        text = if (reverseEpisodes) "倒序 ↑" else "正序 ↓",
                                                        selected = reverseEpisodes,
                                                        onClick = { reverseEpisodes = !reverseEpisodes }
                                                    )
                                                    SolisPillChip(
                                                        text = "关闭",
                                                        selected = false,
                                                        onClick = { showEpisodeGridDialog = false }
                                                    )
                                                }
                                            }
                                            val indexedAll = remember(episodes, reverseEpisodes) {
                                                val pairs = episodes.mapIndexed { idx, ep -> idx to ep }
                                                if (reverseEpisodes) pairs.reversed() else pairs
                                            }
                                            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                                                columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(4),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 120.dp, max = 420.dp)
                                            ) {
                                                items(indexedAll.size) { pos ->
                                                    val (origIdx, ep) = indexedAll[pos]
                                                    val active = origIdx == safeEpisodeIndex
                                                    Surface(
                                                        shape = RoundedCornerShape(12.dp),
                                                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .clickable {
                                                                selectedEpisodeIndex = origIdx
                                                                showEpisodeGridDialog = false
                                                                onPlayEpisode(currentRoute.name, episodes, origIdx)
                                                            }
                                                    ) {
                                                        Box(
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Text(
                                                                text = ep.name.ifBlank { "${origIdx + 1}" },
                                                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            val pageSize = 50
                            val pageCount = ((episodes.size + pageSize - 1) / pageSize).coerceAtLeast(1)
                            val safePageIndex = selectedPageIndex.coerceIn(0, pageCount - 1)

                            if (episodes.size > pageSize) {
                                val pageLabels = remember(episodes.size) {
                                    (0 until pageCount).map { page ->
                                        val start = page * pageSize + 1
                                        val end = ((page + 1) * pageSize).coerceAtMost(episodes.size)
                                        "$start-$end"
                                    }
                                }
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    itemsIndexed(pageLabels) { pageIndex, label ->
                                        val selected = pageIndex == safePageIndex; SolisPillChip(text = label, selected = selected, leadingCheck = false, onClick = { selectedPageIndex = pageIndex })
                                    }
                                }
                            }

                            if (episodes.isNotEmpty() && currentRoute != null) {
                                val orderedIndexed = remember(episodes, reverseEpisodes) {
                                    val pairs = episodes.mapIndexed { idx, ep -> idx to ep }
                                    if (reverseEpisodes) pairs.reversed() else pairs
                                }
                                val startIdx = safePageIndex * pageSize
                                val endIdx = (startIdx + pageSize).coerceAtMost(orderedIndexed.size)
                                val pageEpisodes = orderedIndexed.subList(startIdx, endIdx)

                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pageEpisodes.chunked(2).forEach { rowEpisodes ->
                                       Row(
                                           modifier = Modifier.fillMaxWidth(),
                                           horizontalArrangement = Arrangement.spacedBy(8.dp)
                                           ) {
                                           rowEpisodes.forEach { (absoluteIndex, episode) ->
                                        val isSelected = absoluteIndex == safeEpisodeIndex
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                            border = if (isSelected) {
                                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                            } else {
                                                null
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .clickable {
                                                    selectedEpisodeIndex = absoluteIndex
                                                    onPlayEpisode(currentRoute.name, episodes, absoluteIndex)
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = episode.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                    color = if (isSelected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (isSelected) {
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text(
                                                        text = "当前",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                           if (rowEpisodes.size == 1) {
                                               Spacer(modifier = Modifier.weight(1f))
                                           }
                                       }
                                    }
                                }
                            } else {
                                Text(
                                    text = "暂无剧集",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            }
        }
    }

private fun formatPlaybackTime(positionMs: Long): String {
    val totalSeconds = (positionMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    val mm = minutes.toString().padStart(2, '0')
    val ss = seconds.toString().padStart(2, '0')
    return if (hours > 0L) "$hours:$mm:$ss" else "$mm:$ss"
}
