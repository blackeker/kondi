package com.myanim.kondi.ui.anizium

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.myanim.kondi.data.anizium.AniziumAnime
import com.myanim.kondi.data.anizium.AniziumEpisode
import com.myanim.kondi.data.anizium.AniziumLatestEpisode
import com.myanim.kondi.data.anizium.AniziumSource
import com.myanim.kondi.data.download.VideoDownloadManager
import com.myanim.kondi.data.local.KondiDatabase
import com.myanim.kondi.data.prefs.UserPreferencesManager
import com.myanim.kondi.ui.common.MobileDataWarningDialog
import com.myanim.kondi.ui.theme.AccentBlue
import com.myanim.kondi.ui.theme.SurfaceDark
import com.myanim.kondi.ui.theme.TextPrimary
import com.myanim.kondi.ui.theme.TextSecondary

private val AccentRed = Color(0xFFFF1A1A)
private val BackgroundColor = Color(0xFF0A0A0E)
private val CardBackgroundColor = Color(0xFF13131C)
private val CardBorderColor = Color(0xFF222232)
private val BrandBlue = Color(0xFF3B82F6)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AniziumBrowseScreen(
    viewModel: AniziumViewModel = viewModel(),
    onAnimeClick: (animeId: String) -> Unit,
    onBackClick: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val selectedTab by viewModel.selectedTab.collectAsState()

    val tabs = listOf(
        "latest" to "🔥 Yeni Bölümler",
        "series" to "🎬 Tüm Animeler",
        "movie" to "🍿 Filmler",
        "trdub" to "🎙️ Türkçe Dublaj"
    )

    Scaffold(
        modifier = Modifier.fillMaxSize().background(BackgroundColor),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Anizium",
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = BrandBlue.copy(alpha = 0.2f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, BrandBlue)
                            ) {
                                Text(
                                    text = "4K / MP4",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = BrandBlue,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = "Hızlı & Doğrudan Akış Arşivi",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Geri",
                            tint = TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BackgroundColor)
            )
        },
        containerColor = BackgroundColor
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Arama Kutusu
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { viewModel.onSearchQueryChanged(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Anizium'da anime veya film ara...", color = TextSecondary, fontSize = 14.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Ara", tint = TextSecondary) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Temizle", tint = TextSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BrandBlue,
                    unfocusedBorderColor = CardBorderColor,
                    focusedContainerColor = CardBackgroundColor,
                    unfocusedContainerColor = CardBackgroundColor,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                )
            )

            // Sekmeler
            if (searchQuery.isBlank()) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(tabs) { (key, label) ->
                        val isSelected = selectedTab == key
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (isSelected) BrandBlue else CardBackgroundColor,
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (isSelected) BrandBlue else CardBorderColor
                            ),
                            modifier = Modifier.clickable { viewModel.selectTab(key) }
                        ) {
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Color.White else TextSecondary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            // İçerik Alanı
            when (val state = uiState) {
                is AniziumUiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = BrandBlue)
                    }
                }
                is AniziumUiState.Error -> {
                    Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = state.message, color = AccentRed, fontSize = 14.sp)
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = { viewModel.selectTab(selectedTab) },
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                            ) {
                                Text("Tekrar Dene")
                            }
                        }
                    }
                }
                is AniziumUiState.Success -> {
                    if (state.category == "latest") {
                        // Yeni bölümler gridi
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(state.latestEpisodes) { ep ->
                                AniziumLatestEpisodeCard(ep = ep, onClick = { onAnimeClick(ep.id) })
                            }
                        }
                    } else {
                        // Anime / Film listesi
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(state.animeList) { anime ->
                                AniziumAnimeCard(anime = anime, onClick = { onAnimeClick(anime.id) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AniziumLatestEpisodeCard(
    ep: AniziumLatestEpisode,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = CardBackgroundColor),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, CardBorderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
            ) {
                AsyncImage(
                    model = ep.poster,
                    contentDescription = ep.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)),
                                startY = 80f
                            )
                        )
                )
                // Sezon / Bölüm Rozeti
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = BrandBlue.copy(alpha = 0.9f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "S${ep.season} • B${ep.episode}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                text = ep.name,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(10.dp)
            )
        }
    }
}

