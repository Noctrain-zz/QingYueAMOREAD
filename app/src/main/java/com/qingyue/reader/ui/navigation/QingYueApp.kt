package com.qingyue.reader.ui.navigation

import android.app.Activity
import android.net.Uri
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.qingyue.reader.QingYueApplication
import com.qingyue.reader.data.local.UserPreferences
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.model.SourceIds
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.BrandSplashOverlay
import com.qingyue.reader.ui.components.CloudflareVerifyOverlay
import com.qingyue.reader.ui.components.ContinueReadingBar
import com.qingyue.reader.ui.screens.AuthorBooksScreen
import com.qingyue.reader.ui.screens.BookDetailScreen
import com.qingyue.reader.ui.screens.BrowseScreen
import com.qingyue.reader.ui.screens.DiscoverScreen
import com.qingyue.reader.ui.screens.HistoryScreen
import com.qingyue.reader.ui.screens.ReaderScreen
import com.qingyue.reader.ui.screens.SearchScreen
import com.qingyue.reader.ui.screens.SettingsScreen
import com.qingyue.reader.ui.theme.LocalAppleColors
import com.qingyue.reader.ui.theme.QingYueTheme

private object Routes {
    const val DISCOVER = "discover"
    const val BROWSE = "browse"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val SEARCH = "search"
    const val BOOK_DETAIL = "book/{bookId}"
    const val AUTHOR = "author?id={id}&name={name}&source={source}"
    const val READER = "reader/{bookId}/{chapterId}?restore={restore}"

    fun bookDetail(bookId: String) = "book/${Uri.encode(bookId)}"
    fun author(authorId: String?, authorName: String, sourceKind: SiteSourceKind? = null): String {
        val safeId = Uri.encode(authorId.orEmpty())
        val safeName = Uri.encode(authorName)
        val safeSource = Uri.encode(sourceKind?.id.orEmpty())
        return "author?id=$safeId&name=$safeName&source=$safeSource"
    }

    fun reader(bookId: String, chapterId: String, restore: Boolean) =
        "reader/${Uri.encode(bookId)}/${Uri.encode(chapterId)}?restore=$restore"
}

private data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val BottomTabs = listOf(
    BottomTab(Routes.DISCOVER, "发现", Icons.Rounded.Explore),
    BottomTab(Routes.BROWSE, "书库", Icons.Rounded.AutoStories),
    BottomTab(Routes.HISTORY, "足迹", Icons.Rounded.History),
    BottomTab(Routes.SETTINGS, "设置", Icons.Rounded.Settings)
)

