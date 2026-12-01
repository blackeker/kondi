package com.myanim.kondi.ui.provider

import com.myanim.kondi.ui.theme.TextPrimary
import com.myanim.kondi.ui.theme.SurfaceBackground
import com.myanim.kondi.ui.theme.SurfaceCard
import com.myanim.kondi.ui.theme.TextSecondary
import com.myanim.kondi.ui.theme.AccentBlue
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.myanim.kondi.data.provider.ProviderVideo
import com.myanim.kondi.data.provider.ProviderDetail
import com.myanim.kondi.data.provider.ProviderSource
import com.myanim.kondi.data.local.Favorite
import com.myanim.kondi.data.download.VideoDownloadManager
import com.myanim.kondi.data.local.DownloadStatus
import com.myanim.kondi.ui.common.*
import com.myanim.kondi.ui.theme.StatusSuccess
import com.myanim.kondi.ui.theme.*
import kotlinx.coroutines.launch

private val DarkCardBg = Color(0xFF13141F)
private val DarkSurfaceAlt = Color(0xFF181926)
private val DarkCardBorder = Color(0xFF26283D)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderHomeScreen(
    viewModel: ProviderViewModel,
    onVideoClick: (String) -> Unit,
    onBackToHome: () -> Unit = {},
    onStorageClick: () -> Unit = {},
    onSnifferClick: () -> Unit = {},
    accentColor: Color = Color(0xFF10B981),
    darkGradientColor: Color = SurfaceBackground
) {
    val config = viewModel.config
    val popularVideos by viewModel.popularVideos.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isSearchLoading by viewModel.isSearchLoading.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Popüler, 1: Favoriler

    BackHandler {
        when {
            isSearchActive || searchQuery.isNotBlank() -> {
                isSearchActive = false
                searchQuery = ""
                viewModel.clearSearch()
            }
            selectedTab != 0 -> {
                selectedTab = 0
            }
            else -> {
                onBackToHome()
            }
        }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Hızlı Arka Plan İndirmesi
    val startDirectDownload: (ProviderVideo) -> Unit = { video ->
        scope.launch {
            Toast.makeText(context, "Kaynak aranıyor...", Toast.LENGTH_SHORT).show()
            try {
                val detail = viewModel.scraper.getVideoDetails(video.url)
                if (detail != null) {
                    val primarySource = detail.sources.firstOrNull()
                    if (primarySource != null) {
                        val downloadManager = VideoDownloadManager.getInstance(context)
                        val fileName = com.myanim.kondi.data.download.DownloadUtils.sanitizeFileName("${detail.title}.mp4")
                        val existingDownload = downloadManager.downloadsFlow.value.find { it.title == fileName }
                        if (existingDownload != null && existingDownload.status == DownloadStatus.COMPLETED.name) {
                            Toast.makeText(context, "Bu video zaten indirilmiş!", Toast.LENGTH_SHORT).show()
                            return@launch
                        }
                        val mainUrl = viewModel.config.mainUrl
                        val downloadUrl = if (!primarySource.url.contains(".m3u8") && !primarySource.url.contains(".mp4")) {
                            "film://resolve?url=${java.net.URLEncoder.encode(primarySource.url, "UTF-8")}&referer=${java.net.URLEncoder.encode(mainUrl, "UTF-8")}"
                        } else {
                            primarySource.url
                        }
                        downloadManager.startDownload(
                            title = fileName,
                            url = downloadUrl,
                            source = viewModel.providerId.uppercase(),
                            headers = mapOf("Referer" to "$mainUrl/"),
                            forceDisplayName = true
                        )
                        Toast.makeText(context, "İndirme başlatıldı: ${detail.title}", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "İndirilebilir kaynak bulunamadı.", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(context, "Video detayları alınamadı.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "İndirme hatası: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Debounced Search
    LaunchedEffect(searchQuery) {
        val trimmed = searchQuery.trim()
        if (trimmed.length >= 2) {
            kotlinx.coroutines.delay(400L)
            viewModel.search(trimmed)
        } else if (trimmed.isEmpty()) {
            viewModel.clearSearch()
        }
    }

    val displayList = remember(isSearchActive, searchQuery, searchResults, popularVideos) {
        val list = if (isSearchActive && searchQuery.trim().length >= 2) searchResults else popularVideos
        list.distinctBy { it.url }
    }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceBackground)
            ) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBackToHome) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Geri",
                                tint = TextPrimary
                            )
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF10B981)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Movie,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = config.name,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { isSearchActive = !isSearchActive }) {
                            Icon(
                                imageVector = if (isSearchActive) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = "Ara",
                                tint = if (isSearchActive) Color(0xFF10B981) else TextPrimary
                            )
                        }
                        IconButton(onClick = { viewModel.retryPopular() }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Yenile",
                                tint = TextPrimary
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceBackground)
                )

                // Arama Kutusu
                AnimatedVisibility(
                    visible = isSearchActive,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        placeholder = {
                            Text(
                                text = "${config.name}'de film veya dizi ara...",
                                color = TextSecondary.copy(alpha = 0.6f),
                                fontSize = 13.sp
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = {
                                    searchQuery = ""
                                    viewModel.clearSearch()
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = "Temizle", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = DarkSurfaceAlt,
                            unfocusedContainerColor = DarkSurfaceAlt,
                            focusedBorderColor = Color(0xFF10B981),
                            unfocusedBorderColor = DarkCardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }

                // Sade İki Sekme (Haplar)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ProviderTabPill(
                        label = if (isSearchActive && searchQuery.isNotBlank()) "Arama (${searchResults.size})" else "Popüler Filmler & Diziler",
                        count = if (isSearchActive && searchQuery.isNotBlank()) searchResults.size else popularVideos.size,
                        isSelected = selectedTab == 0,
                        accentColor = Color(0xFF10B981),
                        modifier = Modifier.weight(1f),
                        onClick = { selectedTab = 0 }
                    )

                    ProviderTabPill(
                        label = "Favorilerim",
                        count = favorites.size,
                        isSelected = selectedTab == 1,
                        accentColor = Color(0xFF10B981),
                        modifier = Modifier.weight(1f),
                        onClick = { selectedTab = 1 }
                    )
                }

                HorizontalDivider(color = DarkCardBorder.copy(alpha = 0.5f), thickness = 0.8.dp)
            }
        },
        containerColor = SurfaceBackground,
        modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (selectedTab == 0) {
                // --- FİLM & DİZİ LİSTESİ (2 SÜTUNLU ŞIK AFİŞ IZGARASI) ---
                if ((isLoading || isSearchLoading) && displayList.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color(0xFF10B981), strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
                    }
                } else if (displayList.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(Icons.Default.MovieFilter, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(36.dp))
                            Text(
                                text = if (searchQuery.isNotBlank()) "Aradığınız yapım bulunamadı" else "İçerik yüklenemedi",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    val gridState = rememberLazyGridState()
                    val shouldLoadMore by remember {
                        derivedStateOf {
                            val total = gridState.layoutInfo.totalItemsCount
                            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                            total > 0 && last >= total - 4
                        }
                    }

                    LaunchedEffect(shouldLoadMore) {
                        if (shouldLoadMore && !isSearchActive) {
                            viewModel.loadMorePopular()
                        }
                    }

                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(displayList, key = { index, video -> "${video.url}_$index" }) { index, video ->
                            ProviderMovieGridCard(
                                video = video,
                                onClick = { onVideoClick(video.url) },
                                onDownloadClick = { startDirectDownload(video) }
                            )
                        }
                    }
                }
            } else {
                // --- FAVORİLERİM ---
                if (favorites.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(Icons.Default.FavoriteBorder, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(36.dp))
                            Text(
                                text = "Henüz favorilere eklenmiş yapım yok",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(favorites, key = { index, fav -> "${fav.url}_$index" }) { index, fav ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onVideoClick(fav.url) },
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                                border = BorderStroke(1.dp, DarkCardBorder)
                            ) {
                                Column {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(0.68f)
                                            .background(Color.Black)
                                    ) {
                                        AsyncImage(
                                            model = fav.posterUrl,
                                            contentDescription = fav.title,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    Text(
                                        text = fav.title,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderTabPill(
    label: String,
    count: Int,
    isSelected: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) DarkSurfaceAlt else DarkCardBg
        ),
        border = BorderStroke(
            1.dp,
            if (isSelected) accentColor.copy(alpha = 0.7f) else DarkCardBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                color = if (isSelected) TextPrimary else TextSecondary,
                fontSize = 12.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
            )
            if (count > 0 && isSelected) {
                Spacer(modifier = Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(accentColor)
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = count.toString(),
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun ProviderMovieGridCard(
    video: ProviderVideo,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(1.dp, DarkCardBorder.copy(alpha = 0.7f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.68f)
                    .background(Color.Black)
            ) {
                AsyncImage(
                    model = video.posterUrl,
                    contentDescription = video.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                if (!video.rating.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.8f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "⭐ ${video.rating}",
                            color = Color(0xFFFFB800),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                IconButton(
                    onClick = onDownloadClick,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF10B981).copy(alpha = 0.9f))
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Hızlı İndir",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Text(
                text = video.title,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
            )
        }
    }
}

private fun extractSeasonAndEpisode(source: ProviderSource): Pair<Int, Int> {
    val seasonRegex = Regex("""(?:(\d+)\.\s*[Ss]ezon|[Ss]ezon\s*(\d+)|/(\d+)-sezon/|/sezon-(\d+)/|season-(\d+))""")
    val epRegex = Regex("""(?:(\d+)\.\s*[Bb]ölüm|[Bb]ölüm\s*(\d+)|/(\d+)-bolum|/bolum-(\d+)|\bep=(\d+))""")

    val sMatch = seasonRegex.find(source.name) ?: seasonRegex.find(source.url)
    val season = sMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() && it.toIntOrNull() != null }?.toIntOrNull() ?: 1

    val eMatch = epRegex.find(source.name) ?: epRegex.find(source.url)
    val ep = eMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() && it.toIntOrNull() != null }?.toIntOrNull() ?: 0

    return Pair(season, ep)
}

@Composable
fun ProviderSeasonDownloadDialog(
    seasonNumber: Int,
    episodes: List<ProviderSource>,
    title: String,
    initialAudio: String = "dual",
    onDismiss: () -> Unit,
    onDownloadKondi: (selectedAudio: String) -> Unit,
    onDownloadHdwp: (selectedAudio: String) -> Unit
) {
    var selectedAudio by remember { mutableStateOf(initialAudio) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Download, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(24.dp))
                Text(
                    text = if (seasonNumber > 0) "Sezon $seasonNumber İndir" else "Tüm Bölümleri İndir",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "\"$title\" dizisine ait ${if (seasonNumber > 0) "Sezon $seasonNumber kapsamındaki " else ""}${episodes.size} bölümün tamamı indirme kuyruğuna eklenecektir.",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Daha önce indirilmiş olan bölümler otomatik olarak atlanacaktır. İndirmeler arka planda sırayla yürütülür.",
                    color = TextSecondary.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall
                )

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Dil / Ses Seçimi:",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "dual" to "DUAL",
                        "dublaj" to "Dublaj",
                        "altyazi" to "Altyazı"
                    ).forEach { (key, label) ->
                        val isSelected = selectedAudio == key
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) AccentBlue else Neutral900)
                                .clickable { selectedAudio = key }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) Color.Black else TextSecondary,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onDownloadKondi(selectedAudio) },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, tint = Color.Black)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Kondi İle İndir (${episodes.size} Bölüm)", color = Color.Black, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { onDownloadHdwp(selectedAudio) },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusSuccess),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Send, contentDescription = null, tint = TextPrimary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("HDWP / WhatsApp ile Gönder", color = TextPrimary, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("Vazgeç", color = TextSecondary)
                }
            }
        },
        dismissButton = null,
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
fun SingleEpisodeDownloadDialog(
    title: String,
    initialAudio: String = "dublaj",
    onDismiss: () -> Unit,
    onConfirm: (selectedAudio: String) -> Unit
) {
    var selectedAudio by remember { mutableStateOf(if (initialAudio == "dual") "dublaj" else initialAudio) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Download, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(24.dp))
                Text(
                    text = "İndirme Seçeneği",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Text(
                    text = "Lütfen indirmek istediğiniz ses / altyazı formatını seçin:",
                    color = TextSecondary,
                    fontSize = 13.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "dublaj" to "🎙️ Dublaj",
                        "altyazi" to "📝 Altyazı",
                        "dual" to "⚡ DUAL"
                    ).forEach { (key, label) ->
                        val isSelected = selectedAudio == key
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) AccentBlue else Neutral900)
                                .clickable { selectedAudio = key }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) Color.Black else TextSecondary,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedAudio) },
                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("İndirmeyi Başlat", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("İptal", color = TextSecondary)
            }
        },
        containerColor = SurfaceDark
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderDetailScreen(
    videoUrl: String,
    viewModel: ProviderDetailViewModel,
    onBackClick: () -> Unit,
    onVideoClick: (String, String) -> Unit,
    accentColor: Color = AccentBlue,
    darkGradientColor: Color = SurfaceBackground
) {
    val context = LocalContext.current
    val detail by viewModel.videoDetail.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isFavorite by viewModel.isFavorite.collectAsStateWithLifecycle()

    var showSourceDialog by remember { mutableStateOf(false) }
    var seasonToDownload by remember { mutableStateOf<Pair<Int, List<ProviderSource>>?>(null) }
    var singleDownloadToConfirm by remember { mutableStateOf<Pair<ProviderSource, String>?>(null) }
    val scope = rememberCoroutineScope()
    val prefs = remember { com.myanim.kondi.data.prefs.UserPreferencesManager.getInstance(context) }
    val downloadManager = remember { VideoDownloadManager.getInstance(context) }
    var preferredAudio by remember { mutableStateOf(prefs.preferredFilmAudio) }

    var pendingDownloadAction by remember { mutableStateOf<((wifiOnly: Boolean) -> Unit)?>(null) }
    var showMobileDataDialog by remember { mutableStateOf(false) }

    fun executeWithNetworkCheck(action: (wifiOnly: Boolean) -> Unit) {
        if (downloadManager.isWifiConnected()) {
            action(false)
        } else {
            if (prefs.askBeforeMobileDownload) {
                pendingDownloadAction = action
                showMobileDataDialog = true
            } else {
                action(!prefs.downloadOverMobileAllowed)
            }
        }
    }

    val playableSources = remember(detail?.sources) {
        detail?.sources?.filter { !it.quality.equals("Dizi", ignoreCase = true) && !it.url.contains("/bolum-") && !it.url.contains("/sezon-") } ?: emptyList()
    }

    val groupedSeasons = remember(detail?.sources) {
        val sources = detail?.sources ?: emptyList()
        val isSeries = sources.any { s ->
            val lower = (s.name + " " + s.url + " " + (s.quality ?: "")).lowercase()
            lower.contains("bölüm") || lower.contains("bolum") || lower.contains("sezon") || lower.contains("dizi") || lower.contains("ep=")
        }
        if (isSeries && sources.size > 1) {
            sources
                .filter { it.quality.equals("Dizi", ignoreCase = true) || it.name.contains("Bölüm", ignoreCase = true) || it.url.contains("/bolum-") }
                .groupBy { extractSeasonAndEpisode(it).first }
                .toSortedMap()
        } else {
            emptyMap()
        }
    }

    LaunchedEffect(videoUrl) {
        viewModel.loadVideoDetails(videoUrl)
        viewModel.checkFavoriteStatus(videoUrl)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        darkGradientColor,
                        SurfaceBackground  // Solid pitch black
                    )
                )
            )
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                GlassyTopAppBar(
                    title = { Text(detail?.title ?: "Detaylar", color = TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = onBackClick) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri", tint = TextPrimary)
                        }
                    },
                    actions = {
                        IconButton(onClick = { detail?.let { viewModel.toggleFavorite(it) } }) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Favori",
                                tint = if (isFavorite) accentColor else Color.White
                            )
                        }
                    }
                )
            }
        ) { padding ->
            if (errorMessage != null && detail == null) {
                ErrorState(message = errorMessage!!, onRetry = { viewModel.loadVideoDetails(videoUrl) })
            } else if (isLoading && detail == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accentColor)
                }
            } else {
                detail?.let { videoInfo ->
                    LazyColumn(
                        modifier = Modifier
                            .padding(padding)
                            .fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(240.dp)
                            ) {
                                AsyncImage(
                                    model = videoInfo.posterUrl,
                                    contentDescription = videoInfo.title,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }

                        item {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = videoInfo.title,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )

                                Spacer(modifier = Modifier.height(20.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val primarySource = playableSources.firstOrNull() ?: videoInfo.sources.firstOrNull()
                                            if (primarySource != null) {
                                                onVideoClick(primarySource.url, videoInfo.title)
                                            } else {
                                                Toast.makeText(context, "Oynatılabilir kaynak bulunamadı.", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, null, tint = Color.Black)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Oynat", color = Color.Black, fontWeight = FontWeight.Bold)
                                    }

                                    // Direct Download or Season Download Button
                                    Button(
                                        onClick = {
                                            if (playableSources.isNotEmpty()) {
                                                val primarySource = playableSources.firstOrNull()
                                                if (primarySource != null) {
                                                    singleDownloadToConfirm = primarySource to videoInfo.title
                                                }
                                            } else if (groupedSeasons.isNotEmpty()) {
                                                val firstSeason = groupedSeasons.keys.firstOrNull() ?: 1
                                                val firstSeasonEps = groupedSeasons[firstSeason] ?: videoInfo.sources
                                                seasonToDownload = firstSeason to firstSeasonEps
                                            } else {
                                                Toast.makeText(context, "İndirilebilir kaynak bulunamadı.", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Neutral900),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Download, null, tint = TextPrimary)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (playableSources.isNotEmpty()) "İndir" else if (groupedSeasons.isNotEmpty()) "Sezon İndir" else "İndir",
                                            color = TextPrimary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    // WP Send Button
                                    Button(
                                        onClick = {
                                            val primarySource = videoInfo.sources.firstOrNull()
                                            if (primarySource != null) {
                                                com.myanim.kondi.util.NetworkUtils.sendHdwpDownload(context, primarySource.url) { success: Boolean, message: String ->
                                                    (context as? android.app.Activity)?.runOnUiThread {
                                                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            } else {
                                                Toast.makeText(context, "Gönderilecek kaynak bulunamadı.", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = StatusSuccess),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Send, null, tint = TextPrimary)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("WP", color = TextPrimary, fontWeight = FontWeight.Bold)
                                    }

                                    Button(
                                        onClick = { showSourceDialog = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = Neutral900),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.List, null, tint = TextPrimary)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Kaynaklar", color = TextPrimary, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        if (!videoInfo.description.isNullOrBlank()) {
                            item {
                                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text("Açıklama", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(videoInfo.description, color = Color.LightGray, fontSize = 14.sp)
                                }
                            }
                        }

                        if (videoInfo.tags.isNotEmpty()) {
                            item {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text("Etiketler", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    androidx.compose.foundation.lazy.LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(videoInfo.tags) { tag ->
                                            SuggestionChip(
                                                onClick = {},
                                                label = { Text(tag, color = TextPrimary) },
                                                border = BorderStroke(0.5.dp, AccentBlue)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (groupedSeasons.isNotEmpty()) {
                            item(key = "audio_preference_bar") {
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    colors = CardDefaults.cardColors(containerColor = Neutral900),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = "Varsayılan Ses / Dublaj Tercihi:",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextSecondary
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf(
                                                "dual" to "DUAL / Otomatik",
                                                "dublaj" to "Türkçe Dublaj",
                                                "altyazi" to "Altyazılı"
                                            ).forEach { (key, label) ->
                                                val isSelected = preferredAudio == key
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(if (isSelected) accentColor else SurfaceCard)
                                                        .clickable {
                                                            preferredAudio = key
                                                            prefs.preferredFilmAudio = key
                                                        }
                                                        .padding(vertical = 8.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = label,
                                                        color = if (isSelected) Color.Black else TextPrimary,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                        fontSize = 11.sp
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            groupedSeasons.forEach { (seasonNum, seasonEpisodes) ->
                                item(key = "season_header_$seasonNum") {
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 6.dp),
                                        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column {
                                                Text(
                                                    text = if (seasonNum > 0) "Sezon $seasonNum" else "Bölümler",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 16.sp,
                                                    color = TextPrimary
                                                )
                                                Text(
                                                    text = "${seasonEpisodes.size} Bölüm",
                                                    fontSize = 12.sp,
                                                    color = TextSecondary
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        seasonToDownload = seasonNum to seasonEpisodes
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                                                    shape = RoundedCornerShape(8.dp),
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                                ) {
                                                    Icon(Icons.Default.Download, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Sezonu İndir", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                }
                                                IconButton(
                                                    onClick = {
                                                        seasonToDownload = seasonNum to seasonEpisodes
                                                    },
                                                    modifier = Modifier.size(34.dp)
                                                ) {
                                                    Icon(Icons.Default.Send, contentDescription = "WP Gönder", tint = StatusSuccess, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                }

                                items(seasonEpisodes) { source ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 3.dp)
                                            .clickable {
                                                onVideoClick(source.url, "${videoInfo.title} - ${source.name}")
                                            },
                                        colors = CardDefaults.cardColors(containerColor = Neutral900),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.PlayCircle, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
                                                Spacer(modifier = Modifier.width(10.dp))
                                                Text(
                                                    text = source.name,
                                                    color = TextPrimary,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 14.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                IconButton(
                                                    onClick = {
                                                        val epTitle = "${videoInfo.title} - ${source.name}"
                                                        singleDownloadToConfirm = source to epTitle
                                                    },
                                                    modifier = Modifier.size(34.dp)
                                                ) {
                                                    Icon(Icons.Default.Download, contentDescription = "İndir", tint = TextPrimary, modifier = Modifier.size(18.dp))
                                                }
                                                IconButton(
                                                    onClick = {
                                                        com.myanim.kondi.util.NetworkUtils.sendHdwpDownload(context, source.url) { success: Boolean, message: String ->
                                                            (context as? android.app.Activity)?.runOnUiThread {
                                                                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                                            }
                                                        }
                                                    },
                                                    modifier = Modifier.size(34.dp)
                                                ) {
                                                    Icon(Icons.Default.Send, contentDescription = "WP Gönder", tint = StatusSuccess, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (playableSources.isNotEmpty()) {
                            item {
                                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text(
                                        text = if (playableSources.size > 1) "Oynatma Kaynakları (${playableSources.size})" else "Oynatma Kaynağı",
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary
                                    )
                                }
                            }

                            items(playableSources) { source ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp)
                                        .clickable {
                                            onVideoClick(source.url, "${videoInfo.title} - ${source.name}")
                                        },
                                    colors = CardDefaults.cardColors(containerColor = Neutral900),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.PlayCircle, contentDescription = null, tint = accentColor, modifier = Modifier.size(22.dp))
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column {
                                                Text(
                                                    text = source.name,
                                                    color = TextPrimary,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 14.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (!source.quality.isNullOrBlank()) {
                                                    val q = source.quality!!
                                                    val badgeColor = when {
                                                        q.contains("dublaj", ignoreCase = true) -> StatusSuccess
                                                        q.contains("altyaz", ignoreCase = true) -> Color(0xFFCE93D8)
                                                        q.contains("dual", ignoreCase = true) -> AccentBlue
                                                        else -> TextSecondary
                                                    }
                                                    Text(
                                                        text = q,
                                                        color = badgeColor,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            IconButton(
                                                onClick = {
                                                    executeWithNetworkCheck { wifiOnly ->
                                                        scope.launch {
                                                            val epTitle = "${videoInfo.title} - ${source.name}"
                                                            val fileName = com.myanim.kondi.data.download.DownloadUtils.sanitizeFileName("$epTitle.mp4")
                                                            val mainUrl = viewModel.config.mainUrl
                                                            val downloadUrl = if (!source.url.contains(".m3u8") && !source.url.contains(".mp4")) {
                                                                "film://resolve?url=${java.net.URLEncoder.encode(source.url, "UTF-8")}&referer=${java.net.URLEncoder.encode(mainUrl, "UTF-8")}"
                                                            } else {
                                                                source.url
                                                            }
                                                            downloadManager.startDownload(
                                                                title = fileName,
                                                                url = downloadUrl,
                                                                wifiOnly = wifiOnly,
                                                                source = viewModel.providerId.uppercase(),
                                                                headers = mapOf("Referer" to "$mainUrl/"),
                                                                forceDisplayName = true
                                                            )
                                                            val msg = if (wifiOnly) "$fileName için Wi-Fi bekleniyor" else "$fileName indirmesi başlatıldı"
                                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(Icons.Default.Download, contentDescription = "İndir", tint = TextPrimary, modifier = Modifier.size(18.dp))
                                            }
                                            IconButton(
                                                onClick = {
                                                    com.myanim.kondi.util.NetworkUtils.sendHdwpDownload(context, source.url) { success: Boolean, message: String ->
                                                        (context as? android.app.Activity)?.runOnUiThread {
                                                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(Icons.Default.Send, contentDescription = "WP Gönder", tint = StatusSuccess, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showSourceDialog) {
                        ModalBottomSheet(onDismissRequest = { showSourceDialog = false }, containerColor = SurfaceCard) {
                            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                                Text(videoInfo.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(modifier = Modifier.height(16.dp))
                                if (videoInfo.sources.isEmpty()) {
                                    Box(modifier = Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                                        Text("Hiçbir video kaynağı bulunamadı.", color = Color.LightGray)
                                    }
                                } else {
                                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                                        items(videoInfo.sources) { source ->
                                            Card(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        onVideoClick(source.url, videoInfo.title)
                                                        showSourceDialog = false
                                                    },
                                                colors = CardDefaults.cardColors(containerColor = Neutral900)
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(16.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(source.name, color = TextPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                                    IconButton(
                                                        onClick = {
                                                            com.myanim.kondi.util.NetworkUtils.sendHdwpDownload(context, source.url) { success: Boolean, message: String ->
                                                                (context as? android.app.Activity)?.runOnUiThread {
                                                                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                                                }
                                                            }
                                                        }
                                                    ) {
                                                        Icon(Icons.Default.Send, contentDescription = "WP Gönder", tint = StatusSuccess)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Season Download Dialog
    seasonToDownload?.let { pair ->
        val (seasonNum, seasonEpisodes) = pair
        ProviderSeasonDownloadDialog(
            seasonNumber = seasonNum,
            episodes = seasonEpisodes,
            title = detail?.title ?: "Dizi",
            initialAudio = preferredAudio,
            onDismiss = { seasonToDownload = null },
            onDownloadKondi = { selectedAudio ->
                executeWithNetworkCheck { wifiOnly ->
                    val currentDownloads = downloadManager.downloadsFlow.value
                    val currentMaxOrder = currentDownloads.maxOfOrNull { it.queueOrder } ?: 0
                    val startOrder = if (currentMaxOrder > 0) currentMaxOrder + 1 else ((System.currentTimeMillis() / 1000) % Int.MAX_VALUE).toInt()
                    var addedCount = 0

                    val langTag = when (selectedAudio) {
                        "dublaj" -> " [Dublaj]"
                        "altyazi" -> " [Altyazılı]"
                        else -> ""
                    }

                    seasonEpisodes.forEachIndexed { index, epSource ->
                        val (sNum, epNum) = extractSeasonAndEpisode(epSource)
                        val epSuffix = if (epNum > 0) "S${sNum.toString().padStart(2, '0')}E${epNum.toString().padStart(2, '0')}" else epSource.name
                        val fileName = com.myanim.kondi.data.download.DownloadUtils.sanitizeFileName("${detail?.title ?: "Dizi"} - $epSuffix$langTag.mp4")
                        val alreadyDownloaded = currentDownloads.any { it.title == fileName && it.status == DownloadStatus.COMPLETED.name }

                        if (!alreadyDownloaded) {
                            val mainUrl = viewModel.config.mainUrl
                            val downloadUrl = if (!epSource.url.contains(".m3u8") && !epSource.url.contains(".mp4")) {
                                "film://resolve?url=${java.net.URLEncoder.encode(epSource.url, "UTF-8")}&referer=${java.net.URLEncoder.encode(mainUrl, "UTF-8")}&lang=$selectedAudio"
                            } else {
                                epSource.url
                            }
                            downloadManager.startDownload(
                                title = fileName,
                                url = downloadUrl,
                                wifiOnly = wifiOnly,
                                source = viewModel.providerId.uppercase(),
                                headers = mapOf("Referer" to "$mainUrl/"),
                                forceDisplayName = true,
                                queueOrder = startOrder + index
                            )
                            addedCount++
                        }
                    }
                    val suffix = if (wifiOnly) " (Wi-Fi bekleniyor)" else ""
                    val msg = if (addedCount > 0) {
                        val skipped = seasonEpisodes.size - addedCount
                        if (skipped > 0) "$addedCount bölüm kuyruğa eklendi$suffix ($skipped zaten indirilmiş)" else "$addedCount bölüm kuyruğa eklendi$suffix"
                    } else {
                        "Sezonun tüm bölümleri zaten indirilmiş!"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
                seasonToDownload = null
            },
            onDownloadHdwp = { selectedAudio ->
                scope.launch {
                    val mainUrl = viewModel.config.mainUrl
                    seasonEpisodes.forEach { epSource ->
                        val target = if (!epSource.url.contains(".m3u8") && !epSource.url.contains(".mp4")) {
                            "film://resolve?url=${java.net.URLEncoder.encode(epSource.url, "UTF-8")}&referer=${java.net.URLEncoder.encode(mainUrl, "UTF-8")}&lang=$selectedAudio"
                        } else {
                            epSource.url
                        }
                        com.myanim.kondi.util.NetworkUtils.sendHdwpDownload(context, target) { _, _ -> }
                    }
                    Toast.makeText(context, "${seasonEpisodes.size} bölüm WhatsApp botuna iletildi.", Toast.LENGTH_SHORT).show()
                    seasonToDownload = null
                }
            }
        )
    }

    // Single Episode Download Dialog
    singleDownloadToConfirm?.let { (source, itemTitle) ->
        SingleEpisodeDownloadDialog(
            title = itemTitle,
            initialAudio = preferredAudio,
            onDismiss = { singleDownloadToConfirm = null },
            onConfirm = { selectedAudio ->
                prefs.preferredFilmAudio = selectedAudio
                preferredAudio = selectedAudio
                executeWithNetworkCheck { wifiOnly ->
                    scope.launch {
                        val langTag = when (selectedAudio) {
                            "dublaj" -> " [Dublaj]"
                            "altyazi" -> " [Altyazılı]"
                            else -> ""
                        }
                        val fileName = com.myanim.kondi.data.download.DownloadUtils.sanitizeFileName("$itemTitle$langTag.mp4")
                        val existingDownload = downloadManager.downloadsFlow.value.find { it.title == fileName }
                        if (existingDownload != null && existingDownload.status == DownloadStatus.COMPLETED.name) {
                            Toast.makeText(context, "Bu video zaten indirilmiş!", Toast.LENGTH_LONG).show()
                            singleDownloadToConfirm = null
                            return@launch
                        }
                        val mainUrl = viewModel.config.mainUrl
                        val downloadUrl = if (!source.url.contains(".m3u8") && !source.url.contains(".mp4")) {
                            "film://resolve?url=${java.net.URLEncoder.encode(source.url, "UTF-8")}&referer=${java.net.URLEncoder.encode(mainUrl, "UTF-8")}&lang=$selectedAudio"
                        } else {
                            source.url
                        }
                        downloadManager.startDownload(
                            title = fileName,
                            url = downloadUrl,
                            wifiOnly = wifiOnly,
                            source = viewModel.providerId.uppercase(),
                            headers = mapOf("Referer" to "$mainUrl/", "X-Audio-Preference" to selectedAudio),
                            forceDisplayName = true
                        )
                        val msg = if (wifiOnly) "Wi-Fi bekleniyor: $fileName" else "İndirme başlatıldı: $fileName"
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        singleDownloadToConfirm = null
                    }
                }
            }
        )
    }

    if (showMobileDataDialog) {
        MobileDataWarningDialog(
            onDismiss = {
                showMobileDataDialog = false
                pendingDownloadAction = null
            },
            onDownloadWifiOnly = { rememberChoice ->
                if (rememberChoice) {
                    prefs.askBeforeMobileDownload = false
                    prefs.downloadOverMobileAllowed = false
                }
                showMobileDataDialog = false
                pendingDownloadAction?.invoke(true)
                pendingDownloadAction = null
            },
            onDownloadNow = { rememberChoice ->
                if (rememberChoice) {
                    prefs.askBeforeMobileDownload = false
                    prefs.downloadOverMobileAllowed = true
                }
                showMobileDataDialog = false
                pendingDownloadAction?.invoke(false)
                pendingDownloadAction = null
            }
        )
    }
}


