package com.myanim.kondi.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.myanim.kondi.ui.theme.Primary
import com.myanim.kondi.ui.theme.SurfaceElevated
import com.myanim.kondi.ui.theme.KondiBrandAmber
import com.myanim.kondi.ui.theme.KondiBrandRed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.widget.Toast
import com.myanim.kondi.data.prefs.UserPreferencesManager
import com.myanim.kondi.util.AppLogger
import com.myanim.kondi.ui.common.SectionHeader
import com.myanim.kondi.ui.common.SimpleCard
import com.myanim.kondi.ui.common.SimpleListItem
import com.myanim.kondi.ui.theme.Error
import com.myanim.kondi.ui.theme.SurfaceCard
import com.myanim.kondi.ui.theme.TextPrimary
import com.myanim.kondi.ui.theme.TextSecondary

/**
 * Uygulama ayarları ekranı.
 *
 * [onStorageClick] depolama yönetimine, [onBack] geri dönüşe götürür.
 */
@Composable
fun SettingsScreen(
    prefs: UserPreferencesManager,
    onStorageClick: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    // Tercihler her yeniden çizimde okunur; değişiklik anında yazılır.
    var multiChunk by remember { mutableStateOf(prefs.enableMultiChunk) }
    var threads by remember { mutableFloatStateOf(prefs.downloadThreads.toFloat()) }
    var concurrentDownloads by remember { mutableFloatStateOf(prefs.maxConcurrentDownloads.toFloat()) }
    var askBeforeMobileDownload by remember { mutableStateOf(prefs.askBeforeMobileDownload) }
    var downloadOverMobileAllowed by remember { mutableStateOf(prefs.downloadOverMobileAllowed) }
    var isNsfwEnabled by remember { mutableStateOf(prefs.isNsfwEnabled) }
    var nsfwPin by remember { mutableStateOf(prefs.nsfwPin) }
    var isNsfwSettingsUnlocked by remember { mutableStateOf(false) }
    var hiddenSettingsTapCount by remember { mutableStateOf(0) }
    var lastHiddenSettingsTapTime by remember { mutableStateOf(0L) }
    var showNsfwPinDialog by remember { mutableStateOf(false) }
    var enteredNsfwPin by remember { mutableStateOf("") }
    var nsfwPinUnlockError by remember { mutableStateOf(false) }
    var hentaizmSessionId by remember { mutableStateOf(prefs.hentaizmSessionId) }
    var hentaizmRememberMe by remember { mutableStateOf(prefs.hentaizmRememberMe) }
    var showHentaizmSessionId by remember { mutableStateOf(false) }
    var showHentaizmRememberMe by remember { mutableStateOf(false) }
    var serverIp by remember { mutableStateOf(prefs.hdwpServerIp) }
    var targetPhone by remember { mutableStateOf(prefs.hdwpTargetPhone) }
    var showHourlyLogsDialog by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    BackHandler(enabled = isNsfwSettingsUnlocked || showNsfwPinDialog) {
        if (showNsfwPinDialog) {
            showNsfwPinDialog = false
            enteredNsfwPin = ""
            nsfwPinUnlockError = false
        } else {
            isNsfwSettingsUnlocked = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                isNsfwSettingsUnlocked = false
                showNsfwPinDialog = false
                enteredNsfwPin = ""
                nsfwPinUnlockError = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
    ) {
        // Üst bar: geri + başlık
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceCard)
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                isNsfwSettingsUnlocked = false
                onBack()
            }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Geri",
                    tint = TextPrimary
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Uygulama Ayarları",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
        // ---- İndirme ayarları ----
        SectionHeader(title = "İndirme & Ağ")

        SimpleCard {
            SettingSwitchRow(
                icon = Icons.Default.PlayCircle,
                title = "Çok parçalı indirme",
                subtitle = "Dosyayı paralel parçalar halinde indirir, hızı artırır",
                checked = multiChunk,
                iconColor = Color(0xFF8B5CF6),
                onCheckedChange = {
                    multiChunk = it
                    prefs.enableMultiChunk = it
                }
            )

            SettingSliderRow(
                icon = Icons.Default.Speed,
                title = "Eşzamanlı bağlantı",
                value = threads,
                valueLabel = "${threads.toInt()} bağlantı (paralel iplik)",
                valueRange = UserPreferencesManager.MIN_DOWNLOAD_THREADS.toFloat()..
                    UserPreferencesManager.MAX_DOWNLOAD_THREADS.toFloat(),
                enabled = multiChunk,
                iconColor = KondiBrandAmber,
                onValueChange = {
                    threads = it
                    prefs.downloadThreads = it.toInt()
                }
            )

            SettingSliderRow(
                icon = Icons.Default.Download,
                title = "Eşzamanlı aktif indirme",
                value = concurrentDownloads,
                valueLabel = "${concurrentDownloads.toInt()} dosya aynı anda",
                valueRange = UserPreferencesManager.MIN_CONCURRENT_DOWNLOADS.toFloat()..
                    UserPreferencesManager.MAX_CONCURRENT_DOWNLOADS.toFloat(),
                enabled = true,
                iconColor = KondiBrandRed,
                onValueChange = {
                    concurrentDownloads = it
                    prefs.maxConcurrentDownloads = it.toInt()
                }
            )

            SettingSwitchRow(
                icon = Icons.Default.SignalCellularAlt,
                title = "Mobil veri uyarısı",
                subtitle = "Mobil veriyle indirme yaparken onay iletişim kutusu göster",
                checked = askBeforeMobileDownload,
                iconColor = Color(0xFF3B82F6),
                onCheckedChange = {
                    askBeforeMobileDownload = it
                    prefs.askBeforeMobileDownload = it
                }
            )

            SettingSwitchRow(
                icon = Icons.Default.Wifi,
                title = "Mobil veriyle indirmeye izin ver",
                subtitle = "Wi-Fi bağlantısı olmadan mobil veri üzerinden indirmeye izin ver",
                checked = downloadOverMobileAllowed,
                iconColor = Color(0xFF10B981),
                onCheckedChange = {
                    downloadOverMobileAllowed = it
                    prefs.downloadOverMobileAllowed = it
                }
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        if (isNsfwSettingsUnlocked) {
            SectionHeader(title = "Gizlilik & Yetişkin İçerikleri (18+)")

            SimpleCard {
                SettingSwitchRow(
                    icon = Icons.Default.Lock,
                    title = "Yetişkin içerikleri göster (NSFW / Hub)",
                    subtitle = "Kapalıyken tüm 18+ kanallar ve NSFW içerikler gizlenir",
                    checked = isNsfwEnabled,
                    iconColor = KondiBrandRed,
                    onCheckedChange = {
                        isNsfwEnabled = it
                        prefs.isNsfwEnabled = it
                    }
                )

                if (isNsfwEnabled) {
                    OutlinedTextField(
                        value = nsfwPin,
                        onValueChange = {
                            if (it.length <= 6 && it.all { char -> char.isDigit() }) {
                                nsfwPin = it
                                prefs.nsfwPin = it
                            }
                        },
                        label = { Text("Gizli PIN Kodu (İsteğe bağlı)") },
                        placeholder = { Text("Örn: 1234 (Boş bırakılırsa şifresiz açılır)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ---- Hentaizm oturum bilgileri ----
        SectionHeader(title = "Hentaizm Oturumu")

        SimpleCard {
            Text(
                text = "Tarayıcıdaki Hentaizm çerez değerlerini girin. Değişiklikler kaydedildiğinde sonraki isteklerde kullanılır.",
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            OutlinedTextField(
                value = hentaizmSessionId,
                onValueChange = { hentaizmSessionId = it },
                label = { Text("PHPSESSID") },
                placeholder = { Text("Oturum çerezi değeri") },
                singleLine = true,
                visualTransformation = if (showHentaizmSessionId) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { showHentaizmSessionId = !showHentaizmSessionId }) {
                        Icon(
                            imageVector = if (showHentaizmSessionId) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showHentaizmSessionId) "PHPSESSID değerini gizle" else "PHPSESSID değerini göster",
                            tint = TextSecondary
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )

            OutlinedTextField(
                value = hentaizmRememberMe,
                onValueChange = { hentaizmRememberMe = it },
                label = { Text("remember_me (isteğe bağlı)") },
                placeholder = { Text("Hatırla beni çerezi değeri") },
                singleLine = true,
                visualTransformation = if (showHentaizmRememberMe) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { showHentaizmRememberMe = !showHentaizmRememberMe }) {
                        Icon(
                            imageVector = if (showHentaizmRememberMe) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showHentaizmRememberMe) "remember_me değerini gizle" else "remember_me değerini göster",
                            tint = TextSecondary
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        hentaizmSessionId = hentaizmSessionId.trim()
                        hentaizmRememberMe = hentaizmRememberMe.trim()
                        prefs.hentaizmSessionId = hentaizmSessionId
                        prefs.hentaizmRememberMe = hentaizmRememberMe
                        Toast.makeText(context, "Hentaizm oturum bilgileri kaydedildi", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Kaydet")
                }
                TextButton(
                    onClick = {
                        hentaizmSessionId = ""
                        hentaizmRememberMe = ""
                        prefs.hentaizmSessionId = ""
                        prefs.hentaizmRememberMe = ""
                        Toast.makeText(context, "Hentaizm oturumu temizlendi", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Temizle", color = TextSecondary)
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ---- HDWP sunucu ayarları ----
        SectionHeader(title = "HDWP Sunucusu")

        SimpleCard {
            OutlinedTextField(
                value = serverIp,
                onValueChange = {
                    serverIp = it
                    prefs.hdwpServerIp = it
                },
                label = { Text("Sunucu adresi") },
                placeholder = { Text("http://111.235.150.203:7860") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            OutlinedTextField(
                value = targetPhone,
                onValueChange = {
                    targetPhone = it
                    prefs.hdwpTargetPhone = it
                },
                label = { Text("Hedef telefon numarası") },
                placeholder = { Text("905xxxxxxxxx") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ---- Depolama ----
        SectionHeader(title = "Depolama")

        SimpleCard {
            SimpleListItem(
                leading = { SettingIcon(Icons.Default.Storage, Color(0xFF06B6D4)) },
                title = { Text("Depolama yönetimi", color = TextPrimary, fontWeight = FontWeight.Medium) },
                subtitle = {
                    Text("İndirilen ve önbelleğe alınan dosyaları temizle", color = TextSecondary, fontSize = 12.sp)
                },
                trailing = {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = TextSecondary.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = {
                    isNsfwSettingsUnlocked = false
                    onStorageClick()
                }
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ---- Gizli Sistem Logları & Hata Teşhisi ----
        if (isNsfwSettingsUnlocked && isNsfwEnabled) {
            Spacer(modifier = Modifier.height(20.dp))
            SectionHeader(title = "Gizli Sistem Logları & Teşhis")

            SimpleCard {
                SimpleListItem(
                    leading = { SettingIcon(Icons.Default.BugReport, Color(0xFFF97316)) },
                    title = { Text("Saatlik Logları İncele", color = TextPrimary, fontWeight = FontWeight.Medium) },
                    subtitle = {
                        Text("Saat saat ayrıştırılmış gizli log dosyalarını listeler", color = TextSecondary, fontSize = 12.sp)
                    },
                    trailing = {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = TextSecondary.copy(alpha = 0.7f),
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = { showHourlyLogsDialog = true }
                )

                SimpleListItem(
                    leading = { SettingIcon(Icons.Default.Share, Color(0xFF3B82F6)) },
                    title = { Text("Tüm Logları ZIP Olarak Paylaş", color = TextPrimary, fontWeight = FontWeight.Medium) },
                    subtitle = {
                        Text("Çökme ve saatlik hata kayıtlarını tek bir ZIP arşivi yapar", color = TextSecondary, fontSize = 12.sp)
                    },
                    onClick = { AppLogger.exportLogsZip(context) }
                )

                SimpleListItem(
                    leading = { SettingIcon(Icons.Default.Delete, Error) },
                    title = { Text("Tüm Saatlik Logları Temizle", color = Error, fontWeight = FontWeight.Medium) },
                    subtitle = {
                        Text("Cihazdaki gizli saatlik log dosyalarını siler", color = TextSecondary, fontSize = 12.sp)
                    },
                    onClick = { AppLogger.clearAllLogs(context) }
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ---- Hakkında ----
        SectionHeader(title = "Hakkında")

        SimpleCard {
            SimpleListItem(
                leading = { SettingIcon(Icons.Default.Info, Color(0xFF8B5CF6)) },
                title = { Text("Kondi", color = TextPrimary, fontWeight = FontWeight.Medium) },
                subtitle = {
                    Text("Anime izleme ve indirme uygulaması · sürüm 1.0", color = TextSecondary, fontSize = 12.sp)
                },
                onClick = {
                    // Beş hızlı dokunuş açar; bu girişin ayarlarda görünür bir ipucu yoktur.
                    val now = System.currentTimeMillis()
                    hiddenSettingsTapCount = if (now - lastHiddenSettingsTapTime <= 800L) {
                        hiddenSettingsTapCount + 1
                    } else {
                        1
                    }
                    lastHiddenSettingsTapTime = now

                    if (hiddenSettingsTapCount >= 5) {
                        hiddenSettingsTapCount = 0
                        if (prefs.nsfwPin.isBlank()) {
                            isNsfwSettingsUnlocked = true
                        } else {
                            enteredNsfwPin = ""
                            nsfwPinUnlockError = false
                            showNsfwPinDialog = true
                        }
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showNsfwPinDialog) {
        AlertDialog(
            onDismissRequest = {
                showNsfwPinDialog = false
                enteredNsfwPin = ""
                nsfwPinUnlockError = false
            },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            title = { Text("Doğrulama", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Devam etmek için ayar PIN kodunu girin.", color = TextSecondary)
                    OutlinedTextField(
                        value = enteredNsfwPin,
                        onValueChange = {
                            if (it.length <= 6 && it.all(Char::isDigit)) {
                                enteredNsfwPin = it
                                nsfwPinUnlockError = false
                            }
                        },
                        label = { Text("PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        isError = nsfwPinUnlockError,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (nsfwPinUnlockError) {
                        Text("PIN hatalı.", color = Error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (enteredNsfwPin == prefs.nsfwPin) {
                            isNsfwSettingsUnlocked = true
                            showNsfwPinDialog = false
                            enteredNsfwPin = ""
                            nsfwPinUnlockError = false
                        } else {
                            nsfwPinUnlockError = true
                        }
                    }
                ) {
                    Text("Doğrula", color = Primary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showNsfwPinDialog = false
                        enteredNsfwPin = ""
                        nsfwPinUnlockError = false
                    }
                ) {
                    Text("İptal", color = TextSecondary)
                }
            }
        )
    }

    if (showHourlyLogsDialog) {
        val logFiles = remember { AppLogger.getHourlyLogFiles() }
        AlertDialog(
            onDismissRequest = { showHourlyLogsDialog = false },
            containerColor = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.BugReport, contentDescription = null, tint = TextPrimary)
                    Text("Saatlik Log Kayıtları", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Bilgisayar Yolu: Android/data/com.myanim.kondi/files/.kondi_logs/",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                    HorizontalDivider(color = TextSecondary.copy(alpha = 0.2f))

                    if (logFiles.isEmpty()) {
                        Text("Henüz kayıtlı saatlik log dosyası yok.", color = TextSecondary, fontSize = 13.sp)
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                        ) {
                            items(logFiles.size) { idx ->
                                val file = logFiles[idx]
                                val sizeKb = (file.length() / 1024L).coerceAtLeast(1L)
                                val isCrash = file.name.startsWith("CRASH_")
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isCrash) Error.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.05f))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = file.name,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            color = if (isCrash) Error else TextPrimary
                                        )
                                        Text(
                                            text = "$sizeKb KB",
                                            fontSize = 10.sp,
                                            color = TextSecondary
                                        )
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
                        AppLogger.exportLogsZip(context)
                        showHourlyLogsDialog = false
                    }
                ) {
                    Text("ZIP Olarak Paylaş")
                }
            },
            dismissButton = {
                TextButton(onClick = { showHourlyLogsDialog = false }) {
                    Text("Kapat", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun SettingIcon(
    icon: ImageVector,
    color: Color = Primary
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.16f))
            .border(0.8.dp, color.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    iconColor: Color = Primary,
    onCheckedChange: (Boolean) -> Unit
) {
    SimpleListItem(
        leading = { SettingIcon(icon, iconColor) },
        title = { Text(title, color = TextPrimary, fontWeight = FontWeight.Medium) },
        subtitle = { Text(subtitle, color = TextSecondary, fontSize = 12.sp) },
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = iconColor,
                    uncheckedThumbColor = TextSecondary,
                    uncheckedTrackColor = SurfaceElevated
                )
            )
        }
    )
}

@Composable
private fun SettingSliderRow(
    icon: ImageVector,
    title: String,
    value: Float,
    valueLabel: String,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    iconColor: Color = Primary,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingIcon(icon, iconColor)
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Text(
                    text = valueLabel,
                    color = if (enabled) iconColor else Error,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            steps = (valueRange.endInclusive - valueRange.start).toInt() - 1,
            colors = SliderDefaults.colors(
                thumbColor = iconColor,
                activeTrackColor = iconColor,
                inactiveTrackColor = SurfaceElevated
            )
        )
    }
}