@Composable
fun QingYueApp(
    repository: BookRepository,
    showInitialSplash: Boolean = false
) {
    val prefsOrNull by repository.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = null)
    val prefs = prefsOrNull ?: UserPreferences()
    val pendingChallenge by repository.pendingChallenge.collectAsStateWithLifecycle()
    var splashVisible by remember { mutableStateOf(showInitialSplash) }

    QingYueTheme(appThemeMode = prefs.appThemeMode) {
        val colors = LocalAppleColors.current
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        val latestHistory by repository.observeLatestHistory().collectAsStateWithLifecycle(initialValue = null)
        var browseInitialCategory by rememberSaveable { mutableStateOf("") }
        var browseInitialOrder by rememberSaveable { mutableStateOf("0") }
        var browseNavVersion by rememberSaveable { mutableIntStateOf(0) }
        var discoverScrollTopSignal by rememberSaveable { mutableIntStateOf(0) }
        var browseScrollTopSignal by rememberSaveable { mutableIntStateOf(0) }
        var historyScrollTopSignal by rememberSaveable { mutableIntStateOf(0) }
        var settingsScrollTopSignal by rememberSaveable { mutableIntStateOf(0) }
        var continueBarDismissed by remember { mutableStateOf(false) }

        val isTopLevelTab = currentRoute in setOf(
            Routes.DISCOVER,
            Routes.BROWSE,
            Routes.HISTORY,
            Routes.SETTINGS
        )
        val isReaderRoute = currentRoute?.startsWith("reader/") == true
        val context = LocalContext.current
        val view = LocalView.current

        LaunchedEffect(splashVisible, pendingChallenge != null) {
            if (!splashVisible && pendingChallenge == null && !continueBarDismissed) {
                val app = context.applicationContext as? QingYueApplication
                val remaining = app?.getOrStartContinueBarRemainingMs(10_000L) ?: 10_000L
                if (remaining <= 0L) {
                    continueBarDismissed = true
                } else {
                    kotlinx.coroutines.delay(remaining)
                    continueBarDismissed = true
                }
            }
        }

        // 避免首帧默认值误清 FLAG_SECURE 与动画期间每帧重复写 Window/Insets
        LaunchedEffect(prefsOrNull != null, prefs.privacyBlurEnabled) {
            if (prefsOrNull == null) return@LaunchedEffect
            val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
            if (prefs.privacyBlurEnabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        LaunchedEffect(splashVisible, isReaderRoute, pendingChallenge != null, colors.isDark) {
            val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
            val controller = WindowCompat.getInsetsController(window, view)
            when {
                splashVisible -> {
                    controller.isAppearanceLightStatusBars = false
                    controller.isAppearanceLightNavigationBars = false
                }
                pendingChallenge != null -> {
                    controller.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                    controller.isAppearanceLightStatusBars = !colors.isDark
                    controller.isAppearanceLightNavigationBars = !colors.isDark
                }
                !isReaderRoute -> {
                    controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    controller.isAppearanceLightStatusBars = !colors.isDark
                    controller.isAppearanceLightNavigationBars = !colors.isDark
                }
            }
        }

        val navBarBottomInset = androidx.compose.foundation.layout.WindowInsets.navigationBars
            .asPaddingValues()
            .calculateBottomPadding()
        val showContinueBar = isTopLevelTab && latestHistory != null && !continueBarDismissed
        val bottomInsetPadding by animateDpAsState(
            targetValue = when {
                isTopLevelTab && showContinueBar -> 142.dp + navBarBottomInset
                isTopLevelTab -> 64.dp + navBarBottomInset
                else -> 0.dp
            },
            animationSpec = tween(260),
            label = "bottomInsetPadding"
        )

        fun switchTab(route: String) {
            if (route == Routes.DISCOVER && currentRoute == Routes.DISCOVER) {
                discoverScrollTopSignal++
                return
            }
            if (route == Routes.BROWSE && currentRoute == Routes.BROWSE) {
                browseScrollTopSignal++
                return
            }
            if (route == Routes.HISTORY && currentRoute == Routes.HISTORY) {
                historyScrollTopSignal++
                return
            }
            if (route == Routes.SETTINGS && currentRoute == Routes.SETTINGS) {
                settingsScrollTopSignal++
                return
            }
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        fun openAuthorPage(authorId: String?, authorName: String, sourceKind: SiteSourceKind? = null) {
            if (authorId.isNullOrBlank() && authorName.isBlank()) return
            navController.navigate(Routes.author(authorId, authorName, sourceKind))
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.background)
                    .then(if (!isReaderRoute) Modifier.statusBarsPadding() else Modifier)
            ) {
            NavHost(
                navController = navController,
                startDestination = Routes.DISCOVER,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { fadeIn(animationSpec = tween(220)) },
                exitTransition = { fadeOut(animationSpec = tween(180)) },
                popEnterTransition = { fadeIn(animationSpec = tween(220)) },
                popExitTransition = { fadeOut(animationSpec = tween(180)) }
            ) {
                composable(Routes.DISCOVER) {
                    DiscoverScreen(
                        repository = repository,
                        bottomInsetPadding = bottomInsetPadding,
                        scrollToTopSignal = discoverScrollTopSignal,
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onOpenBook = { bookId -> navController.navigate(Routes.bookDetail(bookId)) },
                        onOpenAuthor = { aId, aName ->
                            openAuthorPage(
                                aId,
                                aName,
                                if (!aId.isNullOrBlank()) SiteSourceKind.BACKUP_LEGACY else prefs.activeSourceKind
                            )
                        },
                        onOpenBrowseCategory = { catId, order ->
                            browseInitialCategory = catId
                            browseInitialOrder = order
                            browseNavVersion++
                            switchTab(Routes.BROWSE)
                        },
                        onOpenSettings = { switchTab(Routes.SETTINGS) }
                    )
                }

                composable(Routes.BROWSE) {
                    BrowseScreen(
                        repository = repository,
                        initialCategoryId = browseInitialCategory,
                        initialOrder = browseInitialOrder,
                        browseNavVersion = browseNavVersion,
                        bottomInsetPadding = bottomInsetPadding,
                        scrollToTopSignal = browseScrollTopSignal,
                        onOpenBook = { bookId -> navController.navigate(Routes.bookDetail(bookId)) },
                        onOpenAuthor = { aId, aName ->
                            openAuthorPage(
                                aId,
                                aName,
                                if (!aId.isNullOrBlank()) SiteSourceKind.BACKUP_LEGACY else prefs.activeSourceKind
                            )
                        },
                        onOpenSettings = { switchTab(Routes.SETTINGS) }
                    )
                }

                composable(Routes.HISTORY) {
                    HistoryScreen(
                        repository = repository,
                        bottomInsetPadding = bottomInsetPadding,
                        scrollToTopSignal = historyScrollTopSignal,
                        onContinueReading = { item ->
                            navController.navigate(
                                Routes.reader(item.bookId, item.lastChapterId, restore = true)
                            )
                        },
                        onOpenBook = { bookId -> navController.navigate(Routes.bookDetail(bookId)) },
                        onOpenAuthor = { aId, aName, sourceKind -> openAuthorPage(aId, aName, sourceKind) }
                    )
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        repository = repository,
                        bottomInsetPadding = bottomInsetPadding,
                        scrollToTopSignal = settingsScrollTopSignal
                    )
                }

                composable(
                    route = Routes.SEARCH,
                    enterTransition = {
                        slideInHorizontally(animationSpec = tween(260)) { it / 3 } + fadeIn(tween(220))
                    },
                    exitTransition = { fadeOut(tween(180)) },
                    popEnterTransition = { fadeIn(tween(200)) },
                    popExitTransition = {
                        slideOutHorizontally(animationSpec = tween(240)) { it / 3 } + fadeOut(tween(180))
                    }
                ) {
                    SearchScreen(
                        repository = repository,
                        onBack = { navController.popBackStack() },
                        onOpenBook = { bookId -> navController.navigate(Routes.bookDetail(bookId)) },
                        onOpenAuthor = { aId, aName ->
                            openAuthorPage(
                                aId,
                                aName,
                                if (!aId.isNullOrBlank()) SiteSourceKind.BACKUP_LEGACY else prefs.activeSourceKind
                            )
                        }
                    )
                }

                composable(
                    route = Routes.AUTHOR,
                    arguments = listOf(
                        navArgument("id") {
                            type = NavType.StringType
                            defaultValue = ""
                        },
                        navArgument("name") {
                            type = NavType.StringType
                            defaultValue = ""
                        },
                        navArgument("source") {
                            type = NavType.StringType
                            defaultValue = ""
                        }
                    ),
                    enterTransition = {
                        slideInHorizontally(animationSpec = tween(260)) { it / 3 } + fadeIn(tween(220))
                    },
                    exitTransition = { fadeOut(tween(180)) },
                    popEnterTransition = { fadeIn(tween(200)) },
                    popExitTransition = {
                        slideOutHorizontally(animationSpec = tween(240)) { it / 3 } + fadeOut(tween(180))
                    }
                ) { entry ->
                    val authorId = entry.arguments?.getString("id")?.takeIf { it.isNotBlank() }
                    val authorName = entry.arguments?.getString("name").orEmpty()
                    val sourceRaw = entry.arguments?.getString("source")?.takeIf { it.isNotBlank() }
                    val resolvedSource = sourceRaw?.let { SiteSourceKind.fromId(it) }
                    AuthorBooksScreen(
                        authorId = authorId,
                        authorName = authorName,
                        sourceKind = resolvedSource,
                        repository = repository,
                        onBack = { navController.popBackStack() },
                        onOpenBook = { bookId -> navController.navigate(Routes.bookDetail(bookId)) },
                        onOpenSettings = { switchTab(Routes.SETTINGS) }
                    )
                }

                composable(
                    route = Routes.BOOK_DETAIL,
                    arguments = listOf(navArgument("bookId") { type = NavType.StringType }),
                    enterTransition = {
                        slideInHorizontally(animationSpec = tween(260)) { it / 3 } + fadeIn(tween(220))
                    },
                    exitTransition = { fadeOut(tween(180)) },
                    popEnterTransition = { fadeIn(tween(200)) },
                    popExitTransition = {
                        slideOutHorizontally(animationSpec = tween(240)) { it / 3 } + fadeOut(tween(180))
                    }
                ) { entry ->
                    val bookId = entry.arguments?.getString("bookId").orEmpty()
                    BookDetailScreen(
                        bookId = bookId,
                        repository = repository,
                        onBack = { navController.popBackStack() },
                        onStartReading = { bId, cId, restore ->
                            navController.navigate(Routes.reader(bId, cId, restore))
                        },
                        onOpenAuthor = { aId, aName ->
                            openAuthorPage(aId, aName, SourceIds.kindOf(bookId))
                        },
                        onOpenBook = { nextBookId -> navController.navigate(Routes.bookDetail(nextBookId)) },
                        onOpenSettings = { switchTab(Routes.SETTINGS) }
                    )
                }

                composable(
                    route = Routes.READER,
                    arguments = listOf(
                        navArgument("bookId") { type = NavType.StringType },
                        navArgument("chapterId") { type = NavType.StringType },
                        navArgument("restore") {
                            type = NavType.BoolType
                            defaultValue = false
                        }
                    ),
                    enterTransition = {
                        slideInHorizontally(animationSpec = tween(260)) { it / 3 } + fadeIn(tween(220))
                    },
                    exitTransition = { fadeOut(tween(180)) },
                    popEnterTransition = { fadeIn(tween(200)) },
                    popExitTransition = {
                        slideOutHorizontally(animationSpec = tween(240)) { it / 3 } + fadeOut(tween(180))
                    }
                ) { entry ->
                    val bookId = entry.arguments?.getString("bookId").orEmpty()
                    val chapterId = entry.arguments?.getString("chapterId").orEmpty()
                    val restore = entry.arguments?.getBoolean("restore") ?: false
                    ReaderScreen(
                        bookId = bookId,
                        initialChapterId = chapterId,
                        restoreSavedOffset = restore,
                        repository = repository,
                        onBack = { navController.popBackStack() }
                    )
                }
            }

            if (isTopLevelTab) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                ) {
                    AnimatedVisibility(
                        visible = showContinueBar,
                        enter = fadeIn(tween(220)) + slideInVertically { it },
                        exit = fadeOut(tween(260)) + slideOutVertically(animationSpec = tween(280)) { it }
                    ) {
                        latestHistory?.let { item ->
                            ContinueReadingBar(
                                history = item,
                                onClick = {
                                    navController.navigate(
                                        Routes.reader(item.bookId, item.lastChapterId, restore = true)
                                    )
                                }
                            )
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = colors.separator)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.navBarGlass)
                            .navigationBarsPadding()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BottomTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            val tint = if (selected) colors.accent else colors.secondaryText
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { switchTab(tab.route) }
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = tint,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = tab.label,
                                    color = tint,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
            }

            pendingChallenge?.let { challenge ->
                CloudflareVerifyOverlay(
                    targetUrl = challenge.url,
                    effectiveUserAgent = repository.getEffectiveUserAgent(),
                    onVerified = { verifiedUrl, verifiedHtml ->
                        repository.onChallengeVerified(verifiedUrl, verifiedHtml)
                    },
                    onDismiss = { repository.dismissChallenge() }
                )
            }

            if (splashVisible) {
                BrandSplashOverlay(onFinished = { splashVisible = false })
            }
        }
    }
}
