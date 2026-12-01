package com.myanim.kondi.ui.youtube

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.myanim.kondi.data.download.VideoDownloadManager
import com.myanim.kondi.data.prefs.UserPreferencesManager
import com.myanim.kondi.data.youtube.QualityType
import com.myanim.kondi.data.youtube.YouTubeDownloadOption
import com.myanim.kondi.data.youtube.YouTubeRepository
import com.myanim.kondi.data.youtube.YouTubeVideo
import com.myanim.kondi.ui.theme.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val KondiRed = Color(0xFFFF1A1A)
private val KondiAmber = Color(0xFFFFB800)
private val DarkCardBg = Color(0xFF13141F)
private val DarkSurfaceAlt = Color(0xFF181926)
private val DarkCardBorder = Color(0xFF26283D)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeScreen(
    initialUrl: String = "",
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onPlayVideo: (streamUrl: String, title: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val repository = remember { YouTubeRepository() }
    val downloadManager = remember { VideoDownloadManager.getInstance(context) }
    val prefs = remember { UserPreferencesManager.getInstance(context) }

    var query by remember { mutableStateOf(initialUrl) }
    var videos by remember { mutableStateOf<List<YouTubeVideo>>(emptyList()) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showSuggestions by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf("Tümü") }

    // Hesaba dair durumlar
    var isAccountLoggedIn by remember { mutableStateOf(prefs.isYouTubeLoggedIn) }
    var accountName by remember { mutableStateOf(prefs.youtubeAccountName) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var showLoginSheet by remember { mutableStateOf(false) }

    // Bottom Sheet state
    var selectedVideoForDownload by remember { mutableStateOf<YouTubeVideo?>(null) }
    var isResolvingStream by remember { mutableStateOf(false) }

    val categories = remember {
        listOf(
            "Tümü" to "Trend videolar Türkiye",
            "Müzik" to "Trend Türkçe müzik klipleri",
            "Oyun" to "Türkçe oyun trend",
            "Canlı" to "Canlı yayın",
            "Animasyon" to "Animasyon çizgi dizi",
            "Haberler" to "Gündem haberler",
            "Podcast'ler" to "Podcast Türkçe popüler",
            "Teknoloji" to "Teknoloji inceleme trend",
            "Yemek" to "Yemek tarifleri nefis",
            "Komedi" to "Komedi skeç eğlence",
            "Spor" to "Spor maç özetleri",
            "Yeni Öneriler" to "Popüler yeni videolar"
        )
    }

    fun executeSearch(searchQuery: String) {
        if (searchQuery.isBlank()) return
        focusManager.clearFocus()
        showSuggestions = false
        isLoading = true
        scope.launch {
            try {
                val directId = repository.extractVideoId(searchQuery)
                if (directId != null) {
                    val directResults = repository.searchVideos(directId)
                    if (directResults.isNotEmpty()) {
                        videos = directResults
                        selectedVideoForDownload = directResults.first()
                    } else {
                        val fallback = YouTubeVideo(
                            id = directId,
                            title = "YouTube Video ($directId)",
                            channelTitle = "YouTube"
                        )
                        videos = listOf(fallback)
                        selectedVideoForDownload = fallback
                    }
                } else {
                    videos = repository.searchVideos(searchQuery)
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Arama hatası: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isLoading = false
            }
        }
    }

    // Initial load: either with initialUrl or default Trending
    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotBlank()) {
            query = initialUrl
            executeSearch(initialUrl)
        } else {
            isLoading = true
            try {
                videos = repository.searchVideos("Trend videolar Türkiye")
            } catch (_: Exception) {}
            isLoading = false
        }
    }

    // Debounced search suggestions
    var suggestionJob by remember { mutableStateOf<Job?>(null) }
    var suppressSuggestions by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        if (suppressSuggestions) {
            suppressSuggestions = false
            return@LaunchedEffect
        }
        if (query.trim().length >= 2 && !repository.isYouTubeUrl(query)) {
            suggestionJob?.cancel()
            suggestionJob = scope.launch {
                delay(300)
                try {
                    suggestions = repository.getSuggestions(query)
                    showSuggestions = suggestions.isNotEmpty()
                } catch (_: Exception) {
                    suggestions = emptyList()
                    showSuggestions = false
                }
            }
        } else {
            suggestions = emptyList()
            showSuggestions = false
        }
    }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceBackground)
            ) {
                // Üst Bar: Geri, Arama Alanı, İndirilenler, Profil/Hesap
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Geri",
                            tint = TextPrimary
                        )
                    }

                    // Arama Girişi
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                text = "YouTube ara veya link yapıştır...",
                                fontSize = 13.sp,
                                color = TextSecondary.copy(alpha = 0.6f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(KondiRed.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SmartDisplay,
                                    contentDescription = null,
                                    tint = KondiRed,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (query.isNotBlank()) {
                                    IconButton(onClick = {
                                        query = ""
                                        showSuggestions = false
                                    }) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Temizle",
                                            tint = TextSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else {
                                    IconButton(onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        val clipText = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
                                        if (!clipText.isNullOrBlank()) {
                                            query = clipText
                                            executeSearch(clipText)
                                        } else {
                                            Toast.makeText(context, "Panoda link bulunamadı", Toast.LENGTH_SHORT).show()
                                        }
                                    }) {
                                        Icon(
                                            imageVector = Icons.Default.ContentPaste,
                                            contentDescription = "Yapıştır",
                                            tint = PrimaryLight,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = DarkSurfaceAlt,
                            unfocusedContainerColor = DarkSurfaceAlt,
                            focusedBorderColor = KondiRed,
                            unfocusedBorderColor = DarkCardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = KondiRed
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { executeSearch(query) })
                    )

                    // İndirilenler Butonu
                    IconButton(onClick = onOpenDownloads) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(DarkSurfaceAlt)
                                .border(1.dp, DarkCardBorder, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "İndirilenler",
                                tint = KondiAmber,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // YouTube Hesap / Profil Butonu
                    IconButton(onClick = { showAccountDialog = true }) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (isAccountLoggedIn) Color(0xFF132F23) else DarkSurfaceAlt)
                                .border(
                                    1.dp,
                                    if (isAccountLoggedIn) Color(0xFF10B981) else DarkCardBorder,
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isAccountLoggedIn) {
                                Text(
                                    text = (accountName.ifBlank { "Y" }).take(1).uppercase(),
                                    color = Color(0xFF10B981),
                                    fontWeight = FontWeight.Black,
                                    fontSize = 14.sp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.AccountCircle,
                                    contentDescription = "Hesap",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Kategori Filtre Hapları (Chips)
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(categories) { (label, catQuery) ->
                        val isSelected = selectedCategory == label
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSelected) Color(0xFFF1F1F1) else Color(0xFF272727)
                                )
                                .clickable {
                                    selectedCategory = label
                                    query = ""
                                    executeSearch(catQuery)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) Color(0xFF0F0F0F) else Color(0xFFF1F1F1),
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }

                HorizontalDivider(color = DarkCardBorder.copy(alpha = 0.5f), thickness = 0.8.dp)
            }
        },
        containerColor = SurfaceBackground
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Ana Video Akışı
            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = KondiRed,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "YouTube yükleniyor...",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            } else if (videos.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SmartDisplay,
                            contentDescription = null,
                            tint = TextSecondary.copy(alpha = 0.4f),
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = "Sonuç bulunamadı",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = "Arama kutusuna video adı yazabilir veya YouTube bağlantısı yapıştırabilirsiniz.",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(videos, key = { it.id }) { video ->
                        KondiVideoCard(
                            video = video,
                            onPlay = {
                                scope.launch {
                                    isResolvingStream = true
                                    try {
                                        val streamUrl = repository.resolveStreamUrl(video.watchUrl)
                                        if (!streamUrl.isNullOrBlank()) {
                                            onPlayVideo(streamUrl, video.title)
                                        } else {
                                            onPlayVideo(video.watchUrl, video.title)
                                        }
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Oynatma hatası: ${e.message}", Toast.LENGTH_SHORT).show()
                                    } finally {
                                        isResolvingStream = false
                                    }
                                }
                            },
                            onDownloadClick = {
                                selectedVideoForDownload = video
                            }
                        )
                    }

                    item {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }

            // Arama Önerileri Dropdown Kartı
            if (showSuggestions && suggestions.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkSurfaceAlt),
                    elevation = CardDefaults.cardElevation(8.dp),
                    border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        suggestions.take(6).forEach { suggestion ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        suppressSuggestions = true
                                        showSuggestions = false
                                        query = suggestion
                                        executeSearch(suggestion)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = suggestion,
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.NorthWest,
                                    contentDescription = null,
                                    tint = TextSecondary.copy(alpha = 0.5f),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            HorizontalDivider(color = DarkCardBorder.copy(alpha = 0.5f), thickness = 0.5.dp)
                        }
                    }
                }
            }

            if (isResolvingStream) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .clickable(enabled = false) {},
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                        border = BorderStroke(1.dp, DarkCardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = KondiRed,
                                strokeWidth = 2.5.dp
                            )
                            Text(
                                text = "Video akışı çözülüyor...",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }

    // Kondi Tarzı İndirme Kalitesi Seçim ModalBottomSheet'i
    if (selectedVideoForDownload != null) {
        val video = selectedVideoForDownload!!
        var dynamicOptions by remember(video.id) { mutableStateOf<List<YouTubeDownloadOption>?>(null) }
        var isLoadingOptions by remember(video.id) { mutableStateOf(true) }

        LaunchedEffect(video.id) {
            isLoadingOptions = true
            try {
                dynamicOptions = repository.fetchDynamicDownloadOptions(video.watchUrl)
            } catch (_: Exception) {
                dynamicOptions = null
            }
            isLoadingOptions = false
        }

        val options = dynamicOptions ?: remember { repository.getDownloadOptions() }

        ModalBottomSheet(
            onDismissRequest = { selectedVideoForDownload = null },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(vertical = 10.dp)
                        .width(42.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(TextSecondary.copy(alpha = 0.4f))
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                // Video Önizleme Başlığı
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(88.dp)
                            .height(54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(10.dp))
                    ) {
                        AsyncImage(
                            model = video.thumbnailUrl,
                            contentDescription = video.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        if (!video.duration.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(3.dp)
                                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = video.duration,
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = video.title,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = video.channelTitle,
                                color = KondiAmber,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Doğrulanmış",
                                tint = KondiAmber,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = DarkCardBorder.copy(alpha = 0.6f), thickness = 0.8.dp)

                Spacer(modifier = Modifier.height(14.dp))

                // --- 1. MÜZİK / SES SEÇENEKLERİ ---
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(KondiAmber.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = KondiAmber,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = "MÜZİK (Ses Dosyaları)",
                        color = KondiAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    )
                }

                val audioOptions = options.filter { it.qualityType == QualityType.AUDIO }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    audioOptions.forEach { opt ->
                        KondiQualityCard(
                            option = opt,
                            accentColor = KondiAmber,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                selectedVideoForDownload = null
                                downloadManager.startDownload(
                                    title = "[YouTube] ${video.title} [${opt.badge}]",
                                    url = video.watchUrl,
                                    headers = mapOf(
                                        "X-Download-Format" to opt.formatString,
                                        "X-Audio-Only" to "true"
                                    ),
                                    source = "YOUTUBE"
                                )
                                Toast.makeText(
                                    context,
                                    "🎵 ${opt.title} indirmesi başlatıldı!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // --- 2. VİDEO KALİTE SEÇENEKLERİ ---
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(KondiRed.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Movie,
                            contentDescription = null,
                            tint = KondiRed,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = "VİDEO (Görüntü Kaliteleri)",
                        color = KondiRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    )
                    if (isLoadingOptions) {
                        Spacer(modifier = Modifier.width(6.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = KondiRed,
                            strokeWidth = 1.5.dp
                        )
                        Text(
                            text = "Dinamik aranıyor...",
                            color = TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                }

                val videoOptions = options.filter { it.qualityType == QualityType.VIDEO }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    videoOptions.chunked(2).forEach { rowOptions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowOptions.forEach { opt ->
                                val isHighRes = opt.badge.contains("4K") || opt.badge.contains("2K") || opt.badge.contains("FHD")
                                KondiQualityCard(
                                    option = opt,
                                    accentColor = if (isHighRes) KondiRed else PrimaryLight,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        selectedVideoForDownload = null
                                        downloadManager.startDownload(
                                            title = "[YouTube] ${video.title} [${opt.badge}]",
                                            url = video.watchUrl,
                                            headers = mapOf(
                                                "X-Download-Format" to opt.formatString,
                                                "X-Audio-Only" to "false"
                                            ),
                                            source = "YOUTUBE"
                                        )
                                        Toast.makeText(
                                            context,
                                            "🎬 ${opt.title} indirmesi başlatıldı!",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                            }
                            if (rowOptions.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Hemen Kondi Oynatıcıda Aç Butonu (Gradient)
                Button(
                    onClick = {
                        val currentVid = selectedVideoForDownload ?: return@Button
                        selectedVideoForDownload = null
                        scope.launch {
                            try {
                                val streamUrl = repository.resolveStreamUrl(currentVid.watchUrl)
                                if (!streamUrl.isNullOrBlank()) {
                                    onPlayVideo(streamUrl, currentVid.title)
                                } else {
                                    onPlayVideo(currentVid.watchUrl, currentVid.title)
                                }
                            } catch (e: Exception) {
                                Toast.makeText(context, "Oynatma hatası: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                    contentPadding = PaddingValues()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF6366F1), Color(0xFF8B5CF6))
                                ),
                                RoundedCornerShape(14.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "İndirmeden Kondi Oynatıcıda Aç",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = Color.White
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }

    // YouTube Hesap Bilgisi / Oturum Diyaloğu
    if (showAccountDialog) {
        AlertDialog(
            onDismissRequest = { showAccountDialog = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(20.dp),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (isAccountLoggedIn) Color(0xFF132F23) else KondiRed.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isAccountLoggedIn) Icons.Default.CheckCircle else Icons.Default.AccountCircle,
                            contentDescription = null,
                            tint = if (isAccountLoggedIn) Color(0xFF10B981) else KondiRed,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = if (isAccountLoggedIn) "YouTube Hesabı Bağlı" else "YouTube Hesabı Bağla",
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = TextPrimary
                        )
                        Text(
                            text = if (isAccountLoggedIn) "VIP / 18+ ve Özel İçerikler Açık" else "Google ile güvenli oturum açın",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isAccountLoggedIn) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF1A1A28), RoundedCornerShape(12.dp))
                                .border(1.dp, Color(0xFF10B981).copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                                .padding(14.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Oturum Durumu:",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                                Text(
                                    text = accountName.ifBlank { "YouTube Kullanıcısı" },
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF10B981)
                                )
                                Text(
                                    text = "✓ Yaş kısıtlamalı (18+) videolar indirilebilir\n✓ Özel/üyelik videolarına erişim aktif\n✓ Oturum çerezleri yt-dlp ile entegre",
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "YouTube & Google hesabınızı bağlayarak yaş kısıtlamalı (18+) videoları izleyebilir, gizli veya üyelere özel içerikleri sorunsuz indirebilirsiniz.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            lineHeight = 18.sp
                        )
                    }
                }
            },
            confirmButton = {
                if (isAccountLoggedIn) {
                    Button(
                        onClick = {
                            prefs.clearYouTubeAccount()
                            isAccountLoggedIn = false
                            accountName = ""
                            showAccountDialog = false
                            Toast.makeText(context, "YouTube oturumu kapatıldı", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Çıkış Yap", fontWeight = FontWeight.Bold, color = Color.White)
                    }
                } else {
                    Button(
                        onClick = {
                            showAccountDialog = false
                            showLoginSheet = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = KondiRed),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Google ile Giriş Yap", fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showAccountDialog = false }) {
                    Text("Kapat", color = TextSecondary)
                }
            }
        )
    }

    // Google / YouTube WebView Oturum Açma Sayfası
    if (showLoginSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLoginSheet = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.85f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "YouTube & Google Girişi",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = TextPrimary
                        )
                        Text(
                            text = "Giriş yapıldığında oturum çerezleri otomatik kaydedilir",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    IconButton(onClick = { showLoginSheet = false }) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Kapat", tint = TextSecondary)
                    }
                }

                HorizontalDivider(color = DarkCardBorder, thickness = 1.dp)

                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            @SuppressLint("SetJavaScriptEnabled")
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val cookieStr = CookieManager.getInstance().getCookie("https://www.youtube.com")
                                    if (!cookieStr.isNullOrBlank() && 
                                        (cookieStr.contains("SAPISID") || cookieStr.contains("LOGIN_INFO") || cookieStr.contains("SID"))) {
                                        prefs.youtubeCookies = cookieStr
                                        prefs.youtubeAccountName = "Google Hesabı Bağlı"
                                        isAccountLoggedIn = true
                                        accountName = "Google Hesabı Bağlı"
                                        showLoginSheet = false
                                        Toast.makeText(ctx, "YouTube hesabınız başarıyla bağlandı!", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }

                            loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F")
                        }
                    }
                )
            }
        }
    }
}

/**
 * Kondi tarzı ultra modern YouTube video kartı.
 */
@Composable
fun KondiVideoCard(
    video: YouTubeVideo,
    onPlay: () -> Unit,
    onDownloadClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onPlay() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.03f))
            )
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 16:9 Thumbnail ve Gradient Gölge
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color.Black)
            ) {
                AsyncImage(
                    model = video.thumbnailUrl,
                    contentDescription = video.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                // Alt gradient vignette
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.8f)
                                )
                            )
                        )
                )

                // Süre Rozeti
                if (!video.duration.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                            .border(0.5.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = video.duration,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Video Bilgileri ve Kondi İndir Butonu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!video.channelAvatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = video.channelAvatarUrl,
                        contentDescription = video.channelTitle,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(DarkSurfaceAlt)
                            .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(KondiRed.copy(alpha = 0.15f))
                            .border(1.dp, KondiRed.copy(alpha = 0.4f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = video.channelTitle.take(1).uppercase(),
                            color = KondiRed,
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.title,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 19.sp
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = video.channelTitle,
                            color = KondiAmber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = KondiAmber,
                            modifier = Modifier.size(11.dp)
                        )
                    }

                    val metaText = buildString {
                        if (!video.viewCount.isNullOrBlank()) {
                            append(video.viewCount)
                        }
                        if (!video.uploadDate.isNullOrBlank()) {
                            if (isNotEmpty()) append(" • ")
                            append(video.uploadDate)
                        }
                    }
                    if (metaText.isNotBlank()) {
                        Text(
                            text = metaText,
                            color = TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Kondi İkonik Gold İndir Butonu
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFFFFB800), Color(0xFFFF9100))
                            )
                        )
                        .clickable { onDownloadClick() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "İndir",
                            tint = Color(0xFF0F0F12),
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "İNDİR",
                            color = Color(0xFF0F0F12),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Kondi modern kalite kartı.
 */
@Composable
fun KondiQualityCard(
    option: YouTubeDownloadOption,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bgGradient = if (option.qualityType == QualityType.AUDIO) {
        Brush.horizontalGradient(listOf(Color(0xFF261D10), Color(0xFF171410)))
    } else {
        Brush.horizontalGradient(listOf(Color(0xFF24141A), Color(0xFF161218)))
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bgGradient)
            .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = option.title,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accentColor.copy(alpha = 0.25f))
                        .border(0.8.dp, accentColor.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = option.badge,
                        color = accentColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = option.subtitle,
                color = TextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

