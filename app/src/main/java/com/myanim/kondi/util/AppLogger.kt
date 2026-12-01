package com.myanim.kondi.util

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import timber.log.Timber
import java.io.*
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Saatlik ayrıştırılmış, gizli (.nomedia korumalı) ve ayrıntılı loglama sistemi.
 * 
 * Özellikler:
 * - Saatlik log dosyaları: kondi_YYYY-MM-DD_HH.log (Örn: kondi_2026-11-11_17.log)
 * - Her satırda milisaniye hassasiyetinde zaman, log seviyesi, iş parçacığı adı ve etiket
 * - Gizli klasör: Android/data/com.myanim.kondi/files/.kondi_logs/ (.nomedia ile gizli)
 * - Bilgisayara bağlandığında USB üzerinden doğrudan okunabilir
 * - Son 48 saatin logları saklanır, eski saatler otomatik temizlenir
 * - Çökme anında özel CRASH_YYYY-MM-DD_HH-mm-ss.txt dosyası oluşturur
 */
object AppLogger {

    private const val HIDDEN_LOGS_DIR_NAME = ".kondi_logs"
    private const val MAX_LOG_HOURS_TO_KEEP = 48 // Son 48 saatlik logları sakla

    private val logExecutor = Executors.newSingleThreadExecutor()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val hourKeyFormat = SimpleDateFormat("yyyy-MM-dd_HH", Locale.US)

    @Volatile
    private var currentHourKey = ""
    @Volatile
    private var currentLogFileWriter: FileWriter? = null

    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext

        ensureHiddenLogsDir()

        // 1. Timber Ağacını Ekle
        Timber.plant(HourlyFileLoggingTree())

        // 2. Fatal Crash Yakalayıcı
        setupCrashHandler()

        // 3. Başlangıç Logunu Yaz
        logSystemInfo()

