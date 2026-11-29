package com.example.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.data.ai.ViralClipAiService
import com.example.data.local.LocalStudioRepository
import com.example.data.preferences.ThemeMode
import com.example.data.repository.VidoraRepository
import com.example.data.social.SocialPublisher
import com.example.data.storage.VideoClipTrimmer
import com.example.ui.components.VidoraLogoMark
import com.example.ui.screens.clips.ClipStudioScreen
import com.example.ui.screens.clips.ClipStudioViewModel
import com.example.ui.screens.download.DownloadScreen
import com.example.ui.screens.download.DownloadViewModel
import com.example.ui.screens.library.LibraryScreen
import com.example.ui.screens.library.LibraryViewModel
import com.example.ui.screens.player.VideoPlayerScreen
import com.example.ui.screens.player.VideoPlayerViewModel
import com.example.ui.screens.queue.QueueScreen
import com.example.ui.screens.queue.QueueViewModel
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.settings.SettingsViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object DownloadRoute

@Serializable
data object ClipsRoute

@Serializable
data object QueueRoute

@Serializable
data object LibraryRoute

@Serializable
data object SettingsRoute

@Serializable
data class PlayerRoute(val videoId: Long)

private data class TopLevelDestination(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
    val isQueue: Boolean = false,
)

@Composable
fun VidoraApp(
    repository: VidoraRepository,
    studioRepository: LocalStudioRepository,
    aiService: ViralClipAiService,
    clipTrimmer: VideoClipTrimmer,
    socialPublisher: SocialPublisher,
    isDarkTheme: Boolean,
    languageTag: String,
    incomingSharedUrl: String?,
    onConsumedSharedUrl: () -> Unit,
    oauthFeedbackMessage: String? = null,
    onConsumedOAuthFeedback: () -> Unit = {},
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val downloadViewModel: DownloadViewModel = viewModel(factory = DownloadViewModel.factory(repository))
    val clipStudioViewModel: ClipStudioViewModel = viewModel(
        factory = ClipStudioViewModel.factory(
            vidoraRepository = repository,
            studioRepository = studioRepository,
            aiService = aiService,
            clipTrimmer = clipTrimmer,
        ),
    )
    val queueViewModel: QueueViewModel = viewModel(factory = QueueViewModel.factory(repository))
    val libraryViewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(repository))
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(repository, studioRepository),
    )

    val queueState by queueViewModel.uiState.collectAsStateWithLifecycle()
    val userProfile by settingsViewModel.userProfile.collectAsStateWithLifecycle()

    LaunchedEffect(incomingSharedUrl) {
        if (!incomingSharedUrl.isNullOrBlank()) {
            downloadViewModel.applyExternalUrl(incomingSharedUrl, autoInspect = true)
            navController.navigate(DownloadRoute) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
            }
            onConsumedSharedUrl()
        }
    }

    LaunchedEffect(oauthFeedbackMessage) {
        if (!oauthFeedbackMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(oauthFeedbackMessage)
            onConsumedOAuthFeedback()
        }
    }

    val destinations = remember {
        listOf(
            TopLevelDestination(
                route = DownloadRoute,
                labelRes = R.string.nav_download,
                selectedIcon = Icons.Rounded.Download,
                unselectedIcon = Icons.Outlined.Download,
                testTag = "nav_download",
            ),
            TopLevelDestination(
                route = ClipsRoute,
                labelRes = R.string.nav_clips,
                selectedIcon = Icons.Rounded.AutoAwesome,
                unselectedIcon = Icons.Outlined.AutoAwesome,
                testTag = "nav_clips",
            ),
            TopLevelDestination(
                route = QueueRoute,
                labelRes = R.string.nav_queue,
                selectedIcon = Icons.Rounded.Downloading,
                unselectedIcon = Icons.Outlined.Downloading,
                testTag = "nav_queue",
                isQueue = true,
            ),
            TopLevelDestination(
                route = LibraryRoute,
                labelRes = R.string.nav_library,
                selectedIcon = Icons.Rounded.VideoLibrary,
                unselectedIcon = Icons.Outlined.VideoLibrary,
                testTag = "nav_library",
            ),
            TopLevelDestination(
                route = SettingsRoute,
                labelRes = R.string.nav_settings,
                selectedIcon = Icons.Rounded.Settings,
                unselectedIcon = Icons.Outlined.Settings,
                testTag = "nav_settings",
            ),
        )
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isPlayerRoute = currentDestination?.hasRoute<PlayerRoute>() == true

    val showSnackbar: (String) -> Unit = { message ->
        coroutineScope.launch {
            snackbarHostState.showSnackbar(message)
        }
    }

    val navigateToTopLevel: (Any) -> Unit = { target ->
        navController.navigate(target) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val updateSocialPermissions: (Boolean, Boolean, Boolean, Boolean) -> Unit =
        { allowTikTok, allowInstagram, allowFacebook, autoCopy ->
            settingsViewModel.updateSocialPermissions(
                allowTikTok = allowTikTok,
                allowInstagram = allowInstagram,
                allowFacebook = allowFacebook,
                autoCopyCaption = autoCopy,
            )
        }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = if (isPlayerRoute) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
            bottomBar = {
                if (!isPlayerRoute && !useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTopLevel(dest.route) },
                                modifier = Modifier.testTag(dest.testTag),
                                icon = {
                                    DestinationIcon(
                                        dest = dest,
                                        selected = selected,
                                        activeQueueCount = queueState.activeCount,
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (!isPlayerRoute && useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        header = {
                            VidoraLogoMark(
                                size = 38.dp,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        },
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTopLevel(dest.route) },
                                modifier = Modifier.testTag(dest.testTag),
                                icon = {
                                    DestinationIcon(
                                        dest = dest,
                                        selected = selected,
                                        activeQueueCount = queueState.activeCount,
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(dest.labelRes),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = DownloadRoute,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        composable<DownloadRoute> {
                            DownloadScreen(
                                viewModel = downloadViewModel,
                                isDarkTheme = isDarkTheme,
                                onToggleTheme = {
                                    settingsViewModel.setThemeMode(
                                        if (isDarkTheme) ThemeMode.LIGHT else ThemeMode.DARK,
                                    )
                                },
                                onNavigateToQueue = { navigateToTopLevel(QueueRoute) },
                                onNavigateToSettings = { navigateToTopLevel(SettingsRoute) },
                                onPlayVideo = { videoId -> navController.navigate(PlayerRoute(videoId)) },
                                onShowSnackbar = showSnackbar,
                            )
                        }

                        composable<ClipsRoute> {
                            ClipStudioScreen(
                                viewModel = clipStudioViewModel,
                                socialPublisher = socialPublisher,
                                languageTag = languageTag,
                                onShowSnackbar = showSnackbar,
                            )
                        }

                        composable<QueueRoute> {
                            QueueScreen(
                                viewModel = queueViewModel,
                                onPlayVideo = { videoId -> navController.navigate(PlayerRoute(videoId)) },
                            )
                        }

                        composable<LibraryRoute> {
                            LibraryScreen(
                                viewModel = libraryViewModel,
                                userProfile = userProfile,
                                socialPublisher = socialPublisher,
                                onUpdateSocialPermissions = updateSocialPermissions,
                                onPlayVideo = { videoId -> navController.navigate(PlayerRoute(videoId)) },
                                onCreateAiClips = { video ->
                                    clipStudioViewModel.selectLibraryVideo(video)
                                    navigateToTopLevel(ClipsRoute)
                                },
                                onNavigateToDownload = { navigateToTopLevel(DownloadRoute) },
                                onShowSnackbar = showSnackbar,
                            )
                        }

                        composable<SettingsRoute> {
                            SettingsScreen(
                                viewModel = settingsViewModel,
                                socialPublisher = socialPublisher,
                                onShowSnackbar = showSnackbar,
                            )
                        }

                        composable<PlayerRoute> { entry ->
                            val args = entry.toRoute<PlayerRoute>()
                            val playerViewModel: VideoPlayerViewModel = viewModel(
                                key = "player_${args.videoId}",
                                factory = VideoPlayerViewModel.factory(args.videoId, repository),
                            )
                            VideoPlayerScreen(
                                viewModel = playerViewModel,
                                userProfile = userProfile,
                                socialPublisher = socialPublisher,
                                onUpdateSocialPermissions = updateSocialPermissions,
                                onShowSnackbar = showSnackbar,
                                onNavigateBack = { navController.popBackStack() },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DestinationIcon(
    dest: TopLevelDestination,
    selected: Boolean,
    activeQueueCount: Int,
) {
    val icon = if (selected) dest.selectedIcon else dest.unselectedIcon
    if (dest.isQueue && activeQueueCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Text(activeQueueCount.coerceAtMost(99).toString())
                }
            },
        ) {
            Icon(imageVector = icon, contentDescription = null)
        }
    } else {
        Icon(imageVector = icon, contentDescription = null)
    }
}
