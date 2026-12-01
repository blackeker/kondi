package com.myanim.kondi.ui.download

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.myanim.kondi.data.download.VideoDownloadManager
import com.myanim.kondi.data.local.KondiDatabase
import com.myanim.kondi.data.local.WatchHistory
import com.myanim.kondi.ui.theme.*
import com.myanim.kondi.util.ExternalPlayerHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Renkler ui.theme.Color içinden merkezi olarak karşılanmaktadır
private val KondiRed = KondiBrandRed
private val KondiAmber = KondiBrandAmber
private val KondiEmerald = KondiBrandEmerald
private val DarkCardBg = DarkCardBgToken
private val DarkSurfaceAlt = DarkSurfaceAltToken
private val DarkCardBorder = DarkCardBorderToken

enum class DownloadSortOrder(val label: String, val icon: ImageVector) {
    NEWEST("En Yeni", Icons.Default.Schedule),
    OLDEST("En Eski", Icons.Default.History),
    SIZE_DESC("Boyut (Büyük)", Icons.Default.ArrowDownward),
    SIZE_ASC("Boyut (Küçük)", Icons.Default.ArrowUpward),
    NAME_AZ("İsim (A-Z)", Icons.Default.SortByAlpha)
}

enum class DownloadFilterType(val label: String) {
    ALL("Tümü"),
    VIDEO("Videolar"),
    AUDIO("Müzikler"),
    WATCHED("İzlenenler"),
    UNWATCHED("İzlenmeyenler")
}

data class DownloadWatchInfo(
    val positionMs: Long,
    val durationMs: Long,
    val progressFraction: Float,
    val isWatched: Boolean
)

private fun calculateWatchInfo(item: DownloadItem, watchHistoryList: List<WatchHistory>): DownloadWatchInfo? {
    val h = watchHistoryList.firstOrNull { r ->
        (r.videoUrl.isNotBlank() && (r.videoUrl == item.filePath || (item.filePath.isNotBlank() && r.videoUrl.endsWith(File(item.filePath).name)))) ||
        (r.title.isNotBlank() && (r.title.equals(item.title, ignoreCase = true) || item.title.contains(r.title, ignoreCase = true) || r.title.contains(item.title, ignoreCase = true)))
    } ?: return null

    if (h.durationMs <= 0L) return null
    val fraction = (h.positionMs.toFloat() / h.durationMs.toFloat()).coerceIn(0f, 1f)
    return DownloadWatchInfo(
        positionMs = h.positionMs,
        durationMs = h.durationMs,
        progressFraction = fraction,
        isWatched = fraction >= 0.90f
    )
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSeconds = ms / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    val hours = minutes / 60L
    val remainingMinutes = minutes % 60L
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, remainingMinutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", remainingMinutes, seconds)
    }
}