        // 4. Eski saatlik logları temizle
        cleanOldHourlyLogs()
    }

    /**
     * Gizli log klasörünü döndürür (Başı nokta ile başlayan gizli klasör + .nomedia)
     */
    fun getSecureLogsDir(): File? {
        val ctx = appContext ?: return null
        val baseDir = ctx.getExternalFilesDir(null) ?: return null
        val dir = File(baseDir, HIDDEN_LOGS_DIR_NAME)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val noMedia = File(dir, ".nomedia")
        if (!noMedia.exists()) {
            try { noMedia.createNewFile() } catch (_: Exception) {}
        }
        return dir
    }

    private fun ensureHiddenLogsDir() {
        getSecureLogsDir()
    }

    private fun logSystemInfo() {
        val now = Date()
        val info = buildString {
            append("\n=======================================================\n")
            append("KONDI OTURUM BAŞLADI\n")
            append("Zaman: ${timeFormat.format(now)}\n")
            append("Uygulama: Kondi 1.0 (DEBUG=${com.myanim.kondi.BuildConfig.DEBUG})\n")
            append("Cihaz: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})\n")
            append("Android OS: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            append("CPU ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}\n")
            append("=======================================================\n")
        }
        writeLogEntry(info)
    }

    private fun setupCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val now = Date()
            val crashTimeStamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(now)
            val crashReport = buildString {
                append("\n!!!!!!!!!!!!!!!!!! KRİTİK ÇÖKME (FATAL CRASH) !!!!!!!!!!!!!!!!!!\n")
                append("Tarih/Saat: ${timeFormat.format(now)}\n")
                append("İş Parçacığı: ${thread.name} (id: ${thread.id})\n")
                append("Cihaz: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})\n")
                append("İstisna Türü: ${throwable.javaClass.name}\n")
                append("Hata Mesajı: ${throwable.message}\n\n")
                append("--- YIĞIN İZİ (STACK TRACE) ---\n")
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                append(sw.toString())
                append("\n!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!\n")
            }

            // Saatlik loga yaz
            writeLogEntry(crashReport)

            // Ayrı bir CRASH_ dosyasına da kaydet
            getSecureLogsDir()?.let { dir ->
                try {
                    val crashFile = File(dir, "CRASH_$crashTimeStamp.txt")
                    crashFile.writeText(crashReport)
                } catch (_: Exception) {}
            }

            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    /**
     * Timber File Tree: Logcat'teki tüm kayıtları saatlik dosyalara dağıtır.
     */
    private class HourlyFileLoggingTree : Timber.Tree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            val level = when (priority) {
                Log.VERBOSE -> "VERBOSE"
                Log.DEBUG   -> "DEBUG  "
                Log.INFO    -> "INFO   "
                Log.WARN    -> "WARN   "
                Log.ERROR   -> "ERROR  "
                Log.ASSERT  -> "ASSERT "
                else        -> "UNKNOWN"
            }

            val timestamp = timeFormat.format(Date())
            val threadName = Thread.currentThread().name
            val logLine = "$timestamp [$level] [$threadName] [${tag ?: "App"}]: $message\n"

            writeLogEntry(logLine)

            if (t != null) {
                val sw = StringWriter()
                t.printStackTrace(PrintWriter(sw))
                writeLogEntry(sw.toString() + "\n")
            }
        }
    }

    /**
     * Saatlik dosya adına göre log satırını yazar.
     * Örneğin: 17:00 - 17:59 arası -> kondi_2026-11-11_17.log
     */
    @Synchronized
    private fun writeLogEntry(text: String) {
        logExecutor.execute {
            val dir = getSecureLogsDir() ?: return@execute
            val now = Date()
            val hourKey = hourKeyFormat.format(now) // e.g. 2026-11-11_17

            // Saat değiştiyse writer'ı kapat ve yeni saate geç
            if (hourKey != currentHourKey) {
                try {
                    currentLogFileWriter?.flush()
                    currentLogFileWriter?.close()
                } catch (_: Exception) {}

                currentHourKey = hourKey
                val hourlyFile = File(dir, "kondi_$hourKey.log")
                currentLogFileWriter = try {
                    FileWriter(hourlyFile, true)
                } catch (_: Exception) {
                    null
                }
            }

            try {
                currentLogFileWriter?.write(text)
                currentLogFileWriter?.flush()
            } catch (e: Exception) {
                // Writer bozulduysa yeniden oluşturmayı dene
                val hourlyFile = File(dir, "kondi_$hourKey.log")
                try {
                    currentLogFileWriter = FileWriter(hourlyFile, true)
                    currentLogFileWriter?.write(text)
                    currentLogFileWriter?.flush()
                } catch (_: Exception) {}
            }
        }
    }

    /**
     * Son 48 saatten daha eski saatlik log dosyalarını otomatik temizler.
     */
    private fun cleanOldHourlyLogs() {
        logExecutor.execute {
            try {
                val dir = getSecureLogsDir() ?: return@execute
                val files = dir.listFiles { f -> f.isFile && f.name.startsWith("kondi_") && f.name.endsWith(".log") }
                    ?: return@execute

                val cutoffTime = System.currentTimeMillis() - (MAX_LOG_HOURS_TO_KEEP * 3600 * 1000L)
                for (file in files) {
                    if (file.lastModified() < cutoffTime) {
                        file.delete()
                    }
                }
            } catch (_: Exception) {}
        }
    }

    /**
     * Mevcut saatlik log dosyalarının listesini döndürür (en yeniden en eskiye).
     */
    fun getHourlyLogFiles(): List<File> {
        val dir = getSecureLogsDir() ?: return emptyList()
        val files = dir.listFiles { f -> f.isFile && (f.name.startsWith("kondi_") || f.name.startsWith("CRASH_")) }
            ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }
    }

    /**
     * Tüm saatlik logları ve çökme raporlarını şifreli/gizli klasörden
     * tek bir ZIP arşivi olarak dışa aktarır ve paylaşım seçeneği sunar.
     */
    fun exportLogsZip(context: Context) {
        logExecutor.execute {
            try {
                val dir = getSecureLogsDir() ?: return@execute
                val files = dir.listFiles { f -> f.isFile && !f.name.startsWith(".") } ?: emptyArray()

                if (files.isEmpty()) {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        Toast.makeText(context, "Kayıtlı log dosyası bulunamadı", Toast.LENGTH_SHORT).show()
                    }
                    return@execute
                }

                val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val zipFile = File(dir, "kondi_logs_export_$timeStamp.zip")

                ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                    for (file in files) {
                        if (file.name.endsWith(".zip")) continue
                        zos.putNextEntry(ZipEntry(file.name))
                        file.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }

                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    try {
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            zipFile
                        )
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, "Kondi Saatlik Hata Logları ($timeStamp)")
                            putExtra(Intent.EXTRA_TEXT, "Kondi saatlik ayrıntılı log arşivi ektedir.")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Saatlik Logları Paylaş / Bilgisayara Aktar"))
                    } catch (e: Exception) {
                        Toast.makeText(context, "Paylaşım hatası: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    Toast.makeText(context, "ZIP oluşturma hatası: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /**
     * Tüm logları temizler.
     */
    fun clearAllLogs(context: Context) {
        logExecutor.execute {
            try {
                val dir = getSecureLogsDir() ?: return@execute
                dir.listFiles { f -> f.isFile && !f.name.equals(".nomedia") }?.forEach { it.delete() }
                currentHourKey = ""
                logSystemInfo()

                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    Toast.makeText(context, "Tüm saatlik loglar temizlendi", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    Toast.makeText(context, "Temizleme hatası: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
