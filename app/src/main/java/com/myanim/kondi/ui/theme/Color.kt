package com.myanim.kondi.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// ---------------------------------------------------------------------------
// Temel yüzey renkleri (OLED Siyah Tema)
// ---------------------------------------------------------------------------
val SurfaceBackground = Color(0xFF0A0A0E)   // Saf derin siyah arka plan
val SurfaceCard = Color(0xFF13131C)         // Kart yüzeyi
val SurfaceElevated = Color(0xFF1B1B26)     // Yükseltilmiş yüzey
val SurfaceGradientTop = Color(0xFF151522)  // Hero gradyanı üst
val SurfaceGradientBottom = Color(0xFF0A0A0E)

// ---------------------------------------------------------------------------
// Marka renkleri
// ---------------------------------------------------------------------------
val Primary = Color(0xFF6366F1)           // Canlı modern indigo
val PrimaryDark = Color(0xFF4F46E5)        // Koyu indigo
val PrimaryLight = Color(0xFF818CF8)       // Açık indigo
val PrimaryContainer = Color(0xFF222338)   // Koyu indigo konteyner
val OnPrimary = Color(0xFFFFFFFF)
val AccentBlue = Primary                   // Geriye dönük uyumluluk

// Kondi marka ve vurgu renkleri (tek merkezden yönetim)
val KondiBrandRed = Color(0xFFFF1A1A)       // Kondi imza kırmızısı (Aksiyonlar & İndirme)
val KondiBrandAmber = Color(0xFFFFB800)     // Kondi imza amber/sarı (Duraklatma & Yıldız)
val KondiBrandEmerald = Color(0xFF10B981)   // Kondi zümrüt yeşili (Tamamlandı)
val DarkCardBgToken = Color(0xFF13141F)     // Koyu kart zemin
val DarkSurfaceAltToken = Color(0xFF181926) // Alternatif yüzey zemin
val DarkCardBorderToken = Color(0xFF26283D) // Kart kenarlığı

val Secondary = Color(0xFF38BDF8)          // Canlı camgöbeği
val SecondaryDark = Color(0xFF0284C7)
val SecondaryContainer = Color(0xFF162A38)
val OnSecondary = Color(0xFFFFFFFF)

val Accent = Color(0xFFF59E0B)             // Amber - vurgu
val AccentContainer = Color(0xFF332612)
val Success = Color(0xFF10B981)            // Yeşil - tamamlandı
val SuccessContainer = Color(0xFF132F23)
val Warning = Color(0xFFF59E0B)            // Turuncu - uyarı
val Error = Color(0xFFEF4444)              // Kırmızı - hata
val ErrorContainer = Color(0xFF3B1818)
val OnError = Color(0xFFFFFFFF)

val StatusSuccess = Success
val StatusWarning = Warning
val StatusError = Error
val AccentBlueSoft = Color(0x1F6366F1)
val Neutral800 = Color(0xFF1E1E2C)
val Neutral900 = Color(0xFF13131C)
val Neutral950 = Color(0xFF0A0A0E)
val SurfaceDark = Color(0xFF13131C)

// ---------------------------------------------------------------------------
// Yüzey / metin (Siyah Tema)
// ---------------------------------------------------------------------------
val Background = Color(0xFF0A0A0E)
val OnBackground = Color(0xFFF7F7FA)

val Surface = Color(0xFF13131C)
val OnSurface = Color(0xFFF7F7FA)

val Outline = Color(0xFF2A2A3A)
val OutlineVariant = Color(0xFF1E1E2C)

val TextPrimary = Color(0xFFF7F7FA)
val TextSecondary = Color(0xFFA1A1B2)
val TextTertiary = Color(0xFF757585)
val TextDisabled = Color(0xFF656575)
val Divider = Color(0xFF20202E)
val DividerColor = Color(0xFF20202E)

// ---------------------------------------------------------------------------
// Destekleyici yardımcılar
// ---------------------------------------------------------------------------

/** Kart köşelerine yumuşak gölge veren gradyan fırçası. */
val CardShadowBrush = Brush.verticalGradient(
    colors = listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent)
)

/** Üst bar / hero alanı için marka gradyanı. */
val HeroGradient = Brush.linearGradient(
    colors = listOf(Color(0xFF4F46E5), Color(0xFF312E81))
)

/** Kart üst bandı için yumuşak marka gradyanı. */
val AccentGradient = Brush.linearGradient(
    colors = listOf(Primary.copy(alpha = 0.15f), Secondary.copy(alpha = 0.08f))
)

/** Durum rozeti arka planları. */
val StatusCompletedContainer = SuccessContainer
val StatusFailedContainer = ErrorContainer
val StatusPausedContainer = Color(0xFF2B2516)
val StatusDownloadingContainer = PrimaryContainer
val StatusPendingContainer = SurfaceElevated

// ---------------------------------------------------------------------------
// Koyu tema uyumluluk sabitleri
// ---------------------------------------------------------------------------
val Color0B = Color(0xFF0A0A0E)

val DarkBackground = Color(0xFF0A0A0E)
val DarkSurface = Color(0xFF13131C)
val DarkSurfaceElevated = Color(0xFF1B1B26)
val DarkOnBackground = Color(0xFFF7F7FA)
val DarkOnSurface = Color(0xFFF7F7FA)
val DarkTextSecondary = Color(0xFFA1A1B2)
val DarkOutline = Color(0xFF2A2A3A)
val DarkOutlineVariant = Color(0xFF1E1E2C)
val DarkError = Color(0xFFEF4444)
