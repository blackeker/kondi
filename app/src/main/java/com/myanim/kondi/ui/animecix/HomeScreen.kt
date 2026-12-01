package com.myanim.kondi.ui.animecix

import com.myanim.kondi.ui.common.ShimmerBox

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.myanim.kondi.data.animecix.AnimecixTitle
import com.myanim.kondi.data.animecix.AnimecixVideo
import com.myanim.kondi.ui.theme.*

private val AnimePurple = Color(0xFF8B5CF6)
private val DarkCardBg = Color(0xFF13141F)
private val DarkSurfaceAlt = Color(0xFF181926)
private val DarkCardBorder = Color(0xFF26283D)

/**
 * Sıfırdan tasarlanmış sade, hızlı ve modern AnimeciX Ekranı
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: AnimecixViewModel,
    onAnimeClick: (Int) -> Unit,
    onVideoClick: (String, String) -> Unit,
    onStorageClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onHentaizmClick: () -> Unit = {},
    onHubClick: () -> Unit = {},
    onBackClick: (() -> Unit)? = null,
    onPlayDownload: (path: String, title: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val episodes by viewModel.latestEpisodes.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isSearchLoading by viewModel.isSearchLoading.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Son Bölümler, 1: Keşfet/Arama, 2: Favoriler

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
                onBackClick?.invoke()
            }
        }
    }

    // Debounced Search
    LaunchedEffect(searchQuery) {
        val trimmed = searchQuery.trim()
        if (trimmed.length >= 2) {
            kotlinx.coroutines.delay(350L)
            viewModel.search(trimmed)
            selectedTab = 1
        } else if (trimmed.isEmpty()) {
            viewModel.clearSearch()
        }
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
                        if (onBackClick != null) {
                            IconButton(onClick = onBackClick) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Geri",
                                    tint = TextPrimary
                                )
                            }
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
                                    .background(AnimePurple),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = "AnimeciX",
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
                                contentDescription = "Arama",
                                tint = if (isSearchActive) AnimePurple else TextPrimary
                            )
                        }
                        IconButton(onClick = { viewModel.retryLatestEpisodes() }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Yenile",
                                tint = TextPrimary
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceBackground)
                )

                // Açılır Arama Kutusu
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
                                text = "Anime veya bölüm ara...",
                                color = TextSecondary.copy(alpha = 0.6f),
                                fontSize = 13.sp
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null, tint = AnimePurple, modifier = Modifier.size(18.dp))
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
                            focusedBorderColor = AnimePurple,
                            unfocusedBorderColor = DarkCardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }

                // Sade Sekme Hapları (Tab Pills)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimeTabPill(
                        label = "Son Bölümler",
                        count = episodes.size,
                        isSelected = selectedTab == 0,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedTab = 0 }
                    )

                    AnimeTabPill(
                        label = if (searchQuery.isNotBlank()) "Arama (${searchResults.size})" else "Keşfet",
                        count = if (searchQuery.isNotBlank()) searchResults.size else 0,
                        isSelected = selectedTab == 1,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedTab = 1 }
                    )

                    AnimeTabPill(
                        label = "Favoriler",
                        count = favorites.size,
                        isSelected = selectedTab == 2,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedTab = 2 }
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
            when (selectedTab) {
                0 -> {
                    // --- SON EKLENEN BÖLÜMLER (2 SÜTUNLU AFİŞ IZGARASI) ---
                    if (isLoading && episodes.isEmpty()) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(6) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ShimmerBox(modifier = Modifier.fillMaxWidth().aspectRatio(0.7f), shape = RoundedCornerShape(12.dp))
                                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.85f).height(14.dp), shape = RoundedCornerShape(4.dp))
                                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.5f).height(12.dp), shape = RoundedCornerShape(4.dp))
                                }
                            }
                        }
                    } else if (episodes.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Bölüm bulunamadı", color = TextSecondary, fontSize = 13.sp)
                        }
                    } else {
                        val gridState = rememberLazyGridState()
                        val lastVisibleItemIndex by remember {
                            derivedStateOf {
                                gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                            }
                        }

                        LaunchedEffect(lastVisibleItemIndex, episodes.size) {
                            val total = episodes.size
                            if (total > 0 && lastVisibleItemIndex >= total - 4 && !isLoading) {
                                viewModel.loadMoreLatest()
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
                            itemsIndexed(
                                episodes,
                                key = { index, it -> "${it.url ?: it.animeId ?: 0}_${it.seasonNumber ?: 1}_${it.episodeNumber ?: 0}_$index" }
                            ) { _, video ->
                                AnimeEpisodeGridCard(
                                    video = video,
                                    onClick = {
                                        val id = video.animeId
                                        if (id != null && id > 0) {
                                            onAnimeClick(id)
                                        } else if (!video.url.isNullOrBlank()) {
                                            onVideoClick(video.url ?: "", video.name ?: "Anime")
                                        }
                                    },
                                    onPlayClick = {
                                        if (!video.url.isNullOrBlank()) {
                                            onVideoClick(video.url ?: "", video.name ?: "Anime")
                                        } else {
                                            val id = video.animeId
                                            if (id != null && id > 0) {
                                                onAnimeClick(id)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                1 -> {
                    // --- ARAMA / KEŞFET SONUÇLARI ---
                    if (isSearchLoading) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(6) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ShimmerBox(modifier = Modifier.fillMaxWidth().aspectRatio(0.7f), shape = RoundedCornerShape(12.dp))
                                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.85f).height(14.dp), shape = RoundedCornerShape(4.dp))
                                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.5f).height(12.dp), shape = RoundedCornerShape(4.dp))
                                }
                            }
                        }
                    } else if (searchResults.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(36.dp))
                                Text(
                                    text = if (searchQuery.isNotBlank()) "Aradığınız anime bulunamadı" else "Anime aramak için yukarıdaki kutuyu kullanın",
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
                            itemsIndexed(searchResults, key = { index, it -> "${it.id ?: it.name.hashCode()}_$index" }) { _, title ->
                                AnimeTitleCard(
                                    title = title,
                                    onClick = {
                                        val id = title.id
                                        if (id != null && id > 0) {
                                            onAnimeClick(id)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                2 -> {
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
                                    text = "Henüz favorilere eklenmiş anime yok",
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
                            itemsIndexed(favorites, key = { index, fav -> "${fav.url}_$index" }) { _, fav ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            val id = fav.animeId
                                            if (id != null && id > 0) {
                                                onAnimeClick(id)
                                            } else if (fav.url.isNotBlank()) {
                                                onVideoClick(fav.url, fav.title)
                                            }
                                        },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                                    border = BorderStroke(1.dp, DarkCardBorder)
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(0.7f)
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
}

@Composable
private fun AnimeTabPill(
    label: String,
    count: Int,
    isSelected: Boolean,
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
            if (isSelected) AnimePurple.copy(alpha = 0.7f) else DarkCardBorder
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
                        .background(AnimePurple)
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

/**
 * 2 sütunlu bölüm ızgara kartı
 */
@Composable
private fun AnimeEpisodeGridCard(
    video: AnimecixVideo,
    onClick: () -> Unit,
    onPlayClick: () -> Unit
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
                    .aspectRatio(16f / 10f)
                    .background(Color.Black)
            ) {
                AsyncImage(
                    model = video.poster,
                    contentDescription = video.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                // Bölüm Rozeti
                val epNum = video.episodeNumber ?: 0
                val seasonNum = video.seasonNumber ?: 1
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.8f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (seasonNum > 1) "S$seasonNum • Bölüm $epNum" else "Bölüm $epNum",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Hızlı Oynat Butonu
                IconButton(
                    onClick = onPlayClick,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(AnimePurple.copy(alpha = 0.9f))
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "İzle",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Anime Başlığı
            Text(
                text = video.name ?: "Anime",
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

/**
 * Arama / Keşfet ızgara kartı
 */
@Composable
private fun AnimeTitleCard(
    title: AnimecixTitle,
    onClick: () -> Unit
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
                    .aspectRatio(0.7f)
                    .background(Color.Black)
            ) {
                AsyncImage(
                    model = title.poster,
                    contentDescription = title.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            Text(
                text = title.name ?: "Anime",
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
