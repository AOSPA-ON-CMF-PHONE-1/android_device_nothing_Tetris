/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.anshuman.aospa.orgupdate.ui.navigation

import android.net.Uri
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.anshuman.aospa.orgupdate.core.AppDrawerToggle
import com.anshuman.aospa.orgupdate.core.AvatarImageLoader
import com.anshuman.aospa.orgupdate.data.prefs.SyncPreferencesStore
import com.anshuman.aospa.orgupdate.repository.OrgSyncWorker
import com.anshuman.aospa.orgupdate.repository.OrgUpdatesRepository
import com.anshuman.aospa.orgupdate.ui.about.AboutScreen
import com.anshuman.aospa.orgupdate.ui.about.AboutViewModel
import com.anshuman.aospa.orgupdate.ui.commit.CommitDetailScreen
import com.anshuman.aospa.orgupdate.ui.commit.CommitDetailViewModel
import com.anshuman.aospa.orgupdate.ui.components.ExpressiveFloatingNavPill
import com.anshuman.aospa.orgupdate.ui.components.TopLevelTab
import com.anshuman.aospa.orgupdate.ui.home.HomeScreen
import com.anshuman.aospa.orgupdate.ui.home.HomeViewModel
import com.anshuman.aospa.orgupdate.ui.repos.RepoDetailScreen
import com.anshuman.aospa.orgupdate.ui.repos.RepoDetailViewModel
import com.anshuman.aospa.orgupdate.ui.repos.RepositoriesScreen
import com.anshuman.aospa.orgupdate.ui.repos.RepositoriesViewModel
import com.anshuman.aospa.orgupdate.ui.settings.SettingsBottomSheet
import kotlinx.coroutines.launch

private object Routes {
    const val HOME = "home"
    const val REPOSITORIES = "repositories"
    const val ABOUT = "about"
    const val REPO_DETAIL = "repo/{repoName}"
    const val COMMIT_DETAIL = "commit/{repoName}/{sha}"

    fun repoDetail(repoName: String): String = "repo/${Uri.encode(repoName)}"
    fun commitDetail(repoName: String, sha: String): String =
        "commit/${Uri.encode(repoName)}/${Uri.encode(sha)}"
}

