package com.myanim.kondi.ui.hentaizm

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.myanim.kondi.data.download.DownloadUtils
import com.myanim.kondi.data.download.VideoDownloadManager
import com.myanim.kondi.data.local.KondiDatabase
import com.myanim.kondi.data.prefs.UserPreferencesManager
import com.myanim.kondi.ui.common.MobileDataWarningDialog
import com.myanim.kondi.ui.kit.MediaPosterCard
import com.myanim.kondi.ui.kit.RoundIconButton
import com.myanim.kondi.ui.kit.SimpleEpisodeRow
import com.myanim.kondi.ui.kit.SourceChip
import com.myanim.kondi.ui.theme.*
import java.net.URLEncoder

@Composable
fun HentaizmBrowseScreen(
    viewModel: HentaizmViewModel = viewModel(),
    onAnimeClick: (String) -> Unit,
    onBackClick: () -> Unit
) {
    val latest by viewModel.latestEpisodes.collectAsStateWithLifecycle()
    val categoryItems by viewModel.categoryItems.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isLoadingMore by viewModel.isLoadingMore.collectAsStateWithLifecycle()
    val isSearchLoading by viewModel.isSearchLoading.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val prefManager = remember { com.myanim.kondi.data.prefs.UserPreferencesManager.getInstance(context) }
    var showSearchBox by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val isSearching = searchQuery.isNotBlank()
    var showCookieDialog by remember { mutableStateOf(false) }
    var cookieInputValue by remember { mutableStateOf("") }

    val activeList = when {
        isSearching -> searchResults
        selectedCategory != null && selectedCategory?.second != "all" -> categoryItems
        else -> latest
    }

    val gridState = rememberLazyGridState()

    // Sonsuz kaydırma algılama
    val shouldLoadMore by remember {
        derivedStateOf {
            val totalItemCount = gridState.layoutInfo.totalItemsCount
            val lastVisibleItemIndex = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItemCount > 0 && lastVisibleItemIndex >= totalItemCount - 4
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore && !isLoading && !isLoadingMore && !isSearchLoading) {
            when {
                isSearching -> viewModel.loadMoreSearch()
                selectedCategory != null && selectedCategory?.second != "all" -> viewModel.loadMoreCategory()
                else -> viewModel.loadMoreLatest()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceBackground)
            .statusBarsPadding()
    ) {
        // Üst Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            RoundIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Geri",
                onClick = onBackClick
            )
            Spacer(modifier = Modifier.width(12.dp))

            if (showSearchBox) {
                TextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        if (it.length >= 2) viewModel.search(it)
                        else if (it.isEmpty()) viewModel.clearSearch()
                    },
                    placeholder = { Text("Hentaizm'de ara...", color = TextSecondary, fontSize = 14.sp) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = SurfaceElevated,
                        unfocusedContainerColor = SurfaceElevated,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    trailingIcon = {
                        IconButton(onClick = {
                            showSearchBox = false
                            searchQuery = ""
                            viewModel.clearSearch()
                        }) {
                            Icon(Icons.Default.Close, "Kapat", tint = TextSecondary)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, OutlineVariant, RoundedCornerShape(10.dp))
                )
            } else {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Hentaizm Lounge",
                        color = TextPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    )
                    Text(
                        text = if (isSearching) "Arama sonuçları" else (selectedCategory?.first ?: "Son Eklenen Bölümler"),
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }

                RoundIconButton(
                    icon = Icons.Default.Search,
                    contentDescription = "Ara",
                    onClick = { showSearchBox = true }
                )
                Spacer(modifier = Modifier.width(6.dp))
                RoundIconButton(
                    icon = Icons.Default.Tune,
                    contentDescription = "Oturum Çerezi",
                    onClick = {
                        cookieInputValue = prefManager.hentaizmSessionId
                        showCookieDialog = true
                    }
                )
            }
        }

        // Kategori Çipleri
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 10.dp)
        ) {
            items(viewModel.categories) { cat ->
                val isCatSelected = (selectedCategory?.second == cat.second) || (selectedCategory == null && cat.second == "all")
                SourceChip(
                    label = cat.first,
                    selected = isCatSelected && !isSearching,
                    onClick = {
                        if (isSearching) {
                            viewModel.clearSearch()
                            searchQuery = ""
                            showSearchBox = false
                        }
                        viewModel.selectCategory(cat)
                    }
                )
            }
        }

        // Hata Bannerı
        errorMessage?.let { error ->
            Surface(
                color = ErrorContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = error, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { viewModel.retryLatestEpisodes() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Refresh, "Tekrar Dene", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // Ana İçerik Izgarası
        if ((isLoading || isSearchLoading) && activeList.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Primary, modifier = Modifier.size(36.dp))
            }
        } else if (activeList.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (isSearching) "Aramanıza uygun sonuç bulunamadı" else "İçerik bulunamadı",
                        color = TextSecondary,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { viewModel.retryLatestEpisodes() },
                        colors = ButtonDefaults.buttonColors(containerColor = Primary),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Yenile", fontSize = 12.sp)
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = gridState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(activeList) { item ->
                    MediaPosterCard(
                        title = item.title,
                        posterUrl = item.posterUrl,
                        badge = "HD",
                        aspectRatio = 0.72f,
                        onClick = { onAnimeClick(item.url) }
                    )
                }

                if (isLoadingMore) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = Primary, modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        }

        if (showCookieDialog) {
            AlertDialog(
                onDismissRequest = { showCookieDialog = false },
                title = {
                    Text("Hentaizm Oturum Çerezi", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                },
                text = {
                    Column {
                        Text(
                            "Hentaizm videolarının kilitlenmemesi için tarayıcınızdaki PHPSESSID çerez değerini buraya girebilirsiniz:",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = cookieInputValue,
                            onValueChange = { cookieInputValue = it },
                            label = { Text("PHPSESSID") },
                            placeholder = { Text("f0a706fc6c73382025d5b67f24fbcaa6") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val cleaned = cookieInputValue.trim()
                            if (cleaned.isNotBlank()) {
                                prefManager.hentaizmSessionId = cleaned
                                Toast.makeText(context, "Hentaizm çerezi kaydedildi!", Toast.LENGTH_SHORT).show()
                            }
                            showCookieDialog = false
                        }
                    ) {
                        Text("Kaydet", color = Primary, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showCookieDialog = false }) {
                        Text("İptal", color = TextSecondary)
                    }
                },
                containerColor = SurfaceElevated
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HentaizmDetailScreen(
    url: String,
    viewModel: HentaizmDetailViewModel = viewModel(),
    onBackClick: () -> Unit,
    onVideoClick: (String, String) -> Unit
) {
    val context = LocalContext.current
    val anime by viewModel.anime.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isFavorite by viewModel.isFavorite.collectAsStateWithLifecycle()
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val downloadManager = remember { VideoDownloadManager.getInstance(context) }
    val downloads by downloadManager.downloadsFlow.collectAsStateWithLifecycle(emptyList())
    val userPrefs = remember { UserPreferencesManager.getInstance(context) }
    val db = remember { KondiDatabase.getDatabase(context) }
    val watchHistoryList by db.watchHistoryDao().getAllHistory().collectAsStateWithLifecycle(emptyList())

    var showMobileDataDialog by remember { mutableStateOf(false) }
    var pendingDownloadAction by remember { mutableStateOf<((wifiOnly: Boolean) -> Unit)?>(null) }

    fun checkAndStartDownload(action: (wifiOnly: Boolean) -> Unit) {
        if (downloadManager.isWifiConnected()) {
            action(false)
        } else {
            if (userPrefs.askBeforeMobileDownload) {
                pendingDownloadAction = action
                showMobileDataDialog = true
            } else {
                action(!userPrefs.downloadOverMobileAllowed)
            }
        }
    }

    var isDescriptionExpanded by remember { mutableStateOf(false) }
    var episodeFilterText by remember { mutableStateOf("") }
    var selectedEpisodeForSources by remember { mutableStateOf<com.myanim.kondi.data.hentaizm.HentaizmEpisode?>(null) }

    LaunchedEffect(url) {
        viewModel.loadAnimeDetails(url)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceBackground)
            .statusBarsPadding()
    ) {
        // Üst Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            RoundIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Geri",
                onClick = onBackClick
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = anime?.title ?: "Hentai Detay",
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            anime?.let { a ->
                IconButton(onClick = { viewModel.toggleFavorite(a) }) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favori",
                        tint = if (isFavorite) Error else TextSecondary
                    )
                }
            }
        }

        if (isLoading && anime == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Primary, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(14.dp))
                    Text("Hentai detayları yükleniyor...", color = TextSecondary, fontSize = 13.sp)
                }
            }
        } else if (anime == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        tint = Error,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = errorMessage ?: "Detaylar yüklenemedi",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Sunucu bağlantısı sağlanamadı veya içerik bulunamadı.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel.loadAnimeDetails(url) },
                        colors = ButtonDefaults.buttonColors(containerColor = Primary)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tekrar Dene")
                    }
                }
            }
        } else {
            anime?.let { a ->
                val filteredEpisodes = remember(a.episodes, episodeFilterText) {
                    if (episodeFilterText.isBlank()) a.episodes
                    else a.episodes.filter {
                        it.name.contains(episodeFilterText, ignoreCase = true) ||
                        it.episodeNumber.toString() == episodeFilterText.trim()
                    }
                }

                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // Üst Banner Kartı (Glassmorphic Dark)
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SurfaceCard,
                            border = androidx.compose.foundation.BorderStroke(1.dp, OutlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(14.dp)) {
                                Box(
                                    modifier = Modifier
                                        .width(96.dp)
                                        .height(140.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(SurfaceElevated)
                                        .border(1.dp, OutlineVariant, RoundedCornerShape(10.dp))
                                ) {
                                    AsyncImage(
                                        model = a.poster,
                                        contentDescription = a.title,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = a.title,
                                        color = TextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "${a.episodes.size} Bölüm" + (a.year?.let { " • $it" } ?: "") + " • Sansürsüz",
                                        color = TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Spacer(modifier = Modifier.height(14.dp))
                                    Button(
                                        onClick = {
                                            checkAndStartDownload { wifiOnly ->
                                                viewModel.downloadAll(a.episodes, a.title, context, wifiOnly = wifiOnly)
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Primary),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        modifier = Modifier.height(36.dp)
                                    ) {
                                        Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Tümünü İndir", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    // Açıklama Kutusu
                    if (!a.description.isNullOrBlank()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = SurfaceCard,
                                border = androidx.compose.foundation.BorderStroke(1.dp, OutlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { isDescriptionExpanded = !isDescriptionExpanded }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = a.description,
                                        color = TextSecondary,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        maxLines = if (isDescriptionExpanded) Int.MAX_VALUE else 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (a.description.length > 120) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = if (isDescriptionExpanded) "Daha Az Göster" else "Devamını Oku...",
                                            color = PrimaryLight,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Etiketler
                    if (!a.tags.isNullOrEmpty()) {
                        item {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(a.tags) { tag ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = SurfaceElevated,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineVariant)
                                    ) {
                                        Text(
                                            text = tag,
                                            color = TextSecondary,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bölüm Listesi Başlığı & Arama
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                        ) {
                            Text(
                                text = "Bölümler (${a.episodes.size})",
                                color = TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            if (a.episodes.size > 4) {
                                TextField(
                                    value = episodeFilterText,
                                    onValueChange = { episodeFilterText = it },
                                    placeholder = { Text("Bölüm No...", color = TextDisabled, fontSize = 11.sp) },
                                    singleLine = true,
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = SurfaceElevated,
                                        unfocusedContainerColor = SurfaceElevated,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent
                                    ),
                                    modifier = Modifier
                                        .width(115.dp)
                                        .height(36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.dp, OutlineVariant, RoundedCornerShape(8.dp))
                                )
                            }
                        }
                    }

                    // Bölümler
                    items(filteredEpisodes) { ep ->
                        val s = "01"
                        val e = ep.episodeNumber.toString().padStart(2, '0')
                        val fileName = DownloadUtils.sanitizeFileName("${a.title}_s${s}_e${e}.mp4")
                        val isDownloaded = downloads.any { it.title == fileName && it.status == "COMPLETED" }

                        val matchedHistory = remember(watchHistoryList, ep) {
                            watchHistoryList.find { h ->
                                h.videoUrl == ep.url || 
                                (h.title.contains(a.title, ignoreCase = true) && 
                                 (h.title.contains(ep.name, ignoreCase = true) || h.title.contains("${ep.episodeNumber}")))
                            }
                        }
                        val epProgress = if (matchedHistory != null && matchedHistory.durationMs > 0) {
                            (matchedHistory.positionMs.toFloat() / matchedHistory.durationMs.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        val epWatched = epProgress >= 0.90f || (matchedHistory != null && matchedHistory.durationMs > 0 && matchedHistory.positionMs >= matchedHistory.durationMs - 25_000L)

                        SimpleEpisodeRow(
                            title = ep.name.ifBlank { "Bölüm ${ep.episodeNumber}" },
                            episodeNumber = ep.episodeNumber,
                            isDownloaded = isDownloaded,
                            isWatched = epWatched,
                            watchProgress = epProgress,
                            onPlay = {
                                onVideoClick(ep.url, "${a.title} - ${ep.name}")
                            },
                            onDownload = {
                                checkAndStartDownload { wifiOnly ->
                                    val lazyUrl = "hentaizm://resolve?url=${URLEncoder.encode(ep.url, "UTF-8")}"
                                    downloadManager.startDownload(
                                        title = fileName,
                                        url = lazyUrl,
                                        wifiOnly = wifiOnly,
                                        source = "HENTAIZM",
                                        headers = emptyMap(),
                                        forceDisplayName = true
                                    )
                                    val msg = if (wifiOnly) "${ep.name} Wi-Fi bekleniyor olarak sıraya alındı" else "${ep.name} indirme kuyruğuna alındı"
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
            }
        }

        if (showMobileDataDialog) {
            MobileDataWarningDialog(
                onDismiss = {
                    showMobileDataDialog = false
                    pendingDownloadAction = null
                },
                onDownloadWifiOnly = { rememberChoice ->
                    if (rememberChoice) {
                        userPrefs.askBeforeMobileDownload = false
                        userPrefs.downloadOverMobileAllowed = false
                    }
                    showMobileDataDialog = false
                    pendingDownloadAction?.invoke(true)
                    pendingDownloadAction = null
                },
                onDownloadNow = { rememberChoice ->
                    if (rememberChoice) {
                        userPrefs.askBeforeMobileDownload = false
                        userPrefs.downloadOverMobileAllowed = true
                    }
                    showMobileDataDialog = false
                    pendingDownloadAction?.invoke(false)
                    pendingDownloadAction = null
                }
            )
        }
    }
}