/**
 * Sıfırdan tasarlanmış modern, gelişmiş İndirilenler Ekranı
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedDownloadsScreen(
    onBack: () -> Unit,
    onPlayVideo: (path: String, title: String) -> Unit,
    initialTab: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val downloadManager = remember { VideoDownloadManager.getInstance(context) }
    var selectedTab by remember { mutableIntStateOf(initialTab) }
    var showStorageSheet by remember { mutableStateOf(false) }

    BackHandler {
        if (showStorageSheet) {
            showStorageSheet = false
        } else {
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "İndirilenler",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Geri",
                            tint = TextPrimary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        downloadManager.scanExistingDownloads()
                        Toast.makeText(context, "Klasörler tarandı ve güncellendi.", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Yenile",
                            tint = TextPrimary
                        )
                    }

                    IconButton(onClick = { showStorageSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.Storage,
                            contentDescription = "Depolama",
                            tint = TextSecondary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceBackground)
            )
        },
        containerColor = SurfaceBackground,
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            DownloadsTab(
                onPlay = { item -> onPlayVideo(item.filePath, item.title) },
                activeTab = selectedTab,
                onTabChange = { selectedTab = it },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    if (showStorageSheet) {
        ModalBottomSheet(
            onDismissRequest = { showStorageSheet = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            StorageTabContent(
                downloadManager = downloadManager,
                onClose = { showStorageSheet = false }
            )
        }
    }
}

/**
 * İndirilenler sekmesi (Tamamlananlar ve Kuyruk)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsTab(
    onItemClick: (() -> Unit)? = null,
    onPlay: ((DownloadItem) -> Unit)? = null,
    activeTab: Int = 0,
    onTabChange: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val viewModel: DownloadsViewModel = viewModel {
        DownloadsViewModel(VideoDownloadManager.getInstance(context.applicationContext))
    }

    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val watchHistoryList by KondiDatabase.getDatabase(context).watchHistoryDao().getAllHistory().collectAsStateWithLifecycle(emptyList())

    var currentTab by remember(activeTab) { mutableIntStateOf(activeTab) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf(DownloadFilterType.ALL) }
    var selectedSort by rememberSaveable { mutableStateOf(DownloadSortOrder.NEWEST) }
    var showSortMenu by remember { mutableStateOf(false) }

    var isSelectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }

    var itemToDelete by remember { mutableStateOf<DownloadItem?>(null) }
    var missingFileItem by remember { mutableStateOf<DownloadItem?>(null) }
    var inspectingItem by remember { mutableStateOf<DownloadItem?>(null) }
    var showSmartCleanerDialog by remember { mutableStateOf(false) }
    var seriesToDelete by remember { mutableStateOf<Pair<String, List<DownloadItem>>?>(null) }
    var showClearQueueDialog by remember { mutableStateOf(false) }

    var isGroupedBySeries by rememberSaveable { mutableStateOf(false) }
    var expandedSeries by remember { mutableStateOf<Set<String>>(emptySet()) }

    BackHandler(enabled = isSelectionMode || searchQuery.isNotBlank() || showSortMenu || showBatchDeleteDialog || itemToDelete != null || missingFileItem != null || inspectingItem != null || showSmartCleanerDialog || seriesToDelete != null || showClearQueueDialog) {
        when {
            showBatchDeleteDialog -> showBatchDeleteDialog = false
            itemToDelete != null -> itemToDelete = null
            missingFileItem != null -> missingFileItem = null
            inspectingItem != null -> inspectingItem = null
            showSmartCleanerDialog -> showSmartCleanerDialog = false
            seriesToDelete != null -> seriesToDelete = null
            showClearQueueDialog -> showClearQueueDialog = false
            showSortMenu -> showSortMenu = false
            isSelectionMode -> {
                isSelectionMode = false
                selectedIds = emptySet()
            }
            searchQuery.isNotBlank() -> {
                searchQuery = ""
            }
        }
    }

    val completedList = remember(downloads) {
        downloads.filter { it.status == "COMPLETED" }.sortedByDescending { it.createdAt }
    }
    val activeList = remember(downloads) {
        downloads.filter { it.status == "DOWNLOADING" || it.status == "PENDING" || it.status == "PAUSED" || it.status == "FAILED" }
            .sortedBy { it.queueOrder }
    }

    val audioCount = remember(completedList) {
        completedList.count { it.title.startsWith("[Müzik]") || it.filePath.endsWith(".mp3") || it.filePath.endsWith(".m4a") }
    }
    val videoCount = completedList.size - audioCount

    val watchedCompletedList = remember(completedList, watchHistoryList) {
        completedList.filter { calculateWatchInfo(it, watchHistoryList)?.isWatched == true }
    }
    val watchedCount = watchedCompletedList.size
    val unwatchedCount = completedList.size - watchedCount
    val watchedTotalBytes = remember(watchedCompletedList) {
        watchedCompletedList.sumOf { it.totalBytes.coerceAtLeast(0L) }
    }

    val filteredAndSortedCompleted = remember(completedList, searchQuery, selectedFilter, selectedSort, watchHistoryList) {
        var list = completedList

        if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim()
            list = list.filter { it.title.contains(q, ignoreCase = true) }
        }

        list = when (selectedFilter) {
            DownloadFilterType.ALL -> list
            DownloadFilterType.VIDEO -> list.filter { !(it.title.startsWith("[Müzik]") || it.filePath.endsWith(".mp3") || it.filePath.endsWith(".m4a")) }
            DownloadFilterType.AUDIO -> list.filter { it.title.startsWith("[Müzik]") || it.filePath.endsWith(".mp3") || it.filePath.endsWith(".m4a") }
            DownloadFilterType.WATCHED -> list.filter { item ->
                calculateWatchInfo(item, watchHistoryList)?.isWatched == true
            }
            DownloadFilterType.UNWATCHED -> list.filter { item ->
                calculateWatchInfo(item, watchHistoryList)?.isWatched != true
            }
        }

        when (selectedSort) {
            DownloadSortOrder.NEWEST -> list.sortedByDescending { it.createdAt }
            DownloadSortOrder.OLDEST -> list.sortedBy { it.createdAt }
            DownloadSortOrder.SIZE_DESC -> list.sortedByDescending { it.totalBytes }
            DownloadSortOrder.SIZE_ASC -> list.sortedBy { it.totalBytes }
            DownloadSortOrder.NAME_AZ -> list.sortedBy { it.title.lowercase(Locale("tr")) }
        }
    }

    val handlePlay: (DownloadItem, Boolean) -> Unit = { item, fromBeginning ->
        val resolved = resolvePlayablePath(context, item.filePath)
        if (resolved != null) {
            if (resolved != item.filePath) {
                scope.launch(Dispatchers.IO) {
                    try {
                        val db = KondiDatabase.getDatabase(context)
                        db.downloadDao().getDownloadById(item.id)?.let { d ->
                            db.downloadDao().updateDownload(d.copy(filePath = resolved))
                        }
                    } catch (_: Exception) {}
                }
            }
            if (fromBeginning) {
                scope.launch(Dispatchers.IO) {
                    try {
                        val db = KondiDatabase.getDatabase(context)
                        val h = db.watchHistoryDao().getHistoryItem(resolved) ?: db.watchHistoryDao().getHistoryItem(item.filePath)
                        if (h != null) {
                            db.watchHistoryDao().insertHistory(h.copy(positionMs = 0L))
                        }
                    } catch (_: Exception) {}
                }
            }
            onPlay?.invoke(item.copy(filePath = resolved))
        } else {
            missingFileItem = item
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Depolama Doluluk Çubuğu (Kondi vs Diğer vs Boş)
        StorageIndicatorCard(completedList = completedList)

        // İki Sade Sekme (Tamamlananlar / Kuyruk)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModernTabPill(
                title = "Tamamlananlar",
                count = completedList.size,
                isSelected = currentTab == 0,
                accentColor = KondiEmerald,
                modifier = Modifier.weight(1f),
                onClick = {
                    currentTab = 0
                    onTabChange?.invoke(0)
                }
            )

            ModernTabPill(
                title = "Kuyruk & İndirilenler",
                count = activeList.size,
                isSelected = currentTab == 1,
                accentColor = KondiRed,
                modifier = Modifier.weight(1f),
                onClick = {
                    currentTab = 1
                    onTabChange?.invoke(1)
                }
            )
        }

        HorizontalDivider(color = DarkCardBorder.copy(alpha = 0.5f), thickness = 0.8.dp)

        // İçerik Bölümü
        if (currentTab == 0) {
            // --- 1. TAMAMLANANLAR LİSTESİ ---
            if (completedList.isNotEmpty()) {
                // Seçim Modu Çubuğu (Aktifken Arama Çubuğu Yerine Görünür)
                if (isSelectionMode) {
                    val totalSelectedSize = remember(selectedIds, filteredAndSortedCompleted) {
                        filteredAndSortedCompleted.filter { it.id in selectedIds }.sumOf { it.totalBytes.coerceAtLeast(0L) }
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = DarkSurfaceAlt,
                        border = BorderStroke(1.dp, KondiRed.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        isSelectionMode = false
                                        selectedIds = emptySet()
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "İptal", tint = TextPrimary, modifier = Modifier.size(18.dp))
                                }
                                Column {
                                    Text(
                                        text = "${selectedIds.size} dosya seçildi",
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    if (totalSelectedSize > 0) {
                                        Text(
                                            text = formatBytes(totalSelectedSize),
                                            color = TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                TextButton(
                                    onClick = {
                                        selectedIds = if (selectedIds.size == filteredAndSortedCompleted.size) {
                                            emptySet()
                                        } else {
                                            filteredAndSortedCompleted.map { it.id }.toSet()
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (selectedIds.size == filteredAndSortedCompleted.size) "Kaldır" else "Tümünü Seç",
                                        fontSize = 11.sp,
                                        color = KondiEmerald,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                if (selectedIds.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            val itemsToShare = filteredAndSortedCompleted.filter { it.id in selectedIds }
                                            shareMultipleDownloadedFiles(context, itemsToShare)
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = "Paylaş", tint = TextPrimary, modifier = Modifier.size(18.dp))
                                    }

                                    IconButton(
                                        onClick = { showBatchDeleteDialog = true },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Sil", tint = Color(0xFFEF4444), modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Normal Arama Kutusu
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        placeholder = {
                            Text(
                                text = "İndirilenlerde ara...",
                                color = TextSecondary.copy(alpha = 0.6f),
                                fontSize = 13.sp
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Temizle",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = DarkSurfaceAlt,
                            unfocusedContainerColor = DarkSurfaceAlt,
                            focusedBorderColor = KondiEmerald,
                            unfocusedBorderColor = DarkCardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )

                    // Filtreleme Çipleri (Tümü, Videolar, Müzikler, İzlenenler, İzlenmeyenler)
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(DownloadFilterType.values()) { filter ->
                            val count = when (filter) {
                                DownloadFilterType.ALL -> completedList.size
                                DownloadFilterType.VIDEO -> videoCount
                                DownloadFilterType.AUDIO -> audioCount
                                DownloadFilterType.WATCHED -> watchedCount
                                DownloadFilterType.UNWATCHED -> unwatchedCount
                            }
                            val isSelected = selectedFilter == filter
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = if (isSelected) KondiEmerald.copy(alpha = 0.2f) else DarkSurfaceAlt,
                                border = BorderStroke(1.dp, if (isSelected) KondiEmerald else DarkCardBorder),
                                modifier = Modifier.clickable { selectedFilter = filter }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = filter.label,
                                        color = if (isSelected) KondiEmerald else TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (isSelected) KondiEmerald else DarkCardBorder)
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = count.toString(),
                                            color = if (isSelected) Color.White else TextSecondary,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Kontrol ve Sıralama Satırı
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${filteredAndSortedCompleted.size} dosya",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Çoklu Seçim Butonu
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = DarkCardBg,
                                border = BorderStroke(1.dp, DarkCardBorder),
                                modifier = Modifier.clickable {
                                    isSelectionMode = true
                                    selectedIds = emptySet()
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Default.Checklist, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(14.dp))
                                    Text("Seç", fontSize = 11.sp, color = TextSecondary, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            // Sıralama Dropdown Menüsü
                            Box {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = DarkCardBg,
                                    border = BorderStroke(1.dp, DarkCardBorder),
                                    modifier = Modifier.clickable { showSortMenu = true }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(selectedSort.icon, contentDescription = null, tint = KondiEmerald, modifier = Modifier.size(13.dp))
                                        Text(selectedSort.label, fontSize = 11.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }

                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    modifier = Modifier.background(DarkSurfaceAlt)
                                ) {
                                    DownloadSortOrder.values().forEach { sortOrder ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = sortOrder.label,
                                                    fontSize = 12.sp,
                                                    color = if (selectedSort == sortOrder) KondiEmerald else TextPrimary,
                                                    fontWeight = if (selectedSort == sortOrder) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = sortOrder.icon,
                                                    contentDescription = null,
                                                    tint = if (selectedSort == sortOrder) KondiEmerald else TextSecondary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            onClick = {
                                                selectedSort = sortOrder
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            // Görünüm Modu: Liste vs Seriler
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (!isGroupedBySeries) KondiEmerald.copy(alpha = 0.2f) else DarkCardBg,
                                border = BorderStroke(1.dp, if (!isGroupedBySeries) KondiEmerald else DarkCardBorder),
                                modifier = Modifier.clickable { isGroupedBySeries = false }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Default.List, contentDescription = null, tint = if (!isGroupedBySeries) KondiEmerald else TextSecondary, modifier = Modifier.size(14.dp))
                                    Text("Liste", fontSize = 11.sp, color = if (!isGroupedBySeries) TextPrimary else TextSecondary, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isGroupedBySeries) KondiEmerald.copy(alpha = 0.2f) else DarkCardBg,
                                border = BorderStroke(1.dp, if (isGroupedBySeries) KondiEmerald else DarkCardBorder),
                                modifier = Modifier.clickable { isGroupedBySeries = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Default.Folder, contentDescription = null, tint = if (isGroupedBySeries) KondiEmerald else TextSecondary, modifier = Modifier.size(14.dp))
                                    Text("Seriler", fontSize = 11.sp, color = if (isGroupedBySeries) TextPrimary else TextSecondary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    // Akıllı Temizleyici Bildirimi (İzlenmiş Bölüm Varsa Görünür)
                    if (watchedCompletedList.isNotEmpty() && selectedFilter != DownloadFilterType.UNWATCHED) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                .clickable { showSmartCleanerDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            color = KondiEmerald.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, KondiEmerald.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(KondiEmerald.copy(alpha = 0.2f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.CleaningServices, contentDescription = null, tint = KondiEmerald, modifier = Modifier.size(16.dp))
                                    }
                                    Column {
                                        Text(
                                            text = "Akıllı Depolama Temizleyici",
                                            color = TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                        Text(
                                            text = "${watchedCompletedList.size} izlenmiş bölüm (${formatBytes(watchedTotalBytes)}) yer kaplıyor",
                                            color = TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = KondiEmerald,
                                    modifier = Modifier.clickable { showSmartCleanerDialog = true }
                                ) {
                                    Text(
                                        text = "Yer Aç",
                                        color = Color.Black,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (filteredAndSortedCompleted.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                imageVector = Icons.Default.DownloadDone,
                                contentDescription = null,
                                tint = KondiEmerald.copy(alpha = 0.7f),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Text(
                            text = if (searchQuery.isNotBlank() || selectedFilter != DownloadFilterType.ALL) "Aramaya veya filtreye uygun dosya bulunamadı" else "Henüz indirilmiş dosya yok",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = TextPrimary
                        )
                        Text(
                            text = "İndirdiğiniz videolar ve müzikler burada listelenir.",
                            fontSize = 12.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (isGroupedBySeries) {
                // --- SERİLERE GÖRE GRUPLANMIŞ GÖRÜNÜM ---
                val seriesGroups = remember(filteredAndSortedCompleted) {
                    filteredAndSortedCompleted.groupBy { extractSeriesName(it.title) }
                        .toList()
                        .sortedByDescending { it.second.size }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    seriesGroups.forEach { (seriesName, items) ->
                        if (items.size > 1) {
                            val isExpanded = expandedSeries.contains(seriesName)
                            val watchedInSeries = items.count { calculateWatchInfo(it, watchHistoryList)?.isWatched == true }
                            val nextToPlay = items.firstOrNull { calculateWatchInfo(it, watchHistoryList)?.isWatched != true } ?: items.firstOrNull()

                            item(key = "series_$seriesName") {
                                SeriesFolderCard(
                                    seriesName = seriesName,
                                    items = items,
                                    watchedCount = watchedInSeries,
                                    isExpanded = isExpanded,
                                    onToggleExpand = {
                                        expandedSeries = if (isExpanded) expandedSeries - seriesName else expandedSeries + seriesName
                                    },
                                    onPlayNext = {
                                        nextToPlay?.let { handlePlay(it, false) }
                                    },
                                    onDeleteAll = {
                                        seriesToDelete = seriesName to items
                                    },
                                    onDeleteWatched = {
                                        val watched = items.filter { calculateWatchInfo(it, watchHistoryList)?.isWatched == true }
                                        if (watched.isNotEmpty()) {
                                            seriesToDelete = "$seriesName (İzlenenler)" to watched
                                        }
                                    }
                                )
                            }
                            if (isExpanded) {
                                items(items, key = { it.id }) { item ->
                                    val watchInfo = calculateWatchInfo(item, watchHistoryList)
                                    Box(modifier = Modifier.padding(start = 14.dp)) {
                                        CompletedDownloadCard(
                                            item = item,
                                            watchInfo = watchInfo,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = selectedIds.contains(item.id),
                                            onToggleSelect = {
                                                selectedIds = if (selectedIds.contains(item.id)) selectedIds - item.id else selectedIds + item.id
                                            },
                                            onPlay = { handlePlay(item, false) },
                                            onResume = { handlePlay(item, false) },
                                            onRestart = { handlePlay(item, true) },
                                            onExternalPlay = {
                                                scope.launch {
                                                    val resolved = resolvePlayablePath(context, item.filePath) ?: item.filePath
                                                    ExternalPlayerHelper.launchPlayer(context, resolved, item.title, "LOCAL")
                                                }
                                            },
                                            onInspect = { inspectingItem = item },
                                            onShare = {
                                                shareDownloadedFile(context, item.filePath, item.title)
                                            },
                                            onDelete = {
                                                itemToDelete = item
                                            }
                                        )
                                    }
                                }
                            }
                        } else {
                            val singleItem = items.first()
                            val watchInfo = calculateWatchInfo(singleItem, watchHistoryList)
                            item(key = singleItem.id) {
                                CompletedDownloadCard(
                                    item = singleItem,
                                    watchInfo = watchInfo,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = selectedIds.contains(singleItem.id),
                                    onToggleSelect = {
                                        selectedIds = if (selectedIds.contains(singleItem.id)) selectedIds - singleItem.id else selectedIds + singleItem.id
                                    },
                                    onPlay = { handlePlay(singleItem, false) },
                                    onResume = { handlePlay(singleItem, false) },
                                    onRestart = { handlePlay(singleItem, true) },
                                    onExternalPlay = {
                                        scope.launch {
                                            val resolved = resolvePlayablePath(context, singleItem.filePath) ?: singleItem.filePath
                                            ExternalPlayerHelper.launchPlayer(context, resolved, singleItem.title, "LOCAL")
                                        }
                                    },
                                    onInspect = { inspectingItem = singleItem },
                                    onShare = {
                                        shareDownloadedFile(context, singleItem.filePath, singleItem.title)
                                    },
                                    onDelete = {
                                        itemToDelete = singleItem
                                    }
                                )
                            }
                        }
                    }
                }
            } else {
                // --- DÜZ LİSTE GÖRÜNÜMÜ ---
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredAndSortedCompleted, key = { it.id }) { item ->
                        val watchInfo = calculateWatchInfo(item, watchHistoryList)

                        if (!isSelectionMode) {
                            val dismissState = rememberSwipeToDismissBoxState(
                                confirmValueChange = { value ->
                                    if (value == SwipeToDismissBoxValue.EndToStart) {
                                        itemToDelete = item
                                        false
                                    } else false
                                }
                            )

                            SwipeToDismissBox(
                                state = dismissState,
                                enableDismissFromStartToEnd = false,
                                backgroundContent = {
                                    val isSwiping = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (isSwiping) KondiRed else Color.Transparent)
                                            .padding(horizontal = 20.dp),
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        if (isSwiping) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text("Sil", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                                Icon(Icons.Default.Delete, contentDescription = "Sil", tint = Color.White, modifier = Modifier.size(20.dp))
                                            }
                                        }
                                    }
                                }
                            ) {
                                CompletedDownloadCard(
                                    item = item,
                                    watchInfo = watchInfo,
                                    isSelectionMode = false,
                                    isSelected = false,
                                    onToggleSelect = {
                                        isSelectionMode = true
                                        selectedIds = setOf(item.id)
                                    },
                                    onPlay = { handlePlay(item, false) },
                                    onResume = { handlePlay(item, false) },
                                    onRestart = { handlePlay(item, true) },
                                    onExternalPlay = {
                                        scope.launch {
                                            val resolved = resolvePlayablePath(context, item.filePath) ?: item.filePath
                                            ExternalPlayerHelper.launchPlayer(context, resolved, item.title, "LOCAL")
                                        }
                                    },
                                    onInspect = { inspectingItem = item },
                                    onShare = {
                                        shareDownloadedFile(context, item.filePath, item.title)
                                    },
                                    onDelete = {
                                        itemToDelete = item
                                    }
                                )
                            }
                        } else {
                            CompletedDownloadCard(
                                item = item,
                                watchInfo = watchInfo,
                                isSelectionMode = true,
                                isSelected = selectedIds.contains(item.id),
                                onToggleSelect = {
                                    selectedIds = if (selectedIds.contains(item.id)) selectedIds - item.id else selectedIds + item.id
                                },
                                onPlay = {
                                    selectedIds = if (selectedIds.contains(item.id)) selectedIds - item.id else selectedIds + item.id
                                },
                                onResume = null,
                                onRestart = null,
                                onExternalPlay = {},
                                onInspect = { inspectingItem = item },
                                onShare = {
                                    shareDownloadedFile(context, item.filePath, item.title)
                                },
                                onDelete = {
                                    itemToDelete = item
                                }
                            )
                        }
                    }
                }
            }
        } else {
            // --- 2. KUYRUK & İNDİRİLİYOR LİSTESİ ---
            val totalSpeed = remember(activeList) { activeList.sumOf { it.speedBytesPerSec } }
            val downloadingCount = remember(activeList) { activeList.count { it.status == "DOWNLOADING" } }
            val pendingCount = remember(activeList) { activeList.count { it.status == "PENDING" } }

            if (activeList.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCardBg),
                    border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(if (totalSpeed > 0) KondiRed.copy(alpha = 0.15f) else DarkSurfaceAlt),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bolt,
                                    contentDescription = null,
                                    tint = if (totalSpeed > 0) KondiRed else TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            Column {
                                Text(
                                    text = if (totalSpeed > 0) "⚡ ${formatSpeed(totalSpeed)}" else "Kuyruk Aktif",
                                    color = if (totalSpeed > 0) KondiRed else TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = "$downloadingCount İndiriliyor • $pendingCount Sırada",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = DarkSurfaceAlt,
                                border = BorderStroke(1.dp, DarkCardBorder),
                                modifier = Modifier.clickable { viewModel.pauseAllDownloads() }
                            ) {
                                Text("Durdur", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = KondiRed.copy(alpha = 0.15f),
                                border = BorderStroke(1.dp, KondiRed.copy(alpha = 0.5f)),
                                modifier = Modifier.clickable { viewModel.resumeAllDownloads() }
                            ) {
                                Text("Başlat", color = KondiRed, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFFEF4444).copy(alpha = 0.15f),
                                border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
                                modifier = Modifier.clickable { showClearQueueDialog = true }
                            ) {
                                Icon(Icons.Default.DeleteSweep, contentDescription = "Kuyruğu Temizle", tint = Color(0xFFEF4444), modifier = Modifier.padding(5.dp).size(15.dp))
                            }
                        }
                    }
                }
            }

            if (activeList.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                imageVector = Icons.Default.CheckCircleOutline,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Text(
                            text = "Kuyrukta bekleyen indirme yok",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = TextPrimary
                        )
                        Text(
                            text = "İndirme başlattığınızda durumunu buradan takip edebilir ve önceliklendirebilirsiniz.",
                            fontSize = 12.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(activeList, key = { it.id }) { item ->
                        val index = activeList.indexOf(item)
                        ActiveDownloadCard(
                            item = item,
                            queueIndex = index,
                            onMoveUp = if (index > 0) { { viewModel.moveQueueItemUp(item.id) } } else null,
                            onPrioritize = { viewModel.prioritizeDownload(item.id) },
                            onPause = { viewModel.pauseDownload(item.id) },
                            onResume = { viewModel.resumeDownload(item.id) },
                            onRetry = { viewModel.retryDownload(item.id) },
                            onCancel = { itemToDelete = item }
                        )
                    }
                }
            }
        }
    }

    // Tekli Silme / İptal Onay Diyaloğu
    if (itemToDelete != null) {
        val target = itemToDelete!!
        val isCompleted = target.status == "COMPLETED"
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = if (isCompleted) "Dosyayı Sil" else "İndirmeyi İptal Et",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = if (isCompleted) {
                        "\"${target.title}\" dosyasını cihazınızdan silmek istediğinize emin misiniz?"
                    } else {
                        "\"${target.title}\" indirmesini iptal etmek istediğinize emin misiniz?"
                    },
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteDownload(target.id)
                        itemToDelete = null
                        Toast.makeText(context, if (isCompleted) "Dosya silindi" else "İndirme iptal edildi", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(if (isCompleted) "Sil" else "İptal Et", color = Color.White, fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToDelete = null }) {
                    Text("Vazgeç", color = TextSecondary, fontSize = 12.sp)
                }
            }
        )
    }

    // Toplu Silme Onay Diyaloğu
    if (showBatchDeleteDialog) {
        val count = selectedIds.size
        val totalBytesToDelete = filteredAndSortedCompleted.filter { it.id in selectedIds }.sumOf { it.totalBytes.coerceAtLeast(0L) }
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "Toplu Silme",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "Seçilen $count dosyayı cihazınızdan kalıcı olarak silmek istiyor musunuz?\n\nToplam silinecek alan: ${formatBytes(totalBytesToDelete)}",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteDownloads(selectedIds)
                        showBatchDeleteDialog = false
                        isSelectionMode = false
                        selectedIds = emptySet()
                        Toast.makeText(context, "$count dosya silindi.", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("$count Dosyayı Sil", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteDialog = false }) {
                    Text("Vazgeç", color = TextSecondary, fontSize = 12.sp)
                }
            }
        )
    }

    // Dizi Grubu Silme Diyaloğu
    if (seriesToDelete != null) {
        val (sName, sItems) = seriesToDelete!!
        val sTotalBytes = sItems.sumOf { it.totalBytes.coerceAtLeast(0L) }
        AlertDialog(
            onDismissRequest = { seriesToDelete = null },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "Seri Dosyalarını Sil",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "\"$sName\" grubundaki ${sItems.size} bölümü silmek istiyor musunuz?\n\nKazanılacak alan: ${formatBytes(sTotalBytes)}",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteDownloads(sItems.map { it.id })
                        seriesToDelete = null
                        Toast.makeText(context, "${sItems.size} bölüm silindi", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Tümünü Sil", color = Color.White, fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { seriesToDelete = null }) {
                    Text("Vazgeç", color = TextSecondary, fontSize = 12.sp)
                }
            }
        )
    }

    // Akıllı Depolama Temizleyici Diyaloğu
    if (showSmartCleanerDialog) {
        var cleanerSelectedIds by remember { mutableStateOf(watchedCompletedList.map { it.id }.toSet()) }
        val cleanerSelectedBytes = remember(cleanerSelectedIds, watchedCompletedList) {
            watchedCompletedList.filter { it.id in cleanerSelectedIds }.sumOf { it.totalBytes.coerceAtLeast(0L) }
        }

        AlertDialog(
            onDismissRequest = { showSmartCleanerDialog = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(18.dp),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, tint = KondiEmerald, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Akıllı Temizleyici",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Aşağıdaki ${watchedCompletedList.size} bölüm tamamen izlenmiş olarak işaretlendi. Cihazınızda yer açmak için bunları silebilirsiniz:",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(watchedCompletedList, key = { it.id }) { item ->
                            val isChecked = cleanerSelectedIds.contains(item.id)
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = DarkSurfaceAlt,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        cleanerSelectedIds = if (isChecked) cleanerSelectedIds - item.id else cleanerSelectedIds + item.id
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            cleanerSelectedIds = if (checked) cleanerSelectedIds + item.id else cleanerSelectedIds - item.id
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = KondiEmerald,
                                            checkmarkColor = Color.White
                                        ),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, color = TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(formatBytes(item.totalBytes), color = TextSecondary, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = cleanerSelectedIds
                        viewModel.deleteDownloads(toDelete)
                        showSmartCleanerDialog = false
                        Toast.makeText(context, "${toDelete.size} bölüm silindi (${formatBytes(cleanerSelectedBytes)} alan açıldı)", Toast.LENGTH_SHORT).show()
                    },
                    enabled = cleanerSelectedIds.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = KondiEmerald),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("${formatBytes(cleanerSelectedBytes)} Yer Aç", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSmartCleanerDialog = false }) {
                    Text("Kapat", color = TextSecondary, fontSize = 12.sp)
                }
            }
        )
    }

    // Dosya Bilgisi İnceleme Diyaloğu (Inspector)
    if (inspectingItem != null) {
        val target = inspectingItem!!
        val watchInfo = calculateWatchInfo(target, watchHistoryList)
        val resolved = resolvePlayablePath(context, target.filePath) ?: target.filePath
        val fileDate = remember(target.createdAt) {
            try {
                SimpleDateFormat("dd MMMM yyyy, HH:mm", Locale("tr")).format(Date(target.createdAt))
            } catch (_: Exception) { "-" }
        }

        AlertDialog(
            onDismissRequest = { inspectingItem = null },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(18.dp),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = KondiEmerald, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Dosya Bilgisi",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)

                    HorizontalDivider(color = DarkCardBorder, thickness = 0.5.dp)

                    InfoRow(label = "Boyut:", value = "${formatBytes(target.totalBytes)} (${target.totalBytes} B)")
                    InfoRow(label = "Kayıt Tarihi:", value = fileDate)
                    InfoRow(label = "Kaynak:", value = target.source.uppercase())

                    if (watchInfo != null) {
                        val statusText = if (watchInfo.isWatched) "Tamamen İzlendi ✓" else "%${(watchInfo.progressFraction * 100).toInt()} (${formatDuration(watchInfo.positionMs)} / ${formatDuration(watchInfo.durationMs)})"
                        InfoRow(label = "İzleme Durumu:", value = statusText)
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Dosya Konumu:", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = DarkSurfaceAlt,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = resolved,
                                color = TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clip = ClipData.newPlainText("Dosya Yolu", resolved)
                                    clipboard.setPrimaryClip(clip)
                                    Toast.makeText(context, "Dosya yolu kopyalandı", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Kopyala", tint = KondiEmerald, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val playTarget = target
                        inspectingItem = null
                        handlePlay(playTarget, false)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = KondiEmerald),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Oynat", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectingItem = null }) {
                    Text("Kapat", color = TextSecondary, fontSize = 12.sp)
                }
            }
        )
    }

    // Eksik / Bulunamayan Dosya Diyaloğu
    if (missingFileItem != null) {
        val target = missingFileItem!!
        AlertDialog(
            onDismissRequest = { missingFileItem = null },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "Dosya Bulunamadı",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "\"${target.title}\" dosyası cihazınızda bulunamadı (silinmiş veya başka bir konuma taşınmış olabilir).\n\nBu geçersiz kaydı indirme listesinden kaldırmak ister misiniz?",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteDownload(target.id)
                        missingFileItem = null
                        Toast.makeText(context, "Kayıt listeden silindi", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Listeden Sil", color = Color.White, fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { missingFileItem = null }) {
                    Text("Kapat", color = TextSecondary, fontSize = 12.sp)
                }
            }
        )
    }

    // Kuyruk Temizleme Onay Diyaloğu
    if (showClearQueueDialog) {
        AlertDialog(
            onDismissRequest = { showClearQueueDialog = false },
            containerColor = DarkCardBg,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "Kuyruğu Temizle",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "Kuyruktaki tüm aktif, bekleyen ve durdurulmuş indirmeler tamamen silinecektir. Devam edilsin mi?",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearQueue()
                        showClearQueueDialog = false
                        Toast.makeText(context, "İndirme kuyruğu temizlendi", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Tümünü Temizle", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearQueueDialog = false }) {
                    Text("Vazgeç", color = TextSecondary, fontSize = 12.sp)
                }
            }
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = TextSecondary, fontSize = 11.sp)
        Text(text = value, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SeriesFolderCard(
    seriesName: String,
    items: List<DownloadItem>,
    watchedCount: Int,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onPlayNext: () -> Unit,
    onDeleteAll: () -> Unit,
    onDeleteWatched: () -> Unit
) {
    val totalBytes = items.sumOf { it.totalBytes }
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggleExpand),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(1.dp, if (isExpanded) KondiEmerald.copy(alpha = 0.6f) else DarkCardBorder.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 46.dp, height = 46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(KondiEmerald.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = KondiEmerald,
                    modifier = Modifier.size(24.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = seriesName,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = KondiEmerald.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = "${items.size} Bölüm",
                            color = KondiEmerald,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }

                    if (watchedCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = DarkSurfaceAlt
                        ) {
                            Text(
                                text = "$watchedCount/${items.size} İzlendi",
                                color = TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }

                    if (totalBytes > 0) {
                        Text(
                            text = formatBytes(totalBytes),
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Hızlı Sıradaki Bölümü Oynat Butonu
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = KondiEmerald.copy(alpha = 0.15f),
                border = BorderStroke(1.dp, KondiEmerald.copy(alpha = 0.4f)),
                modifier = Modifier.clickable { onPlayNext() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = KondiEmerald, modifier = Modifier.size(13.dp))
                    Text("Sıradaki ▶", color = KondiEmerald, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Klasör Menüsü
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Menü", tint = TextSecondary, modifier = Modifier.size(18.dp))
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(DarkSurfaceAlt)
                ) {
                    DropdownMenuItem(
                        text = { Text("Tüm Bölümleri Sil (${items.size})", fontSize = 12.sp, color = Color(0xFFEF4444)) },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp)) },
                        onClick = {
                            menuExpanded = false
                            onDeleteAll()
                        }
                    )
                    if (watchedCount > 0) {
                        DropdownMenuItem(
                            text = { Text("İzlenen Bölümleri Sil ($watchedCount)", fontSize = 12.sp, color = KondiAmber) },
                            leadingIcon = { Icon(Icons.Default.CleaningServices, contentDescription = null, tint = KondiAmber, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                menuExpanded = false
                                onDeleteWatched()
                            }
                        )
                    }
                }
            }

            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (isExpanded) "Kapat" else "Aç",
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * Modern sade sekme butonu (Pill)
 */
