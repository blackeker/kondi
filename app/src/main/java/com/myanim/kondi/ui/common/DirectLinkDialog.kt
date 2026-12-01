package com.myanim.kondi.ui.common

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myanim.kondi.ui.theme.*
import com.myanim.kondi.util.DirectLinkResolver
import com.myanim.kondi.util.ResolvedLink

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectLinkDialog(
    initialUrl: String = "",
    onDismissRequest: () -> Unit,
    onOpenAnimecix: (animeId: Int) -> Unit,
    onOpenHentaizm: (url: String) -> Unit,
    onOpenProviderDetail: (providerId: String, url: String) -> Unit,
    onDownloadDirectVideo: (url: String, title: String) -> Unit,
    onOpenYouTube: (url: String) -> Unit = {}
) {
    var urlInput by remember { mutableStateOf(initialUrl) }
    val context = LocalContext.current
    val clipboardManager = remember {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    }

    val resolved = remember(urlInput) {
        if (urlInput.isNotBlank()) DirectLinkResolver.resolve(urlInput) else null
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        containerColor = Color(0xFF141519),
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(Primary.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                        .border(1.dp, Primary.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Link,
                        contentDescription = null,
                        tint = Primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = "Bağlantı Aç & İndir",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = TextPrimary
                    )
                    Text(
                        text = "Kondi içi doğrudan sayfayı açar",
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
                Text(
                    text = "Film, dizi veya anime linkini yapıştırın (HDFilmCehennemi, Dizipal, SezonlukDizi, AnimeciX, HDKore vb.):",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 16.sp
                )

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            text = "https://www.hdfilmcehennemi.nl/dizi/...",
                            color = TextSecondary.copy(alpha = 0.5f),
                            fontSize = 13.sp
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Primary,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.15f),
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Primary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = false,
                    maxLines = 3,
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (urlInput.isNotBlank()) {
                                IconButton(onClick = { urlInput = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Temizle",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    val clip = clipboardManager?.primaryClip
                                    if (clip != null && clip.itemCount > 0) {
                                        val text = clip.getItemAt(0).text?.toString() ?: ""
                                        if (text.isNotBlank()) {
                                            urlInput = text.trim()
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentPaste,
                                    contentDescription = "Panodan Yapıştır",
                                    tint = Primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                )

                // Otomatik algılama rozeti
                if (resolved != null && urlInput.isNotBlank()) {
                    val badgeColor = when (resolved) {
                        is ResolvedLink.YouTube -> Color(0xFFFF0000)
                        is ResolvedLink.Provider -> if (resolved.isSeries) Color(0xFF10B981) else Color(0xFF3B82F6)
                        is ResolvedLink.Animecix -> Color(0xFF8B5CF6)
                        is ResolvedLink.Hentaizm -> Color(0xFFF43F5E)
                        is ResolvedLink.DirectVideo -> Color(0xFFF59E0B)
                        is ResolvedLink.Unknown -> Color(0xFF64748B)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(badgeColor.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                            .border(1.dp, badgeColor.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = when (resolved) {
                                is ResolvedLink.YouTube -> Icons.Default.SmartDisplay
                                is ResolvedLink.Provider -> if (resolved.isSeries) Icons.Default.Tv else Icons.Default.Movie
                                is ResolvedLink.Animecix -> Icons.Default.VideoLibrary
                                is ResolvedLink.Hentaizm -> Icons.Default.PlayCircle
                                is ResolvedLink.DirectVideo -> Icons.Default.Download
                                is ResolvedLink.Unknown -> Icons.Default.HelpOutline
                            },
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Algılanan: ${resolved.getDisplayName()}",
                            color = badgeColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (resolved != null) {
                        onDismissRequest()
                        when (resolved) {
                            is ResolvedLink.YouTube -> onOpenYouTube(resolved.rawUrl)
                            is ResolvedLink.Animecix -> onOpenAnimecix(resolved.animeId)
                            is ResolvedLink.Hentaizm -> onOpenHentaizm(resolved.detailUrl)
                            is ResolvedLink.Provider -> onOpenProviderDetail(resolved.providerId, resolved.detailUrl)
                            is ResolvedLink.DirectVideo -> onDownloadDirectVideo(resolved.videoUrl, resolved.title)
                            is ResolvedLink.Unknown -> onOpenProviderDetail("hdfilmcehennemi", resolved.rawUrl)
                        }
                    }
                },
                enabled = urlInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Primary,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Launch,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (resolved is ResolvedLink.Provider && resolved.isSeries) "Diziyi Aç" else "Sayfayı Aç",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismissRequest,
                colors = ButtonDefaults.textButtonColors(contentColor = TextSecondary)
            ) {
                Text("Vazgeç", fontSize = 13.sp)
            }
        }
    )
}