@Composable
fun OrgUpdatesApp(
    repository: OrgUpdatesRepository,
    prefs: SyncPreferencesStore,
    imageLoader: AvatarImageLoader,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val useRail = LocalConfiguration.current.screenWidthDp >= 840
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val settings by prefs.settings.collectAsState(initial = com.anshuman.aospa.orgupdate.domain.model.SyncSettings())
    val syncStatus by repository.syncStatus.collectAsState()
    var showSettingsSheet by remember { mutableStateOf(false) }
    var hideFromAppDrawer by remember {
        mutableStateOf(AppDrawerToggle.isHiddenFromLauncher(context))
    }

    val homeViewModel: HomeViewModel = viewModel(
        factory = simpleFactory { HomeViewModel(repository, prefs) },
    )
    val reposViewModel: RepositoriesViewModel = viewModel(
        factory = simpleFactory { RepositoriesViewModel(repository) },
    )
    val aboutViewModel: AboutViewModel = viewModel(
        factory = simpleFactory { AboutViewModel(repository) },
    )

    val homeListState = rememberLazyListState()
    val reposListState = rememberLazyListState()
    val aboutListState = rememberLazyListState()

    val currentTopLevelTab: TopLevelTab? = when (currentRoute) {
        Routes.HOME -> TopLevelTab.HOME
        Routes.REPOSITORIES -> TopLevelTab.REPOSITORIES
        Routes.ABOUT -> TopLevelTab.ABOUT
        else -> null
    }

    var pillVisible by remember { mutableStateOf(true) }
    val activeListState = when (currentTopLevelTab) {
        TopLevelTab.HOME -> homeListState
        TopLevelTab.REPOSITORIES -> reposListState
        TopLevelTab.ABOUT -> aboutListState
        null -> null
    }

    LaunchedEffect(activeListState) {
        pillVisible = true
        val state = activeListState ?: return@LaunchedEffect
        var prevIndex = state.firstVisibleItemIndex
        var prevOffset = state.firstVisibleItemScrollOffset
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collect { (idx, offset) ->
                val scrollingDown = idx > prevIndex || (idx == prevIndex && offset > prevOffset + 28)
                val scrollingUp = idx < prevIndex || (idx == prevIndex && offset < prevOffset - 20)
                when {
                    idx == 0 && offset < 24 -> pillVisible = true
                    scrollingDown -> pillVisible = false
                    scrollingUp -> pillVisible = true
                }
                prevIndex = idx
                prevOffset = offset
            }
    }

    fun navigateToTopLevel(tab: TopLevelTab) {
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val navContent: @Composable (Modifier) -> Unit = { modifier ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = modifier,
            enterTransition = { fadeIn(animationSpec = tween(220)) },
            exitTransition = { fadeOut(animationSpec = tween(180)) },
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    viewModel = homeViewModel,
                    imageLoader = imageLoader,
                    onCommitClick = { repo, sha ->
                        navController.navigate(Routes.commitDetail(repo, sha))
                    },
                    onRepoClick = { repo ->
                        navController.navigate(Routes.repoDetail(repo))
                    },
                    onOpenSettings = { showSettingsSheet = true },
                    listState = homeListState,
                )
            }

            composable(Routes.REPOSITORIES) {
                RepositoriesScreen(
                    viewModel = reposViewModel,
                    onRepoClick = { repo ->
                        navController.navigate(Routes.repoDetail(repo))
                    },
                    listState = reposListState,
                )
            }

            composable(Routes.ABOUT) {
                AboutScreen(
                    viewModel = aboutViewModel,
                    imageLoader = imageLoader,
                    onOpenSettings = { showSettingsSheet = true },
                    listState = aboutListState,
                )
            }

            composable(
                route = Routes.REPO_DETAIL,
                arguments = listOf(navArgument("repoName") { type = NavType.StringType }),
                enterTransition = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(260),
                    ) + fadeIn(tween(200))
                },
                popExitTransition = {
                    slideOutOfContainer(
                        AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(240),
                    ) + fadeOut(tween(180))
                },
            ) { entry ->
                val repoName = Uri.decode(entry.arguments?.getString("repoName").orEmpty())
                val vm: RepoDetailViewModel = viewModel(
                    key = "repo:$repoName",
                    factory = simpleFactory { RepoDetailViewModel(repoName, repository) },
                )
                RepoDetailScreen(
                    viewModel = vm,
                    imageLoader = imageLoader,
                    onBack = { navController.popBackStack() },
                    onCommitClick = { repo, sha ->
                        navController.navigate(Routes.commitDetail(repo, sha))
                    },
                )
            }

            composable(
                route = Routes.COMMIT_DETAIL,
                arguments = listOf(
                    navArgument("repoName") { type = NavType.StringType },
                    navArgument("sha") { type = NavType.StringType },
                ),
                enterTransition = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(260),
                    ) + fadeIn(tween(200))
                },
                popExitTransition = {
                    slideOutOfContainer(
                        AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(240),
                    ) + fadeOut(tween(180))
                },
            ) { entry ->
                val repoName = Uri.decode(entry.arguments?.getString("repoName").orEmpty())
                val sha = Uri.decode(entry.arguments?.getString("sha").orEmpty())
                val vm: CommitDetailViewModel = viewModel(
                    key = "commit:$repoName:$sha",
                    factory = simpleFactory { CommitDetailViewModel(repoName, sha, repository) },
                )
                CommitDetailScreen(
                    viewModel = vm,
                    imageLoader = imageLoader,
                    onBack = { navController.popBackStack() },
                    onRepoClick = { repo ->
                        navController.navigate(Routes.repoDetail(repo))
                    },
                    onParentCommitClick = { repo, parentSha ->
                        navController.navigate(Routes.commitDetail(repo, parentSha))
                    },
                )
            }
        }
    }

    if (useRail && currentTopLevelTab != null) {
        Row(modifier = Modifier.fillMaxSize()) {
            WideNavigationRail(
                colors = WideNavigationRailDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                modifier = Modifier
                    .fillMaxHeight()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                TopLevelTab.entries.forEach { tab ->
                    val selected = tab == currentTopLevelTab
                    WideNavigationRailItem(
                        selected = selected,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            navigateToTopLevel(tab)
                        },
                        icon = {
                            Icon(
                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = tab.label,
                            )
                        },
                        label = { Text(tab.label) },
                        railExpanded = false,
                    )
                }
            }
            navContent(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            navContent(Modifier.fillMaxSize())

            if (currentTopLevelTab != null) {
                ExpressiveFloatingNavPill(
                    selectedTab = currentTopLevelTab,
                    visible = pillVisible,
                    onSelect = ::navigateToTopLevel,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
                )
            }
        }
    }

    if (showSettingsSheet) {
        SettingsBottomSheet(
            settings = settings,
            rateLimit = syncStatus.rateLimit,
            hideFromAppDrawer = hideFromAppDrawer,
            onToggleHideFromAppDrawer = { hidden ->
                hideFromAppDrawer = hidden
                AppDrawerToggle.setHiddenFromLauncher(context, hidden)
            },
            onSelectTheme = { mode ->
                scope.launch { prefs.setThemeMode(mode) }
            },
            onToggleDynamicColors = { enabled ->
                scope.launch { prefs.setDynamicColors(enabled) }
            },
            onSelectIntervalMinutes = { mins ->
                scope.launch {
                    prefs.setRefreshIntervalMinutes(mins)
                    OrgSyncWorker.schedule(context, mins)
                }
            },
            onSaveToken = { token ->
                scope.launch {
                    prefs.setAuthToken(token)
                    repository.clearEtagCache()
                    repository.syncOrganization(forceIgnoreEtag = true)
                }
            },
            onDismiss = { showSettingsSheet = false },
        )
    }
}

private inline fun <reified VM : ViewModel> simpleFactory(
    crossinline create: () -> VM,
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
}