@Composable
private fun AniziumAnimeCard(
    anime: AniziumAnime,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = CardBackgroundColor),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, CardBorderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
            ) {
                AsyncImage(
                    model = anime.poster,
                    contentDescription = anime.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (anime.imdbPoint != null && anime.imdbPoint > 0.0) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color(0xFFF59E0B),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = String.format("%.1f", anime.imdbPoint),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.Black,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = anime.name,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(8.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AniziumDetailScreen(
    animeId: String,
    viewModel: AniziumDetailViewModel = viewModel(),
    onBackClick: () -> Unit,
    onPlayVideo: (url: String, title: String) -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val downloadManager = remember { VideoDownloadManager.getInstance(context) }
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

    LaunchedEffect(animeId) {
        viewModel.loadAnime(animeId)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().background(BackgroundColor),
        topBar = {
            TopAppBar(
                title = { Text("Anime Detayı", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BackgroundColor)
            )
        },
        containerColor = BackgroundColor
    ) { padding ->
        when (val state = uiState) {
            is AniziumDetailUiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = BrandBlue)
                }
            }
            is AniziumDetailUiState.Error -> {
                Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text = state.message, color = AccentRed)
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { viewModel.loadAnime(animeId) },
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                        ) {
                            Text("Tekrar Dene")
                        }
                    }
                }
            }
            is AniziumDetailUiState.Success -> {
                val detail = state.detail
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    // Banner & Poster Üst Kısım
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(230.dp)
                        ) {
                            // Ambient Glow Halo
                            AsyncImage(
                                model = detail.poster ?: detail.detailsBanner,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = 0.35f }
                                    .blur(36.dp)
                            )
                            AsyncImage(
                                model = detail.detailsBanner ?: detail.poster,
                                contentDescription = detail.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                BackgroundColor.copy(alpha = 0.6f),
                                                BackgroundColor
                                            ),
                                            startY = 80f
                                        )
                                    )
                            )
                        }
                    }

                    // Başlık, Yıl, Puan, Türler
                    item {
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                text = detail.name,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                detail.releaseYear?.let { year ->
                                    Text(text = "$year", fontSize = 12.sp, color = TextSecondary)
                                }
                                detail.imdbPoint?.let { pt ->
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = Color(0xFFF59E0B)
                                    ) {
                                        Text(
                                            text = "IMDB ${String.format("%.1f", pt)}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.Black,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = BrandBlue.copy(alpha = 0.2f),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, BrandBlue)
                                ) {
                                    Text(
                                        text = "ANIZIUM",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = BrandBlue,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            if (detail.genres.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(detail.genres) { g ->
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = CardBackgroundColor,
                                            border = androidx.compose.foundation.BorderStroke(1.dp, CardBorderColor)
                                        ) {
                                            Text(
                                                text = g,
                                                fontSize = 11.sp,
                                                color = TextSecondary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            detail.overview?.let { overview ->
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = overview,
                                    fontSize = 13.sp,
                                    color = TextSecondary,
                                    lineHeight = 18.sp
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    // Sezon Seçici (Birden fazla sezon varsa)
                    if (detail.seasons.size > 1) {
                        item {
                            LazyRow(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(detail.seasons.indices.toList()) { idx ->
                                    val season = detail.seasons[idx]
                                    val isSelected = state.selectedSeasonIndex == idx
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isSelected) BrandBlue else CardBackgroundColor,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, if (isSelected) BrandBlue else CardBorderColor),
                                        modifier = Modifier.clickable { viewModel.selectSeason(idx) }
                                    ) {
                                        Text(
                                            text = season.name,
                                            fontSize = 13.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) Color.White else TextSecondary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bölümler Başlığı & Yatay veya Dikey Bölüm Seçici
                    val currentSeason = detail.seasons.getOrNull(state.selectedSeasonIndex)
                    val episodes = currentSeason?.episodes ?: emptyList()

                    item {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(
                                text = "Bölümler (${episodes.size})",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }

                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(episodes) { ep ->
                                val isSelected = state.selectedEpisode?.id == ep.id
                                val matchedHistory = remember(watchHistoryList, ep) {
                                    watchHistoryList.find { h ->
                                        h.title.contains(detail.name, ignoreCase = true) &&
                                        (h.title.contains("${ep.number}. Bölüm") || h.title.contains("Bölüm ${ep.number}"))
                                    }
                                }
                                val epProgress = if (matchedHistory != null && matchedHistory.durationMs > 0) {
                                    (matchedHistory.positionMs.toFloat() / matchedHistory.durationMs.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                val isEpWatched = epProgress >= 0.90f || (matchedHistory != null && matchedHistory.durationMs > 0 && matchedHistory.positionMs >= matchedHistory.durationMs - 25_000L)

                                Card(
                                    shape = RoundedCornerShape(10.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isSelected) BrandBlue.copy(alpha = 0.25f) else CardBackgroundColor
                                    ),
                                    modifier = Modifier
                                        .width(130.dp)
                                        .border(
                                            1.dp,
                                            if (isSelected) BrandBlue else CardBorderColor,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable { viewModel.selectEpisode(ep) }
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(70.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color.Black)
                                        ) {
                                            AsyncImage(
                                                model = ep.bannerLink ?: detail.poster,
                                                contentDescription = ep.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = Color.Black.copy(alpha = 0.75f),
                                                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                                            ) {
                                                Text(
                                                    text = "${ep.number}. Bölüm",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                                )
                                            }

                                            if (isEpWatched) {
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = Color(0xFF10B981).copy(alpha = 0.9f),
                                                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                                                ) {
                                                    Text(
                                                        text = "İzlendi ✓",
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }

                                            if (epProgress > 0.03f && !isEpWatched) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.BottomCenter)
                                                        .fillMaxWidth()
                                                        .height(3.dp)
                                                        .background(Color.Black.copy(alpha = 0.5f))
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth(epProgress)
                                                            .fillMaxHeight()
                                                            .background(BrandBlue)
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = ep.name,
                                            fontSize = 11.sp,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Seçili Bölümün Video Kaynakları & Oynatma/İndirme Butonları
                    item {
                        Spacer(modifier = Modifier.height(20.dp))
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            val ep = state.selectedEpisode
                            Text(
                                text = "Kaynaklar (${ep?.name ?: "Bölüm"})",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(8.dp))

                            if (state.sourcesLoading) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 12.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = BrandBlue, strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text("Anizium kaynakları çözümleniyor (4K/1080p)...", color = TextSecondary, fontSize = 13.sp)
                                }
                            } else {
                                val sources = state.streamResult?.sources ?: emptyList()
                                if (sources.isEmpty()) {
                                    Text(
                                        text = "Bu bölüm için henüz doğrudan video kaynağı bulunamadı.",
                                        color = TextSecondary,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        sources.forEach { src ->
                                            AniziumSourceItemRow(
                                                source = src,
                                                episodeTitle = "${detail.name} - ${ep?.name ?: "Bölüm"}",
                                                onPlay = {
                                                    onPlayVideo(src.url, "${detail.name} - ${ep?.name ?: ""}")
                                                },
                                                onDownload = {
                                                    checkAndStartDownload { wifiOnly ->
                                                        downloadManager.startDownload(
                                                            url = src.url,
                                                            title = "${detail.name} - ${ep?.name ?: "Bölüm"} [${src.quality}]",
                                                            source = "ANIZIUM",
                                                            wifiOnly = wifiOnly
                                                        )
                                                        Toast.makeText(context, "İndirme sıraya eklendi: ${src.quality}", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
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

@Composable
private fun AniziumSourceItemRow(
    source: AniziumSource,
    episodeTitle: String,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = CardBackgroundColor),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, CardBorderColor, RoundedCornerShape(10.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val is4k = source.quality.contains("4K", ignoreCase = true) || source.quality.contains("2160", ignoreCase = true)
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (is4k) Color(0xFFF59E0B) else BrandBlue
                    ) {
                        Text(
                            text = source.quality,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (is4k) Color.Black else Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = source.label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Doğrudan MP4 / Hızlı Sunucu",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // İzle Butonu
                Button(
                    onClick = onPlay,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "İzle", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("İzle", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                // İndir Butonu
                OutlinedButton(
                    onClick = onDownload,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CardBorderColor),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Download, contentDescription = "İndir", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