@Composable
private fun ModernTabPill(
    title: String,
    count: Int,
    isSelected: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) DarkSurfaceAlt else DarkCardBg
        ),
        border = BorderStroke(
            1.dp,
            if (isSelected) accentColor.copy(alpha = 0.6f) else DarkCardBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                color = if (isSelected) TextPrimary else TextSecondary,
                fontSize = 12.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
            )
            if (count > 0) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelected) accentColor else DarkCardBorder)
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = count.toString(),
                        color = if (isSelected) Color.White else TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Tamamlanan indirme kartı
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompletedDownloadCard(
    item: DownloadItem,
    watchInfo: DownloadWatchInfo?,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onPlay: () -> Unit,
    onResume: (() -> Unit)? = null,
    onRestart: (() -> Unit)? = null,
    onExternalPlay: () -> Unit,
    onInspect: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }
    val isAudio = item.title.startsWith("[Müzik]") || item.filePath.endsWith(".mp3") || item.filePath.endsWith(".m4a")

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = {
                    if (isSelectionMode) onToggleSelect() else onPlay()
                },
                onLongClick = {
                    onToggleSelect()
                }
            ),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = if (isSelected) KondiEmerald.copy(alpha = 0.08f) else DarkCardBg),
        border = BorderStroke(1.dp, if (isSelected) KondiEmerald else DarkCardBorder.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Seçim Modu Checkbox
            AnimatedVisibility(visible = isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = KondiEmerald,
                        uncheckedColor = TextSecondary,
                        checkmarkColor = Color.White
                    ),
                    modifier = Modifier.size(24.dp)
                )
            }

            // Video Küçük Resim Önizlemesi veya Müzik İkonu
            var thumbnailBitmap by remember(item.filePath) { mutableStateOf<android.graphics.Bitmap?>(null) }
            LaunchedEffect(item.filePath) {
                if (!isAudio) {
                    withContext(Dispatchers.IO) {
                        try {
                            val resolved = resolvePlayablePath(context, item.filePath) ?: item.filePath
                            if (resolved.startsWith("content://")) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    thumbnailBitmap = context.contentResolver.loadThumbnail(
                                        Uri.parse(resolved),
                                        android.util.Size(180, 120),
                                        null
                                    )
                                }
                            } else {
                                val f = File(resolved)
                                if (f.exists()) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        thumbnailBitmap = ThumbnailUtils.createVideoThumbnail(
                                            f, android.util.Size(180, 120), null
                                        )
                                    }
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(width = 68.dp, height = 46.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isAudio) KondiAmber.copy(alpha = 0.15f) else KondiEmerald.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                if (thumbnailBitmap != null) {
                    Image(
                        bitmap = thumbnailBitmap!!.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.25f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Icon(
                        imageVector = if (isAudio) Icons.Default.MusicNote else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (isAudio) KondiAmber else KondiEmerald,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Başlık & Detaylar & İzleme İlerlemesi
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                // İzleme Durumu Çubuğu
                if (watchInfo != null && !watchInfo.isWatched && watchInfo.progressFraction > 0.05f) {
                    Spacer(modifier = Modifier.height(3.dp))
                    LinearProgressIndicator(
                        progress = { watchInfo.progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = KondiRed,
                        trackColor = DarkSurfaceAlt
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "%${(watchInfo.progressFraction * 100).toInt()} izlendi • Kalan: ${formatDuration(watchInfo.durationMs - watchInfo.positionMs)}",
                        color = KondiRed.copy(alpha = 0.9f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (item.totalBytes > 0) {
                        Text(
                            text = formatBytes(item.totalBytes),
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (watchInfo?.isWatched == true) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = KondiEmerald.copy(alpha = 0.15f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = KondiEmerald, modifier = Modifier.size(10.dp))
                                Text("İzlendi", color = KondiEmerald, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (item.source.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(DarkSurfaceAlt)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = item.source.uppercase(),
                                color = TextSecondary.copy(alpha = 0.8f),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Oynat Butonu (Seçim Modunda Gizlenir)
            if (!isSelectionMode) {
                IconButton(
                    onClick = onPlay,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(KondiEmerald.copy(alpha = 0.12f))
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircle,
                        contentDescription = "Oynat",
                        tint = KondiEmerald,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Seçenekler Menüsü
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Seçenekler",
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(DarkSurfaceAlt)
                ) {
                    if (watchInfo != null && !watchInfo.isWatched && watchInfo.progressFraction > 0.05f) {
                        DropdownMenuItem(
                            text = { Text("Kaldığın Yerden Devam Et (${formatDuration(watchInfo.positionMs)})", fontSize = 12.sp, color = KondiEmerald, fontWeight = FontWeight.Bold) },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = KondiEmerald, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                menuExpanded = false
                                onResume?.invoke() ?: onPlay()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Baştan Başlat", fontSize = 12.sp, color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.Replay, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                menuExpanded = false
                                onRestart?.invoke() ?: onPlay()
                            }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("Kondi ile Oynat", fontSize = 12.sp, color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = KondiEmerald, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                menuExpanded = false
                                onPlay()
                            }
                        )
                    }

                    DropdownMenuItem(
                        text = { Text("Sistem Oynatıcısı ile Aç", fontSize = 12.sp, color = TextPrimary) },
                        leadingIcon = { Icon(Icons.Default.Launch, contentDescription = null, tint = PrimaryLight, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            menuExpanded = false
                            onExternalPlay()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Dosya Bilgisi", fontSize = 12.sp, color = TextPrimary) },
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            menuExpanded = false
                            onInspect()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Paylaş", fontSize = 12.sp, color = TextPrimary) },
                        leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            menuExpanded = false
                            onShare()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Sil", fontSize = 12.sp, color = Color(0xFFEF4444)) },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp)) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

/**
 * Aktif / Kuyruktaki indirme kartı
 */
@Composable
private fun ActiveDownloadCard(
    item: DownloadItem,
    queueIndex: Int,
    onMoveUp: (() -> Unit)? = null,
    onPrioritize: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    val isDownloading = item.status == "DOWNLOADING"
    val isPaused = item.status == "PAUSED"
    val isFailed = item.status == "FAILED"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(
            1.dp,
            if (isFailed) Color(0xFFEF4444).copy(alpha = 0.5f) else DarkCardBorder
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Başlık & Sıra Numarası & İptal Butonu
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = DarkSurfaceAlt
                    ) {
                        Text(
                            text = "#${queueIndex + 1}",
                            color = KondiRed,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }

                    Text(
                        text = item.title,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (onMoveUp != null) {
                        IconButton(
                            onClick = onMoveUp,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = "Yukarı Taşı",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "İptal",
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // İlerleme Çubuğu (Akıcı Animasyonlu)
            val animatedProgress by androidx.compose.animation.core.animateFloatAsState(
                targetValue = (item.progress / 100f).coerceIn(0f, 1f),
                animationSpec = androidx.compose.animation.core.tween(350),
                label = "dl_progress"
            )
            LinearProgressIndicator(
                progress = { animatedProgress },
                color = if (isPaused) KondiAmber else if (isFailed) Color(0xFFEF4444) else KondiRed,
                trackColor = DarkSurfaceAlt,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )

            // Durum, Yüzde, Hız ve Eylemler
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "%${item.progress}",
                            color = if (isPaused) KondiAmber else KondiRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = "•",
                            color = TextSecondary,
                            fontSize = 10.sp
                        )

                        Text(
                            text = when (item.status) {
                                "DOWNLOADING" -> {
                                    val speed = if (item.speedBytesPerSec > 0) formatSpeed(item.speedBytesPerSec) else "İndiriliyor..."
                                    val eta = if (item.etaSeconds > 0) {
                                        val min = item.etaSeconds / 60
                                        val sec = item.etaSeconds % 60
                                        if (min > 0) " • ${min}dk ${sec}sn" else " • ${sec}sn"
                                    } else ""
                                    speed + eta
                                }
                                "PAUSED" -> "Duraklatıldı"
                                "PENDING" -> {
                                    if (item.errorMessage == "Wi-Fi bekleniyor" || item.errorMessage == "WiFi gerekli") {
                                        "Wi-Fi Bekleniyor"
                                    } else {
                                        "Kuyrukta Bekliyor"
                                    }
                                }
                                "FAILED" -> item.errorMessage?.ifBlank { null } ?: "Hata Oluştu"
                                else -> item.status
                            },
                            color = if (isFailed) Color(0xFFEF4444) else TextSecondary,
                            fontSize = 11.sp
                        )
                    }

                    if (item.totalBytes > 0) {
                        Text(
                            text = "${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)}",
                            color = TextSecondary.copy(alpha = 0.7f),
                            fontSize = 10.sp
                        )
                    }
                }

                // Hızlı Butonlar
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isFailed) {
                        IconButton(
                            onClick = onRetry,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEF4444).copy(alpha = 0.15f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Tekrar Dene",
                                tint = Color(0xFFEF4444),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else if (isDownloading) {
                        IconButton(
                            onClick = onPause,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(KondiAmber.copy(alpha = 0.15f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Pause,
                                contentDescription = "Duraklat",
                                tint = KondiAmber,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else if (isPaused || item.status == "PENDING") {
                        IconButton(
                            onClick = onResume,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(KondiRed.copy(alpha = 0.15f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Başlat",
                                tint = KondiRed,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Depolama Yönetimi İçeriği
 */
@Composable
fun StorageTabContent(
    downloadManager: VideoDownloadManager,
    onClose: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var cleanStatus by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Depolama & Önbellek",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
            IconButton(onClick = onClose) {
                Icon(imageVector = Icons.Default.Close, contentDescription = "Kapat", tint = TextSecondary)
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSurfaceAlt),
            border = BorderStroke(1.dp, DarkCardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Önbellek & Parça Temizliği",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = TextPrimary
                )
                Text(
                    text = "Artık indirme parçalarını ve görsel önbelleğini temizleyerek cihazınızda yer açabilirsiniz.",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = {
                        downloadManager.clearImageCache()
                        val cleared = downloadManager.clearStrayChunks()
                        downloadManager.clearLogs()
                        cleanStatus = "Temizlendi! ($cleared parça silindi)"
                        Toast.makeText(context, "Önbellek temizlendi.", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryDark)
                ) {
                    Text("Önbelleği Temizle", color = Color.White, fontSize = 12.sp)
                }

                cleanStatus?.let {
                    Text(text = it, color = Color(0xFF10B981), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSurfaceAlt),
            border = BorderStroke(1.dp, DarkCardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Dosya Kayıt Konumu",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = TextPrimary
                )
                Text(
                    text = "Videolar Dahili Hafıza -> 'Download/Kondi' klasörüne kaydedilir.",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = {
                        downloadManager.scanExistingDownloads()
                        Toast.makeText(context, "Klasör tarandı.", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Text("Dosyaları Yeniden Tara", color = TextPrimary, fontSize = 12.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
    }
}

/**
 * Geriye dönük uyumluluk sarmalayıcısı
 */
@Composable
fun StorageTab(
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    onPlayVideo: ((path: String, title: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    UnifiedDownloadsScreen(
        onBack = { onClose?.invoke() },
        onPlayVideo = { path, title ->
            if (onPlayVideo != null) {
                onPlayVideo(path, title)
            } else {
                scope.launch {
                    ExternalPlayerHelper.launchPlayer(context, path, title, "LOCAL")
                }
            }
        },
        initialTab = 0,
        modifier = modifier
    )
}

internal fun resolvePlayablePath(context: Context, path: String?): String? {
    if (path.isNullOrBlank()) return null
    try {
        if (path.startsWith("content://")) {
            val uri = Uri.parse(path)
            try {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    if (pfd.statSize > 0) return path
                }
            } catch (_: Exception) {}
            try {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) return path
                }
            } catch (_: Exception) {}
        } else {
            val file = File(path)
            if (file.exists() && file.length() > 0) return file.absolutePath

            // Search by filename in Download/Kondi directory hierarchy
            val fileName = file.name
            if (fileName.isNotBlank()) {
                val kondiDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Kondi")
                if (kondiDir.exists()) {
                    val found = kondiDir.walkTopDown().firstOrNull { 
                        it.isFile && it.name.equals(fileName, ignoreCase = true) && it.length() > 0 
                    }
                    if (found != null) return found.absolutePath
                }
            }
        }
    } catch (_: Exception) {}
    return null
}

private fun isPlayableFile(context: Context, path: String?): Boolean {
    return resolvePlayablePath(context, path) != null
}

internal fun extractSeriesName(title: String): String {
    val s = title.trim()
    val seasonPattern = Regex("""^(.+?)\s*(?:[-•–:]\s*(?:(?:[0-9]+\.\s*Sezon|\d+\.\s*Bölüm|Sezon\s*\d+|S\d+E\d+|Bölüm\s*\d+).*)|_s\d+_e\d+.*)""", RegexOption.IGNORE_CASE)
    val match = seasonPattern.find(s)
    if (match != null && match.groupValues[1].isNotBlank()) {
        return match.groupValues[1].replace("_", " ").trim()
    }
    if (s.contains("_s") && s.contains("_e")) {
        return s.substringBefore("_s").replace("_", " ").trim()
    }
    if (s.contains(" - ")) {
        return s.substringBefore(" - ").trim()
    }
    if (s.contains(" • ")) {
        return s.substringBefore(" • ").trim()
    }
    return s.substringBeforeLast(".").trim()
}

private fun shareDownloadedFile(context: Context, path: String, title: String) {
    try {
        val resolved = resolvePlayablePath(context, path) ?: path
        val uri = if (resolved.startsWith("content://")) {
            Uri.parse(resolved)
        } else {
            val file = File(resolved)
            if (!file.exists()) {
                Toast.makeText(context, "Paylaşılacak dosya bulunamadı", Toast.LENGTH_SHORT).show()
                return
            }
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = if (path.endsWith(".mp3") || path.endsWith(".m4a")) "audio/*" else "video/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Paylaş: $title").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    } catch (e: Exception) {
        Toast.makeText(context, "Paylaşma hatası: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun shareMultipleDownloadedFiles(context: Context, items: List<DownloadItem>) {
    try {
        val uris = ArrayList<Uri>()
        for (item in items) {
            val resolved = resolvePlayablePath(context, item.filePath) ?: item.filePath
            if (resolved.startsWith("content://")) {
                uris.add(Uri.parse(resolved))
            } else {
                val file = File(resolved)
                if (file.exists() && file.length() > 0) {
                    uris.add(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
                }
            }
        }
        if (uris.isEmpty()) {
            Toast.makeText(context, "Paylaşılacak dosya bulunamadı", Toast.LENGTH_SHORT).show()
            return
        }
        val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "${uris.size} Dosyayı Paylaş").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    } catch (e: Exception) {
        Toast.makeText(context, "Toplu paylaşma hatası: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.1f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> String.format(Locale.US, "%.0f KB", kb)
    }
}

private fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0) return "0 KB/s"
    val kb = bytesPerSec / 1024.0
    val mb = kb / 1024.0
    return when {
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB/s", mb)
        else -> String.format(Locale.US, "%.0f KB/s", kb)
    }
}

@Composable
private fun StorageIndicatorCard(completedList: List<DownloadItem>) {
    val totalKondiBytes = remember(completedList) {
        completedList.sumOf { it.totalBytes.coerceAtLeast(0L) }
    }

    val stat = remember {
        try {
            android.os.StatFs(android.os.Environment.getDataDirectory().path)
        } catch (_: Exception) { null }
    }

    val totalDeviceBytes = stat?.totalBytes ?: (64L * 1024 * 1024 * 1024)
    val availableBytes = stat?.availableBytes ?: (20L * 1024 * 1024 * 1024)
    val otherUsedBytes = (totalDeviceBytes - availableBytes - totalKondiBytes).coerceAtLeast(0L)

    val kondiFraction = (totalKondiBytes.toFloat() / totalDeviceBytes.toFloat()).coerceIn(0f, 1f)
    val otherFraction = (otherUsedBytes.toFloat() / totalDeviceBytes.toFloat()).coerceIn(0f, 1f)
    val freeFraction = (availableBytes.toFloat() / totalDeviceBytes.toFloat()).coerceIn(0f, 1f)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCardBg),
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = null,
                        tint = Color(0xFF10B981),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Cihaz Depolaması",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "${formatBytes(availableBytes)} boş",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // Segmented Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFF26283D))
            ) {
                if (kondiFraction > 0.005f) {
                    Box(
                        modifier = Modifier
                            .weight(kondiFraction.coerceAtLeast(0.01f))
                            .fillMaxHeight()
                            .background(Color(0xFF10B981))
                    )
                }
                if (otherFraction > 0.005f) {
                    Box(
                        modifier = Modifier
                            .weight(otherFraction.coerceAtLeast(0.01f))
                            .fillMaxHeight()
                            .background(Color(0xFF6B7280))
                    )
                }
                if (freeFraction > 0.005f) {
                    Box(
                        modifier = Modifier
                            .weight(freeFraction.coerceAtLeast(0.01f))
                            .fillMaxHeight()
                            .background(Color(0xFF1F2937))
                    )
                }
            }

            // Legend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF10B981)))
                    Text("Kondi: ${formatBytes(totalKondiBytes)}", fontSize = 11.sp, color = TextSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF6B7280)))
                    Text("Diğer: ${formatBytes(otherUsedBytes)}", fontSize = 11.sp, color = TextSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF1F2937)))
                    Text("Boş: ${formatBytes(availableBytes)}", fontSize = 11.sp, color = TextSecondary)
                }
            }
        }
    }
}
