package com.myanim.kondi.ui.main

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import com.myanim.kondi.data.local.WatchHistory
import com.myanim.kondi.data.local.KondiDatabase
import com.myanim.kondi.ui.common.MobileDataWarningDialog
import com.myanim.kondi.ui.common.ShimmerHeroBanner
import com.myanim.kondi.ui.common.ShimmerPosterCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.myanim.kondi.data.download.VideoDownloadManager
import com.myanim.kondi.data.local.Download
import com.myanim.kondi.data.prefs.UserPreferencesManager
import com.myanim.kondi.data.youtube.QualityType
import com.myanim.kondi.data.youtube.YouTubeDownloadOption
import com.myanim.kondi.data.youtube.YouTubeRepository
import com.myanim.kondi.data.youtube.YouTubeVideo
import com.myanim.kondi.ui.youtube.KondiQualityCard
import com.myanim.kondi.ui.theme.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

// Renkler ui.theme.Color içinden merkezi olarak karşılanmaktadır
private val KondiRed = KondiBrandRed
private val KondiAmber = KondiBrandAmber
private val DarkCardBg = DarkCardBgToken
private val DarkSurfaceAlt = DarkSurfaceAltToken
private val DarkCardBorder = DarkCardBorderToken

enum class MainNavTab(val title: String, val icon: ImageVector) {
    HOME("Ana Sayfa", Icons.Default.Home),
    DOWNLOADS("İndirilenler", Icons.Default.Download),
    SETTINGS("Ayarlar", Icons.Default.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KondiMainScreen(
    onOpenAnimecix: () -> Unit,
    onOpenAnizium: () -> Unit = {},
    onOpenHentaizm: () -> Unit,
    onOpenProvider: (providerId: String) -> Unit,
    onOpenHub: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlayVideo: (streamUrl: String, title: String) -> Unit,
    onOpenAnimecixDetail: (id: Int) -> Unit = {},
    onOpenHentaizmDetail: (url: String) -> Unit = {},
    onOpenProviderDetail: (providerId: String, url: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val repository = remember { YouTubeRepository() }
    val downloadManager = remember { VideoDownloadManager.getInstance(context) }
    val prefs = remember { UserPreferencesManager.getInstance(context) }

    var currentTab by remember { mutableStateOf(MainNavTab.HOME) }
    var query by remember { mutableStateOf("") }
    var videos by remember { mutableStateOf<List<YouTubeVideo>>(emptyList()) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showSuggestions by remember { mutableStateOf(false) }
    var isSearchFocused by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }

    // İndirme & Oynatma durumları
    var selectedVideoForDownload by remember { mutableStateOf<YouTubeVideo?>(null) }
    var isResolvingStream by remember { mutableStateOf(false) }
    var showMoviePlatformsSheet by remember { mutableStateOf(false) }

    // Stealth / Gizli Mod State'leri (NSFW Gizleme)
    var isNsfwActive by remember { mutableStateOf(prefs.isNsfwEnabled) }
    var logoTapCount by remember { mutableIntStateOf(0) }
    var lastLogoTapTime by remember { mutableLongStateOf(0L) }
    var showNsfwPinPrompt by remember { mutableStateOf(false) }
    var enteredPin by remember { mutableStateOf("") }

    // İndirmeler Akışı
    val allDownloads by downloadManager.downloadsFlow.collectAsStateWithLifecycle(emptyList())
    val activeDownloads = remember(allDownloads) {
        allDownloads.filter { it.status == "DOWNLOADING" || it.status == "PENDING" }
    }
    val completedDownloads = remember(allDownloads) {
        allDownloads.filter { it.status == "COMPLETED" }.sortedByDescending { it.updatedAt }.take(6)
    }

    // İzleme Geçmişi ve Kaldığın Yerden Devam Et Akışı
    val db = remember { KondiDatabase.getDatabase(context) }
    val watchHistoryDao = remember { db.watchHistoryDao() }
    val watchHistoryList by watchHistoryDao.getAllHistory().collectAsStateWithLifecycle(emptyList())
    val continueWatchingList = remember(watchHistoryList) {
        watchHistoryList.filter { 
            it.positionMs > 5000L && it.durationMs > 0L && it.positionMs < (it.durationMs * 0.95)
        }.distinctBy { it.videoUrl }.take(8)
    }
    var isMiniBarDismissed by rememberSaveable { mutableStateOf(false) }
    val latestContinueItem = remember(continueWatchingList) { continueWatchingList.firstOrNull() }

    // Hesap durumları
    var isAccountLoggedIn by remember { mutableStateOf(prefs.isYouTubeLoggedIn) }
    var accountName by remember { mutableStateOf(prefs.youtubeAccountName) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var showLoginSheet by remember { mutableStateOf(false) }

    var pendingDownloadAction by remember { mutableStateOf<((wifiOnly: Boolean) -> Unit)?>(null) }
    var showMobileDataDialog by remember { mutableStateOf(false) }

    // Çift tıkla çıkış kontrolü
    var lastBackPressTime by remember { mutableLongStateOf(0L) }

    BackHandler {
        when {
            selectedVideoForDownload != null -> {
                selectedVideoForDownload = null
            }
            showMoviePlatformsSheet -> {
                showMoviePlatformsSheet = false
            }
            showAccountDialog -> {
                showAccountDialog = false
            }
            showLoginSheet -> {
                showLoginSheet = false
            }
            showNsfwPinPrompt -> {
                showNsfwPinPrompt = false
            }
            showMobileDataDialog -> {
                showMobileDataDialog = false
            }
            showSuggestions -> {
                showSuggestions = false
            }
            isSearchFocused -> {
                focusManager.clearFocus()
            }
            videos.isNotEmpty() || query.isNotBlank() -> {
                videos = emptyList()
                query = ""
                focusManager.clearFocus()
            }
            currentTab != MainNavTab.HOME -> {
                currentTab = MainNavTab.HOME
            }
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressTime < 2000L) {
                    (context as? android.app.Activity)?.finish()
                } else {
                    lastBackPressTime = now
                    Toast.makeText(context, "Çıkmak için tekrar basın", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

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

    // Android Yerel Hesap Seçici
    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val email = result.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
        if (!email.isNullOrBlank()) {
            val displayName = email.substringBefore("@")
            prefs.saveGoogleAccount(name = displayName, email = email, avatarUrl = null)
            isAccountLoggedIn = true
            accountName = displayName
            showAccountDialog = false
            Toast.makeText(context, "Hoş geldiniz, $displayName!", Toast.LENGTH_SHORT).show()
        }
    }

    fun launchNativeAccountPicker() {
        try {
            val intent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                android.accounts.AccountManager.newChooseAccountIntent(
                    null,
                    null,
                    arrayOf("com.google"),
                    null,
                    null,
                    null,
                    null
                )
            } else {
                @Suppress("DEPRECATION")
                android.accounts.AccountManager.newChooseAccountIntent(
                    null,
                    null,
                    arrayOf("com.google"),
                    false,
                    null,
                    null,
                    null,
                    null
                )
            }
            accountPickerLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "Hesap seçici açılamadı", Toast.LENGTH_SHORT).show()
        }
    }

    fun executeSearch(searchQuery: String) {
        val trimmed = searchQuery.trim()
        if (trimmed.isBlank()) return
        focusManager.clearFocus()
        showSuggestions = false
        isLoading = true

        scope.launch {
            try {
                // Doğrudan video URL kontrolü (.mp4, .m3u8, .mkv)
                if ((trimmed.endsWith(".mp4") || trimmed.endsWith(".m3u8") || trimmed.endsWith(".mkv")) && trimmed.startsWith("http")) {
                    val directTitle = "Video_" + (System.currentTimeMillis() % 100000)
                    executeWithNetworkCheck { wifiOnly ->
                        downloadManager.startDownload(directTitle, trimmed, wifiOnly = wifiOnly, source = "DIRECT")
                        val msg = if (wifiOnly) "Wi-Fi bekleniyor: $directTitle" else "Direkt video indirmesi başlatıldı!"
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                    isLoading = false
                    return@launch
                }

                val directId = repository.extractVideoId(trimmed)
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
                    videos = repository.searchVideos(trimmed)
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Arama hatası: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isLoading = false
            }
        }
    }

    // Debounced arama önerileri
    var suggestionJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(query) {
        if (query.trim().length >= 2 && !repository.isYouTubeUrl(query)) {
            suggestionJob?.cancel()
            suggestionJob = scope.launch {
                delay(200)
                suggestions = repository.getSuggestions(query)
                showSuggestions = suggestions.isNotEmpty()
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
                // Şık & Minimal Üst Başlık Barı
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // KONDI Logo (5 kez tıklanınca Gizli Mod açılır/kapanır)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.clickable {
                            val now = System.currentTimeMillis()
                            if (now - lastLogoTapTime < 800L) {
                                logoTapCount++
                            } else {
                                logoTapCount = 1
                            }
                            lastLogoTapTime = now

                            if (logoTapCount >= 5) {
                                logoTapCount = 0
                                if (!prefs.isNsfwEnabled && prefs.nsfwPin.isNotBlank()) {
                                    showNsfwPinPrompt = true
                                } else {
                                    val newState = !prefs.isNsfwEnabled
                                    prefs.isNsfwEnabled = newState
                                    isNsfwActive = newState
                                    val msg = if (newState) "Gizli Mod: Yetişkin İçerikleri Açıldı 🔓" else "Gizli Mod: Yetişkin İçerikleri Gizlendi 🔒"
                                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                query = ""
                                videos = emptyList()
                            }
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(KondiRed),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = "KONDI",
                            fontWeight = FontWeight.Black,
                            fontSize = 20.sp,
                            color = Color.White,
                            letterSpacing = (-0.5).sp
                        )
                    }

                    // Sağ Taraf: Profil & Oturum İkonu
                    IconButton(
                        onClick = { showAccountDialog = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (isAccountLoggedIn) Color(0xFF132F23) else DarkSurfaceAlt)
                                .border(
                                    1.dp,
                                    if (isAccountLoggedIn) Color(0xFF10B981) else DarkCardBorder,
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isAccountLoggedIn && prefs.youtubeAccountAvatar.isNotBlank()) {
                                AsyncImage(
                                    model = prefs.youtubeAccountAvatar,
                                    contentDescription = "Hesap",
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                            } else if (isAccountLoggedIn) {
                                Text(
                                    text = (accountName.ifBlank { "G" }).take(1).uppercase(),
                                    color = Color(0xFF10B981),
                                    fontWeight = FontWeight.Black,
                                    fontSize = 13.sp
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

                HorizontalDivider(color = DarkCardBorder.copy(alpha = 0.4f), thickness = 0.8.dp)
            }
        },
        bottomBar = {
            Column {
                if (!isMiniBarDismissed && latestContinueItem != null) {
                    FloatingMiniContinueBar(
                        item = latestContinueItem,
                        onPlay = { onPlayVideo(latestContinueItem.videoUrl, latestContinueItem.title) },
                        onDismiss = { isMiniBarDismissed = true }
                    )
                }
                // Sadece 3 Sade Sekme: Ana Sayfa, İndirilenler, Ayarlar
                NavigationBar(
                containerColor = SurfaceBackground,
                tonalElevation = 0.dp,
                modifier = Modifier.border(
                    BorderStroke(0.8.dp, DarkCardBorder.copy(alpha = 0.5f))
                )
            ) {
                MainNavTab.values().forEach { tab ->
                    val isSelected = currentTab == tab
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = {
                            when (tab) {
                                MainNavTab.HOME -> {
                                    currentTab = MainNavTab.HOME
                                    query = ""
                                    videos = emptyList()
                                }
                                MainNavTab.DOWNLOADS -> onOpenDownloads()
                                MainNavTab.SETTINGS -> onOpenSettings()
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.title,
                                tint = if (isSelected) KondiRed else TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        label = {
                            Text(
                                text = tab.title,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) Color.White else TextSecondary
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = KondiRed.copy(alpha = 0.15f)
                        )
                    )
                }
            }
        }
        },
        containerColor = SurfaceBackground
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                // 1. MERKEZİ İNDİRME & ARAMA ALANI (Seal Tarzı Ultra Minimal)
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                        border = BorderStroke(1.dp, DarkCardBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Link / Arama Kutusu
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { isSearchFocused = it.isFocused },
                                placeholder = {
                                    Text(
                                        text = "Video linki yapıştırın veya arayın...",
                                        fontSize = 13.sp,
                                        color = TextSecondary.copy(alpha = 0.65f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Link,
                                        contentDescription = null,
                                        tint = KondiRed,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                trailingIcon = {
                                    if (query.isNotBlank()) {
                                        IconButton(onClick = {
                                            query = ""
                                            videos = emptyList()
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
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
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
                                keyboardActions = KeyboardActions(onSearch = {
                                    executeSearch(query)
                                })
                            )

                            // Hızlı Eylem Butonları
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (query.isNotBlank()) {
                                            executeSearch(query)
                                        } else {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            val clipText = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
                                            if (!clipText.isNullOrBlank()) {
                                                query = clipText
                                                executeSearch(clipText)
                                            } else {
                                                Toast.makeText(context, "Lütfen bir link girin veya yapıştırın", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = KondiRed)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (query.isNotBlank()) "İndir / Seçenekler" else "Link Çöz & İndir",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = Color.White
                                    )
                                }

                                OutlinedButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        val clipText = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
                                        if (!clipText.isNullOrBlank()) {
                                            query = clipText
                                            executeSearch(clipText)
                                        } else {
                                            Toast.makeText(context, "Panoda link bulunamadı", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.height(42.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, DarkCardBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentPaste,
                                        contentDescription = null,
                                        tint = TextPrimary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Yapıştır",
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. HIZLI PLATFORM KISAYOLLARI (Tek Satır, Sade Koyu Haplar)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PlatformPill(
                            icon = Icons.Default.AutoAwesome,
                            label = "AnimeciX",
                            accentColor = Color(0xFF8B5CF6),
                            modifier = Modifier.weight(1f),
                            onClick = onOpenAnimecix
                        )

                        PlatformPill(
                            icon = Icons.Default.Tv,
                            label = "Anizium",
                            accentColor = Color(0xFF3B82F6),
                            modifier = Modifier.weight(1f),
                            onClick = onOpenAnizium
                        )

                        PlatformPill(
                            icon = Icons.Default.Movie,
                            label = "Dizi & Film",
                            accentColor = Color(0xFF10B981),
                            modifier = Modifier.weight(1f),
                            onClick = { showMoviePlatformsSheet = true }
                        )

                        if (isNsfwActive) {
                            PlatformPill(
                                icon = Icons.Default.GridView,
                                label = "Kanallar",
                                accentColor = KondiAmber,
                                modifier = Modifier.weight(1f),
                                onClick = onOpenHub
                            )
                        }
                    }
                }

                // 3. İÇERİK BÖLÜMÜ
                if (isLoading) {
                    item {
                        ShimmerHeroBanner()
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            repeat(3) {
                                ShimmerPosterCard(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else if (videos.isNotEmpty()) {
                    // --- ARAMA SONUÇLARI (KOMPAKT & GÖZ YORMAYAN) ---
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Sonuçlar (${videos.size})",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            TextButton(onClick = {
                                videos = emptyList()
                                query = ""
                            }) {
                                Text("Kapat", color = TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }

                    items(videos, key = { it.id }) { video ->
                        CompactKondiVideoCard(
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
                } else {
                    // --- 1. HERO SPOTLIGHT BANNER (Büyük Manşet Alanı) ---
                    item {
                        HeroSpotlightBanner(
                            onOpenAnimecix = onOpenAnimecix,
                            onOpenMovie = { showMoviePlatformsSheet = true },
                            onOpenHub = onOpenHub
                        )
                    }

                    // --- 2. KALDIĞIN YERDEN DEVAM ET (İzleme Geçmişi Kartları) ---
                    if (continueWatchingList.isNotEmpty()) {
                        item {
                            ContinueWatchingSection(
                                items = continueWatchingList,
                                onPlay = { url, title -> onPlayVideo(url, title) },
                                onDelete = { item ->
                                    scope.launch(Dispatchers.IO) {
                                        watchHistoryDao.deleteHistory(item)
                                    }
                                }
                            )
                        }
                    }

                    // --- 3. AKTİF İNDİRMELER (Varsa) ---
                    if (activeDownloads.isNotEmpty()) {
                        item {
                            ActiveDownloadBanner(
                                activeDownloads = activeDownloads,
                                onClick = onOpenDownloads
                            )
                        }
                    }

                    // --- 4. SON İNDİRİLENLER (Varsa) ---
                    if (completedDownloads.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Son İndirilenler",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                TextButton(onClick = onOpenDownloads) {
                                    Text("Tümünü Gör", color = PrimaryLight, fontSize = 12.sp)
                                }
                            }
                        }

                        items(completedDownloads, key = { it.id }) { download ->
                            CompletedDownloadRow(
                                download = download,
                                onPlay = { onPlayVideo(download.filePath, download.title) }
                            )
                        }
                    } else if (activeDownloads.isEmpty() && continueWatchingList.isEmpty()) {
                        // Boş Durum (Ultra Temiz Rehber)
                        item {
                            MinimalEmptyState(
                                onPasteClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clipText = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
                                    if (!clipText.isNullOrBlank()) {
                                        query = clipText
                                        executeSearch(clipText)
                                    } else {
                                        Toast.makeText(context, "Panoda link bulunamadı", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // Arama Önerileri Dropdown Kartı
            if (showSuggestions && suggestions.isNotEmpty() && isSearchFocused) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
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
                                        query = suggestion
                                        executeSearch(suggestion)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.NorthWest,
                                    contentDescription = null,
                                    tint = TextSecondary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Çözümleme Loading İndikatörü
            if (isResolvingStream) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f))
                        .clickable(enabled = false) {},
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, DarkCardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = KondiRed,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = "Yayın adresi çözülüyor...",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }

    // Sinema & Dizi Sade Seçim BottomSheet'i
    if (showMoviePlatformsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoviePlatformsSheet = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Sinema & Dizi Platformları",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    IconButton(onClick = { showMoviePlatformsSheet = false }) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Kapat", tint = TextSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                val platforms = remember {
                    listOf(
                        Triple("HDFilmCehennemi", "HD Film Cehennemi", "Türkiye'nin en popüler film ve dizi arşivi"),
                        Triple("FilmMakinesi", "Film Makinesi", "Yerli ve yabancı en yeni filmler"),
                        Triple("FilmModu", "Film Modu", "Full HD film koleksiyonu"),
                        Triple("Dizipal", "Dizipal", "Popüler dizi ve sinema yapımları"),
                        Triple("SezonlukDizi", "Sezonluk Dizi", "Bölüm ve sezon arşivi"),
                        Triple("YabanciDizi", "Yabancı Dizi", "Güncel yabancı diziler"),
                        Triple("HDKore", "HD Kore (K-Drama)", "Asya ve Kore yapımları")
                    )
                }

                platforms.forEach { (id, name, desc) ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                showMoviePlatformsSheet = false
                                onOpenProvider(id)
                            },
                        colors = CardDefaults.cardColors(containerColor = DarkSurfaceAlt),
                        border = BorderStroke(1.dp, DarkCardBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Movie,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = name,
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = desc,
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                                contentDescription = null,
                                tint = TextSecondary.copy(alpha = 0.5f),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }

    // İndirme Kalitesi Seçim ModalBottomSheet'i
    if (selectedVideoForDownload != null) {
        val video = selectedVideoForDownload!!
        val options = remember { repository.getDownloadOptions() }
        val audioOptions = options.filter { it.qualityType == QualityType.AUDIO }
        val videoOptions = options.filter { it.qualityType == QualityType.VIDEO }

        ModalBottomSheet(
            onDismissRequest = { selectedVideoForDownload = null },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(vertical = 10.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.3f))
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                // Video Önizleme
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(100.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black)
                    ) {
                        AsyncImage(
                            model = video.thumbnailUrl,
                            contentDescription = video.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = video.title,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = video.channelTitle,
                            color = KondiAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Ses (MP3)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = KondiAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "SES & MÜZİK (MP3)",
                        color = KondiAmber,
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp,
                        letterSpacing = 0.5.sp
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    audioOptions.forEach { opt ->
                        KondiQualityCard(
                            option = opt,
                            accentColor = KondiAmber,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                selectedVideoForDownload = null
                                executeWithNetworkCheck { wifiOnly ->
                                    downloadManager.startDownload(
                                        title = "[Müzik] ${video.title} [${opt.badge}]",
                                        url = video.watchUrl,
                                        wifiOnly = wifiOnly,
                                        headers = mapOf(
                                            "X-Download-Format" to opt.formatString,
                                            "X-Audio-Only" to "true"
                                        ),
                                        source = "YOUTUBE"
                                    )
                                    val msg = if (wifiOnly) "Wi-Fi bekleniyor: ${opt.title}" else "🎵 ${opt.title} indirmesi başlatıldı!"
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Video (MP4)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Videocam,
                        contentDescription = null,
                        tint = KondiRed,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "VİDEO (MP4)",
                        color = KondiRed,
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp,
                        letterSpacing = 0.5.sp
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        videoOptions.take(2).forEach { opt ->
                            KondiQualityCard(
                                option = opt,
                                accentColor = KondiRed,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    selectedVideoForDownload = null
                                    executeWithNetworkCheck { wifiOnly ->
                                        downloadManager.startDownload(
                                            title = "[YouTube] ${video.title} [${opt.badge}]",
                                            url = video.watchUrl,
                                            wifiOnly = wifiOnly,
                                            headers = mapOf(
                                                "X-Download-Format" to opt.formatString,
                                                "X-Audio-Only" to "false"
                                            ),
                                            source = "YOUTUBE"
                                        )
                                        val msg = if (wifiOnly) "Wi-Fi bekleniyor: ${opt.title}" else "🎬 ${opt.title} indirmesi başlatıldı!"
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        videoOptions.drop(2).take(2).forEach { opt ->
                            KondiQualityCard(
                                option = opt,
                                accentColor = PrimaryLight,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    selectedVideoForDownload = null
                                    executeWithNetworkCheck { wifiOnly ->
                                        downloadManager.startDownload(
                                            title = "[YouTube] ${video.title} [${opt.badge}]",
                                            url = video.watchUrl,
                                            wifiOnly = wifiOnly,
                                            headers = mapOf(
                                                "X-Download-Format" to opt.formatString,
                                                "X-Audio-Only" to "false"
                                            ),
                                            source = "YOUTUBE"
                                        )
                                        val msg = if (wifiOnly) "Wi-Fi bekleniyor: ${opt.title}" else "🎬 ${opt.title} indirmesi başlatıldı!"
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Kondi Oynatıcıda Aç Butonu
                Button(
                    onClick = {
                        val currentVid = selectedVideoForDownload ?: return@Button
                        selectedVideoForDownload = null
                        scope.launch {
                            isResolvingStream = true
                            try {
                                val streamUrl = repository.resolveStreamUrl(currentVid.watchUrl)
                                if (!streamUrl.isNullOrBlank()) {
                                    onPlayVideo(streamUrl, currentVid.title)
                                } else {
                                    onPlayVideo(currentVid.watchUrl, currentVid.title)
                                }
                            } catch (e: Exception) {
                                Toast.makeText(context, "Oynatma hatası: ${e.message}", Toast.LENGTH_SHORT).show()
                            } finally {
                                isResolvingStream = false
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryDark)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "İndirmeden Kondi Oynatıcıda Aç",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = Color.White
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }

    // Google / YouTube Hesap Bilgisi Diyaloğu
    if (showAccountDialog) {
        AlertDialog(
            onDismissRequest = { showAccountDialog = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(20.dp),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountCircle,
                        contentDescription = null,
                        tint = if (isAccountLoggedIn) Color(0xFF10B981) else KondiRed,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = if (isAccountLoggedIn) "Google Hesabınız" else "Google / YouTube Girişi",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = TextPrimary
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isAccountLoggedIn) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(DarkSurfaceAlt)
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (prefs.youtubeAccountAvatar.isNotBlank()) {
                                AsyncImage(
                                    model = prefs.youtubeAccountAvatar,
                                    contentDescription = accountName,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .border(1.5.dp, Color(0xFF10B981), CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF132F23))
                                        .border(1.5.dp, Color(0xFF10B981), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = (accountName.ifBlank { "G" }).take(1).uppercase(),
                                        color = Color(0xFF10B981),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 17.sp
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = accountName.ifBlank { "Google Hesabı" },
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (prefs.youtubeAccountEmail.isNotBlank()) {
                                    Text(
                                        text = prefs.youtubeAccountEmail,
                                        color = TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    } else {
                        val deviceAccounts = remember(showAccountDialog) {
                            try {
                                val am = context.getSystemService(Context.ACCOUNT_SERVICE) as? android.accounts.AccountManager
                                am?.getAccountsByType("com.google")?.map { it.name }?.distinct() ?: emptyList()
                            } catch (_: Exception) {
                                emptyList<String>()
                            }
                        }

                        if (deviceAccounts.isNotEmpty()) {
                            Text(
                                text = "Telefondaki Hesaplar:",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                deviceAccounts.forEach { email ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val displayName = email.substringBefore("@")
                                                prefs.saveGoogleAccount(name = displayName, email = email, avatarUrl = null)
                                                isAccountLoggedIn = true
                                                accountName = displayName
                                                showAccountDialog = false
                                                Toast.makeText(context, "Giriş yapıldı: $email", Toast.LENGTH_SHORT).show()
                                            },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = CardDefaults.cardColors(containerColor = DarkSurfaceAlt),
                                        border = BorderStroke(1.dp, Color(0xFF2563EB).copy(alpha = 0.4f))
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Text(
                                                text = email,
                                                color = TextPrimary,
                                                fontSize = 12.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "Seç",
                                                color = Color(0xFF60A5FA),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = { launchNativeAccountPicker() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB))
                        ) {
                            Icon(imageVector = Icons.Default.AccountCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Telefondaki Google ile Giriş", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                showAccountDialog = false
                                showLoginSheet = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, DarkCardBorder)
                        ) {
                            Icon(imageVector = Icons.Default.Language, contentDescription = null, tint = KondiRed, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("YouTube Web Girişi", color = TextPrimary, fontSize = 12.sp)
                        }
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
                            Toast.makeText(context, "Oturum kapatıldı", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Çıkış Yap", color = Color.White, fontSize = 12.sp)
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

    // Google / YouTube WebView Sayfası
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
                    Text(
                        text = "Google ile Giriş Yap",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = TextPrimary
                    )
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
                                private fun checkCookies() {
                                    val ytCookie = CookieManager.getInstance().getCookie("https://www.youtube.com") ?: ""
                                    val googleCookie = CookieManager.getInstance().getCookie("https://accounts.google.com") ?: ""
                                    val combined = "$ytCookie; $googleCookie"
                                    if (combined.contains("SAPISID") || combined.contains("LOGIN_INFO") || combined.contains("SID") || combined.contains("SSID")) {
                                        prefs.youtubeCookies = combined
                                        prefs.youtubeAccountName = "YouTube Hesabı Bağlandı"
                                        isAccountLoggedIn = true
                                        accountName = "YouTube Hesabı"
                                        showLoginSheet = false
                                        Toast.makeText(ctx, "YouTube hesabınız bağlandı!", Toast.LENGTH_LONG).show()
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    checkCookies()
                                }

                                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                    super.doUpdateVisitedHistory(view, url, isReload)
                                    checkCookies()
                                }
                            }

                            loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F")
                        }
                    }
                )
            }
        }
    }

    if (showNsfwPinPrompt) {
        AlertDialog(
            onDismissRequest = {
                showNsfwPinPrompt = false
                enteredPin = ""
            },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(16.dp),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = KondiRed)
                    Text("Gizli Mod PIN Kodu", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Yetişkin içeriklerini açmak için belirlediğiniz PIN kodunu girin:",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = enteredPin,
                        onValueChange = { if (it.length <= 6 && it.all { c -> c.isDigit() }) enteredPin = it },
                        placeholder = { Text("PIN Kodu", color = TextSecondary) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KondiRed,
                            unfocusedBorderColor = DarkCardBorder,
                            focusedContainerColor = DarkSurfaceAlt,
                            unfocusedContainerColor = DarkSurfaceAlt,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (enteredPin == prefs.nsfwPin) {
                            prefs.isNsfwEnabled = true
                            isNsfwActive = true
                            showNsfwPinPrompt = false
                            enteredPin = ""
                            android.widget.Toast.makeText(context, "Gizli Mod: Yetişkin İçerikleri Açıldı 🔓", android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            android.widget.Toast.makeText(context, "Hatalı PIN Kodu!", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = KondiRed)
                ) {
                    Text("Aç", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showNsfwPinPrompt = false
                    enteredPin = ""
                }) {
                    Text("İptal", color = TextSecondary)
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

/**
 * Tek satırlık sade ve şık platform kısayol butonu
 */
@Composable
private fun PlatformPill(
    icon: ImageVector,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.28f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.12f),
                            Color.Transparent
                        )
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f))
                        .border(0.8.dp, accentColor.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = accentColor,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Text(
                    text = label,
                    color = TextPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Kompakt, göz yormayan arama sonucu video kartı
 */
@Composable
private fun CompactKondiVideoCard(
    video: YouTubeVideo,
    onPlay: () -> Unit,
    onDownloadClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onPlay() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(1.dp, DarkCardBorder.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Küçük 16:9 Thumbnail
            Box(
                modifier = Modifier
                    .width(105.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black)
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
                            .padding(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.8f))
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

            // Başlık & Kanal
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = video.channelTitle,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Hızlı İndir Butonu
            IconButton(
                onClick = onDownloadClick,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(KondiRed.copy(alpha = 0.15f))
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = "İndir",
                    tint = KondiRed,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Aktif indirmeler için ana ekranda minimalist ilerleme bildirim kartı
 */
@Composable
private fun ActiveDownloadBanner(
    activeDownloads: List<Download>,
    onClick: () -> Unit
) {
    val first = activeDownloads.firstOrNull() ?: return
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(1.dp, KondiRed.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    CircularProgressIndicator(
                        progress = { first.progress / 100f },
                        color = KondiRed,
                        trackColor = DarkSurfaceAlt,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = first.title,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = "%${first.progress}",
                    color = KondiRed,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            LinearProgressIndicator(
                progress = { first.progress / 100f },
                color = KondiRed,
                trackColor = DarkSurfaceAlt,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
            )
        }
    }
}

/**
 * Son indirilen tekil video satırı
 */
@Composable
private fun CompletedDownloadRow(
    download: Download,
    onPlay: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onPlay() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(1.dp, DarkCardBorder.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF10B981).copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = download.title,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (download.totalBytes > 0) {
                    Text(
                        text = formatFileSize(download.totalBytes),
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            IconButton(
                onClick = onPlay,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayCircle,
                    contentDescription = "Oynat",
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * Hiç indirme veya arama yokken gösterilen sade illüstrasyon & rehber
 */
@Composable
private fun MinimalEmptyState(
    onPasteClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(DarkCardBg)
                .border(1.dp, DarkCardBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.DownloadForOffline,
                contentDescription = null,
                tint = KondiRed.copy(alpha = 0.8f),
                modifier = Modifier.size(32.dp)
            )
        }

        Text(
            text = "Video veya Müzik İndir",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

        Text(
            text = "YouTube, AnimeciX, Dizi ve Film linklerini yukarıya yapıştırarak anında indirin.",
            fontSize = 12.sp,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return ""
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.1f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> String.format(Locale.US, "%.0f KB", kb)
    }
}

private fun formatMillis(ms: Long): String {
    val totalSec = ms / 1000
    val m = totalSec / 60
    val s = totalSec % 60
    return if (m >= 60) {
        val h = m / 60
        val remM = m % 60
        String.format(Locale.getDefault(), "%d:%02d:%02d", h, remM, s)
    } else {
        String.format(Locale.getDefault(), "%02d:%02d", m, s)
    }
}

data class SpotlightItem(
    val title: String,
    val subtitle: String,
    val rating: String,
    val imageUrl: String,
    val badge: String,
    val action: () -> Unit
)

@Composable
private fun HeroSpotlightBanner(
    onOpenAnimecix: () -> Unit,
    onOpenMovie: () -> Unit,
    onOpenHub: () -> Unit
) {
    val spotlights = remember {
        listOf(
            SpotlightItem(
                title = "Solo Leveling: Arise",
                subtitle = "Aksiyon / Fantezi • 1080p Full HD",
                rating = "★ 8.9",
                imageUrl = "https://images.alphacoders.com/134/1347623.png",
                badge = "TREND ANİME",
                action = onOpenAnimecix
            ),
            SpotlightItem(
                title = "The Mentalist",
                subtitle = "Suç / Gizem / Zeka • 7 Sezon Tam",
                rating = "★ 8.2",
                imageUrl = "https://images.alphacoders.com/694/694073.jpg",
                badge = "POPÜLER DİZİ",
                action = onOpenMovie
            ),
            SpotlightItem(
                title = "Attack on Titan",
                subtitle = "Efsanevi Anime Klasiği • Final Sezon",
                rating = "★ 9.1",
                imageUrl = "https://images.alphacoders.com/131/1314649.jpeg",
                badge = "ÖNE ÇIKAN",
                action = onOpenAnimecix
            ),
            SpotlightItem(
                title = "Breaking Bad",
                subtitle = "Suç / Dram • Türkçe Dublaj & Altyazı",
                rating = "★ 9.5",
                imageUrl = "https://images.alphacoders.com/605/605592.png",
                badge = "IMDb TOP 250",
                action = onOpenMovie
            )
        )
    }

    var currentIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (isActive) {
            delay(5500L)
            currentIndex = (currentIndex + 1) % spotlights.size
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable { spotlights[currentIndex].action() },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        AnimatedContent(
            targetState = currentIndex,
            transitionSpec = {
                fadeIn(animationSpec = androidx.compose.animation.core.tween(500)) togetherWith
                    fadeOut(animationSpec = androidx.compose.animation.core.tween(500))
            },
            label = "hero_spotlight"
        ) { targetIndex ->
            val item = spotlights[targetIndex]
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = item.imageUrl,
                    contentDescription = item.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                // Sinematik Gradyan Filtresi (Alttan Koyu Erime)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color(0x330B0C15),
                                    Color(0xCC0B0C15),
                                    Color(0xFF0B0C15)
                                )
                            )
                        )
                )

                // İçerik Detayları & Buton
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Üst Rozetler (Badge + Rating)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(KondiRed)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = item.badge,
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.5.sp
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.7f))
                                .border(0.8.dp, KondiAmber.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = item.rating,
                                color = KondiAmber,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Alt Başlık ve Hemen İzle Butonu
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = item.title,
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.subtitle,
                                color = Color.White.copy(alpha = 0.75f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { item.action() },
                                colors = ButtonDefaults.buttonColors(containerColor = KondiRed),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Hemen İzle",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Karusel Nokta Göstergeleri
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                spotlights.indices.forEach { index ->
                                    val isActive = index == targetIndex
                                    val animatedWidth by androidx.compose.animation.core.animateDpAsState(
                                        targetValue = if (isActive) 18.dp else 5.dp,
                                        animationSpec = androidx.compose.animation.core.tween(300),
                                        label = "dot_width"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .height(5.dp)
                                            .width(animatedWidth)
                                            .clip(CircleShape)
                                            .background(if (isActive) KondiRed else Color.White.copy(alpha = 0.4f))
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
private fun ContinueWatchingSection(
    items: List<WatchHistory>,
    onPlay: (url: String, title: String) -> Unit,
    onDelete: (WatchHistory) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = KondiRed,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Kaldığın Yerden Devam Et",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
            Text(
                text = "${items.size} içerik",
                color = TextSecondary,
                fontSize = 11.sp
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            items(items, key = { it.videoUrl }) { item ->
                ContinueWatchingCard(
                    item = item,
                    onPlay = { onPlay(item.videoUrl, item.title) },
                    onDelete = { onDelete(item) }
                )
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    item: WatchHistory,
    onPlay: () -> Unit,
    onDelete: () -> Unit
) {
    val progressFraction = if (item.durationMs > 0) {
        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val remainingMs = (item.durationMs - item.positionMs).coerceAtLeast(0L)
    val remainingText = if (remainingMs >= 60_000L) {
        "${remainingMs / 60_000L} dk kaldı"
    } else {
        "${remainingMs / 1000L} sn kaldı"
    }

    Card(
        modifier = Modifier
            .width(220.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable { onPlay() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(115.dp)
                    .background(DarkSurfaceAlt)
            ) {
                if (!item.posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.posterUrl,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF1F2233), Color(0xFF13141F))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayCircle,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                // Ortadaki Oynat İkonu
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                        .align(Alignment.Center),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Oynat",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Kalan Süre Rozeti
                Box(
                    modifier = Modifier
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.75f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .align(Alignment.TopEnd)
                ) {
                    Text(
                        text = remainingText,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                // Sil / Kapat butonu
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(28.dp)
                        .padding(4.dp)
                        .align(Alignment.TopStart)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Kaldır",
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                // Alt Kırmızı İlerleme Çubuğu
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter),
                    color = KondiRed,
                    trackColor = Color.DarkGray.copy(alpha = 0.5f)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = item.title,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${formatMillis(item.positionMs)} / ${formatMillis(item.durationMs)}",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun FloatingMiniContinueBar(
    item: WatchHistory,
    onPlay: () -> Unit,
    onDismiss: () -> Unit
) {
    val progress = if (item.durationMs > 0) (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clickable(onClick = onPlay),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg.copy(alpha = 0.94f)),
        border = BorderStroke(1.dp, KondiRed.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(KondiRed.copy(alpha = 0.18f))
                        .border(1.dp, KondiRed.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Oynat",
                        tint = KondiRed,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Kaldığın Yerden Devam Et",
                        color = KondiRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = item.title,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onPlay,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircle,
                        contentDescription = "Oynat",
                        tint = KondiRed,
                        modifier = Modifier.size(24.dp)
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Kapat",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.08f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(
                                listOf(KondiRed.copy(alpha = 0.7f), KondiRed)
                            )
                        )
                )
            }
        }
    }
}
