package com.myanim.kondi

import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.myanim.kondi.data.prefs.UserPreferencesManager
import com.myanim.kondi.ui.animecix.DetailScreen
import com.myanim.kondi.ui.animecix.HomeScreen
import com.myanim.kondi.ui.anizium.AniziumBrowseScreen
import com.myanim.kondi.ui.anizium.AniziumDetailScreen
import com.myanim.kondi.ui.download.UnifiedDownloadsScreen
import com.myanim.kondi.ui.hentaizm.HentaizmBrowseScreen
import com.myanim.kondi.ui.hentaizm.HentaizmDetailScreen
import com.myanim.kondi.ui.hub.HubScreen
import com.myanim.kondi.ui.navigation.*
import com.myanim.kondi.ui.player.LocalVideoPlayerScreen
import com.myanim.kondi.ui.provider.ProviderDetailScreen
import com.myanim.kondi.ui.provider.ProviderDetailViewModel
import com.myanim.kondi.ui.provider.ProviderDetailViewModelFactory
import com.myanim.kondi.ui.provider.ProviderHomeScreen
import com.myanim.kondi.ui.provider.ProviderViewModel
import com.myanim.kondi.ui.provider.ProviderViewModelFactory
import com.myanim.kondi.ui.settings.SettingsScreen
import com.myanim.kondi.ui.theme.KondiTheme
import com.myanim.kondi.util.ExternalPlayerHelper
import com.myanim.kondi.util.DirectLinkResolver
import com.myanim.kondi.util.ResolvedLink
import java.net.URLDecoder
import java.net.URLEncoder
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.launch
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    private val navigationRoute = mutableStateOf<String?>(null)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* Permissions result handled silently */ }

    @OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val permissions = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(android.Manifest.permission.READ_MEDIA_VIDEO)
                add(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }.toTypedArray()
        permissionLauncher.launch(permissions)

        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleIntent(intent)

        setContent {
            val navController = rememberNavController()
            val context = LocalContext.current
            val coroutineScope = rememberCoroutineScope()

            KondiTheme(darkTheme = true, dynamicColor = false) {
                val targetRoute by navigationRoute
                LaunchedEffect(targetRoute) {
                    targetRoute?.let { route ->
                        if (route.startsWith("anime_detail/")) {
                            val id = route.substringAfter("anime_detail/").toIntOrNull()
                            if (id != null) {
                                navController.navigate(DetailDestination(id))
                            }
                        } else if (route.startsWith("hentaizm_detail/")) {
                            val rawUrl = route.substringAfter("hentaizm_detail/")
                            val decoded = try { URLDecoder.decode(rawUrl, "UTF-8") } catch (_: Exception) { rawUrl }
                            navController.navigate(HentaizmDetailDestination(decoded))
                        } else if (route.startsWith("provider_detail/")) {
                            val rest = route.substringAfter("provider_detail/")
                            val providerId = rest.substringBefore("/")
                            val rawUrl = rest.substringAfter("/")
                            val decoded = try { URLDecoder.decode(rawUrl, "UTF-8") } catch (_: Exception) { rawUrl }
                            navController.navigate(ProviderDetailDestination(providerId, decoded))
                        } else if (route.startsWith("youtube/")) {
                            val rawUrl = route.substringAfter("youtube/")
                            val decoded = try { URLDecoder.decode(rawUrl, "UTF-8") } catch (_: Exception) { rawUrl }
                            navController.navigate(YouTubeDestination(initialUrl = decoded))
                        } else if (route.startsWith("direct_download/")) {
                            val rest = route.substringAfter("direct_download/")
                            val rawUrl = rest.substringBefore("/")
                            val rawTitle = rest.substringAfter("/")
                            val decodedUrl = try { URLDecoder.decode(rawUrl, "UTF-8") } catch (_: Exception) { rawUrl }
                            val decodedTitle = try { URLDecoder.decode(rawTitle, "UTF-8") } catch (_: Exception) { rawTitle }
                            val vdm = com.myanim.kondi.data.download.VideoDownloadManager.getInstance(applicationContext)
                            vdm.startDownload(decodedTitle, decodedUrl, source = "DIRECT")
                            android.widget.Toast.makeText(applicationContext, "İndirme başlatıldı: $decodedTitle", android.widget.Toast.LENGTH_SHORT).show()
                            navController.navigate(DownloadsDestination)
                        }
                        navigationRoute.value = null
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = MainDestination,
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable<MainDestination> {
                        com.myanim.kondi.ui.main.KondiMainScreen(
                            onOpenAnimecix = { navController.navigate(HomeDestination) },
                            onOpenAnizium = { navController.navigate(AniziumBrowseDestination) },
                            onOpenHentaizm = { navController.navigate(HentaizmBrowseDestination) },
                            onOpenProvider = { providerId -> navController.navigate(ProviderHomeDestination(providerId)) },
                            onOpenHub = { navController.navigate(HubDestination) },
                            onOpenDownloads = { navController.navigate(DownloadsDestination) },
                            onOpenSettings = { navController.navigate(SettingsDestination) },
                            onPlayVideo = { streamUrl, title ->
                                navController.navigate(LocalPlayerDestination(path = streamUrl, title = title))
                            },
                            onOpenAnimecixDetail = { id -> navController.navigate(DetailDestination(id)) },
                            onOpenHentaizmDetail = { url -> navController.navigate(HentaizmDetailDestination(url)) },
                            onOpenProviderDetail = { providerId, url -> navController.navigate(ProviderDetailDestination(providerId, url)) }
                        )
                    }

                    composable<HomeDestination> {
                        HomeScreen(
                            viewModel = viewModel(),
                            onAnimeClick = { id ->
                                navController.navigate(DetailDestination(id))
                            },
                            onVideoClick = { url, title ->
                                coroutineScope.launch {
                                    ExternalPlayerHelper.launchPlayer(context, url, title, "ANIMECIX")
                                }
                            },
                            onStorageClick = { navController.navigate(DownloadsDestination) },
                            onSettingsClick = { navController.navigate(SettingsDestination) },
                            onHentaizmClick = { navController.navigate(HentaizmBrowseDestination) },
                            onHubClick = { navController.navigate(HubDestination) },
                            onBackClick = { navController.popBackStack() },
                            onPlayDownload = { path, title ->
                                navController.navigate(LocalPlayerDestination(path, title))
                            }
                        )
                    }

                    composable<DetailDestination> { backStackEntry ->
                        val detail = backStackEntry.toRoute<DetailDestination>()
                        DetailScreen(
                            animeId = detail.id,
                            onBackClick = { navController.popBackStack() },
                            onVideoClick = { url, title ->
                                navController.navigate(LocalPlayerDestination(url, title))
                            }
                        )
                    }

                    composable<StorageDestination> {
                        UnifiedDownloadsScreen(
                            onBack = { navController.popBackStack() },
                            onPlayVideo = { path, title ->
                                navController.navigate(LocalPlayerDestination(path, title))
                            }
                        )
                    }

                    composable<DownloadsDestination> {
                        UnifiedDownloadsScreen(
                            onBack = { navController.popBackStack() },
                            onPlayVideo = { path, title ->
                                navController.navigate(LocalPlayerDestination(path, title))
                            }
                        )
                    }

                    composable<SettingsDestination> {
                        SettingsScreen(
                            prefs = remember { UserPreferencesManager.getInstance(context) },
                            onStorageClick = { navController.navigate(DownloadsDestination) },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<LocalPlayerDestination> { backStackEntry ->
                        val target = backStackEntry.toRoute<LocalPlayerDestination>()
                        LocalVideoPlayerScreen(
                            mediaUri = target.path,
                            title = target.title.ifBlank { "Video" },
                            onBack = { navController.popBackStack() },
                            nextEpisodeTitle = target.nextTitle,
                            onNextEpisode = if (!target.nextPath.isNullOrBlank()) {
                                {
                                    navController.popBackStack()
                                    navController.navigate(
                                        LocalPlayerDestination(
                                            path = target.nextPath,
                                            title = target.nextTitle ?: ""
                                        )
                                    )
                                }
                            } else null
                        )
                    }

                    composable<HentaizmBrowseDestination> {
                        HentaizmBrowseScreen(
                            onAnimeClick = { targetUrl ->
                                navController.navigate(HentaizmDetailDestination(targetUrl))
                            },
                            onBackClick = { navController.popBackStack() }
                        )
                    }

                    composable<HentaizmDetailDestination> { backStackEntry ->
                        val detail = backStackEntry.toRoute<HentaizmDetailDestination>()
                        HentaizmDetailScreen(
                            url = detail.url,
                            onBackClick = { navController.popBackStack() },
                            onVideoClick = { url, title ->
                                navController.navigate(LocalPlayerDestination(url, title))
                            }
                        )
                    }

                    composable<HubDestination> {
                        HubScreen(
                            onHentaizmClick = { navController.navigate(HentaizmBrowseDestination) },
                            onAniziumClick = { navController.navigate(AniziumBrowseDestination) },
                            onProviderClick = { providerId -> navController.navigate(ProviderHomeDestination(providerId)) },
                            onDownloadsClick = { navController.navigate(DownloadsDestination) },
                            onStorageClick = { navController.navigate(DownloadsDestination) },
                            onBackClick = { navController.popBackStack() },
                            onOpenAnimecixDetail = { id -> navController.navigate(DetailDestination(id)) },
                            onOpenHentaizmDetail = { url -> navController.navigate(HentaizmDetailDestination(url)) },
                            onOpenProviderDetail = { providerId, url -> navController.navigate(ProviderDetailDestination(providerId, url)) }
                        )
                    }

                    composable<AniziumBrowseDestination> {
                        AniziumBrowseScreen(
                            onAnimeClick = { animeId ->
                                navController.navigate(AniziumDetailDestination(animeId))
                            },
                            onBackClick = { navController.popBackStack() }
                        )
                    }

                    composable<AniziumDetailDestination> { backStackEntry ->
                        val detail = backStackEntry.toRoute<AniziumDetailDestination>()
                        AniziumDetailScreen(
                            animeId = detail.animeId,
                            onBackClick = { navController.popBackStack() },
                            onPlayVideo = { url, title ->
                                navController.navigate(LocalPlayerDestination(url, title))
                            }
                        )
                    }

                    composable<YouTubeDestination> { backStackEntry ->
                        val dest = backStackEntry.toRoute<YouTubeDestination>()
                        com.myanim.kondi.ui.youtube.YouTubeScreen(
                            initialUrl = dest.initialUrl,
                            onBack = { navController.popBackStack() },
                            onOpenDownloads = { navController.navigate(DownloadsDestination) },
                            onPlayVideo = { streamUrl, title ->
                                navController.navigate(LocalPlayerDestination(path = streamUrl, title = title))
                            }
                        )
                    }

                    composable<ProviderHomeDestination> { backStackEntry ->
                        val dest = backStackEntry.toRoute<ProviderHomeDestination>()
                        val app = LocalContext.current.applicationContext as android.app.Application
                        val vm: ProviderViewModel = viewModel(
                            key = "provider_${dest.providerId}",
                            factory = ProviderViewModelFactory(app, dest.providerId)
                        )
                        ProviderHomeScreen(
                            viewModel = vm,
                            onVideoClick = { videoUrl ->
                                navController.navigate(ProviderDetailDestination(dest.providerId, videoUrl))
                            },
                            onBackToHome = { navController.popBackStack() },
                            onStorageClick = { navController.navigate(DownloadsDestination) },
                            onSnifferClick = {}
                        )
                    }

                    composable<ProviderDetailDestination> { backStackEntry ->
                        val dest = backStackEntry.toRoute<ProviderDetailDestination>()
                        val app = LocalContext.current.applicationContext as android.app.Application
                        val vm: ProviderDetailViewModel = viewModel(
                            key = "provider_detail_${dest.providerId}_${dest.url.hashCode()}",
                            factory = ProviderDetailViewModelFactory(app, dest.providerId)
                        )
                        ProviderDetailScreen(
                            videoUrl = dest.url,
                            viewModel = vm,
                            onBackClick = { navController.popBackStack() },
                            onVideoClick = { playUrl, title ->
                                navController.navigate(LocalPlayerDestination(playUrl, title))
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: android.content.Intent?) {
        if (intent == null) return

        val navigateTo = intent.getStringExtra("navigate_to")
        if (navigateTo != null) {
            navigationRoute.value = navigateTo
            intent.removeExtra("navigate_to")
            return
        }

        // Handle SEND intent or VIEW intent (e.g. shared link from Chrome or opened link)
        val sharedText = when (intent.action) {
            android.content.Intent.ACTION_SEND -> intent.getStringExtra(android.content.Intent.EXTRA_TEXT)
            android.content.Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        if (!sharedText.isNullOrBlank()) {
            val url = sharedText.split("\\s+".toRegex()).firstOrNull { it.startsWith("http://") || it.startsWith("https://") } ?: sharedText.trim()
            val resolved = DirectLinkResolver.resolve(url)
            when (resolved) {
                is ResolvedLink.YouTube -> {
                    navigationRoute.value = "youtube/${URLEncoder.encode(resolved.rawUrl, "UTF-8")}"
                }
                is ResolvedLink.Animecix -> {
                    navigationRoute.value = "anime_detail/${resolved.animeId}"
                }
                is ResolvedLink.Hentaizm -> {
                    navigationRoute.value = "hentaizm_detail/${URLEncoder.encode(resolved.detailUrl, "UTF-8")}"
                }
                is ResolvedLink.Provider -> {
                    navigationRoute.value = "provider_detail/${resolved.providerId}/${URLEncoder.encode(resolved.detailUrl, "UTF-8")}"
                }
                is ResolvedLink.DirectVideo -> {
                    navigationRoute.value = "direct_download/${URLEncoder.encode(resolved.videoUrl, "UTF-8")}/${URLEncoder.encode(resolved.title, "UTF-8")}"
                }
                is ResolvedLink.Unknown -> {
                    if (url.endsWith(".mp4", true) || url.endsWith(".mkv", true) || url.endsWith(".m3u8", true)) {
                        navigationRoute.value = "direct_download/${URLEncoder.encode(url, "UTF-8")}/Paylaşılan%20Video"
                    } else {
                        navigationRoute.value = "provider_detail/hdfilmcehennemi/${URLEncoder.encode(url, "UTF-8")}"
                    }
                }
            }
        }
    }
}
