package com.example

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.animation.doOnEnd
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.model.ThemePreference
import com.example.ui.screens.AppsScreen
import com.example.ui.screens.ControlScreen
import com.example.ui.screens.ProfilesScreen
import com.example.ui.screens.SetupScreen
import com.example.ui.theme.NothingDistractsTheme
import com.example.ui.theme.NothingRed
import com.example.viewmodel.MainViewModel

const val ROUTE_CONTROL = "control"
const val ROUTE_APPS = "apps"
const val ROUTE_PROFILES = "profiles"
const val ROUTE_SETUP = "setup"

private data class NavDestinationItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Smooth native splash exit transition into the opening screen (Android 12+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashView ->
                val fadeOut = ObjectAnimator.ofFloat(splashView, View.ALPHA, 1f, 0f)
                val iconView = splashView.iconView
                val animators = buildList {
                    add(fadeOut)
                    if (iconView != null) {
                        add(ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.12f))
                        add(ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.12f))
                    }
                }
                AnimatorSet().apply {
                    interpolator = DecelerateInterpolator(1.6f)
                    duration = 260L
                    playTogether(animators)
                    doOnEnd { splashView.remove() }
                    start()
                }
            }
        }

        enableEdgeToEdge()
        setContent {
            NothingDistractsRoot()
        }
    }
}

@Composable
fun NothingDistractsRoot(
    viewModel: MainViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissionsAndEngines()
    }

    val useDarkIcons = when (uiState.persisted.themePreference) {
        ThemePreference.DARK -> false
        ThemePreference.LIGHT -> true
        ThemePreference.SYSTEM -> !isSystemInDarkTheme()
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? ComponentActivity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = useDarkIcons
                controller.isAppearanceLightNavigationBars = useDarkIcons
            }
        }
    }

    NothingDistractsTheme(themePreference = uiState.persisted.themePreference) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route ?: ROUTE_CONTROL

        val isSilenced = uiState.persisted.isSilenced
        val navItems = listOf(
            NavDestinationItem(
                route = ROUTE_CONTROL,
                labelRes = R.string.nav_control,
                selectedIcon = if (isSilenced) Icons.Rounded.NotificationsOff else Icons.Rounded.Notifications,
                unselectedIcon = if (isSilenced) Icons.Rounded.NotificationsOff else Icons.Outlined.Notifications,
                testTag = "nav_control"
            ),
            NavDestinationItem(
                route = ROUTE_APPS,
                labelRes = R.string.nav_apps,
                selectedIcon = Icons.Rounded.Apps,
                unselectedIcon = Icons.Outlined.Apps,
                testTag = "nav_apps"
            ),
            NavDestinationItem(
                route = ROUTE_PROFILES,
                labelRes = R.string.nav_profiles,
                selectedIcon = Icons.Rounded.Layers,
                unselectedIcon = Icons.Outlined.Layers,
                testTag = "nav_profiles"
            ),
            NavDestinationItem(
                route = ROUTE_SETUP,
                labelRes = R.string.nav_setup,
                selectedIcon = Icons.Rounded.Settings,
                unselectedIcon = Icons.Outlined.Settings,
                testTag = "nav_setup"
            )
        )

        val navigateToTab: (String) -> Unit = { route ->
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.background,
                            tonalElevation = 0.dp
                        ) {
                            navItems.forEach { item ->
                                val selected = currentRoute == item.route
                                val accentColor = if (item.route == ROUTE_CONTROL && isSilenced) {
                                    NothingRed
                                } else {
                                    MaterialTheme.colorScheme.onBackground
                                }
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(item.route) },
                                    icon = {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                contentDescription = stringResource(item.labelRes),
                                                modifier = Modifier.size(22.dp)
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Box(
                                                modifier = Modifier
                                                    .size(4.dp)
                                                    .clip(CircleShape)
                                                    .background(if (selected) accentColor else Color.Transparent)
                                            )
                                        }
                                    },
                                    label = null,
                                    alwaysShowLabel = false,
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = accentColor,
                                        indicatorColor = Color.Transparent,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    ),
                                    modifier = Modifier.testTag(item.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.background
                        ) {
                            navItems.forEach { item ->
                                val selected = currentRoute == item.route
                                val accentColor = if (item.route == ROUTE_CONTROL && isSilenced) {
                                    NothingRed
                                } else {
                                    MaterialTheme.colorScheme.onBackground
                                }
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(item.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = stringResource(item.labelRes),
                                            modifier = Modifier.size(22.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(item.labelRes),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = accentColor,
                                        selectedTextColor = accentColor,
                                        indicatorColor = Color.Transparent,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(item.testTag)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_CONTROL,
                            enterTransition = { fadeIn(animationSpec = tween(180)) },
                            exitTransition = { fadeOut(animationSpec = tween(140)) }
                        ) {
                            composable(ROUTE_CONTROL) {
                                ControlScreen(
                                    uiState = uiState,
                                    onToggleSilence = {
                                        viewModel.toggleMasterSilence(
                                            onNeedPickApps = { navigateToTab(ROUTE_APPS) }
                                        )
                                    },
                                    onSelectAlways = {
                                        viewModel.startAlwaysSilence(
                                            onNeedPickApps = { navigateToTab(ROUTE_APPS) }
                                        )
                                    },
                                    onStartFocusTimer = { mins ->
                                        viewModel.startFocusTimer(
                                            minutes = mins,
                                            onNeedPickApps = { navigateToTab(ROUTE_APPS) }
                                        )
                                    },
                                    onCancelFocusTimer = { viewModel.cancelFocusTimer() },
                                    onSwitchProfile = { id -> viewModel.switchProfile(id) },
                                    onOpenApps = { navigateToTab(ROUTE_APPS) },
                                    onOpenSetup = { navigateToTab(ROUTE_SETUP) },
                                    onOpenPermissionPrompt = { viewModel.openPermissionPrompt() },
                                    onDismissPermissionPrompt = { viewModel.dismissPermissionPrompt() },
                                    onDismissBanner = { viewModel.dismissBanner() }
                                )
                            }
                            composable(ROUTE_APPS) {
                                AppsScreen(
                                    uiState = uiState,
                                    cachedIconLoader = { pkg -> viewModel.getCachedAppIcon(pkg) },
                                    asyncIconLoader = { pkg -> viewModel.loadAppIcon(pkg) },
                                    onSearchChange = { viewModel.updateSearchQuery(it) },
                                    onFilterChange = { viewModel.updateAppFilter(it) },
                                    onToggleApp = { viewModel.toggleAppSelection(it) },
                                    onSelectAllVisible = { viewModel.selectAllVisibleApps() },
                                    onSelectSocialOnly = { viewModel.selectDetectedSocialAppsOnly() },
                                    onClearSelection = { viewModel.clearAllSelectedApps() }
                                )
                            }
                            composable(ROUTE_PROFILES) {
                                ProfilesScreen(
                                    uiState = uiState,
                                    onSwitchProfile = { id -> viewModel.switchProfile(id) },
                                    onCreateProfile = { name, copy -> viewModel.createProfile(name, copy) },
                                    onDeleteProfile = { viewModel.deleteProfile(it) },
                                    onEditApps = { navigateToTab(ROUTE_APPS) }
                                )
                            }
                            composable(ROUTE_SETUP) {
                                SetupScreen(
                                    uiState = uiState,
                                    onToggleMuteVibration = { enabled ->
                                        viewModel.setMuteVibrationWithDnd(enabled)
                                    },
                                    onThemeChange = { viewModel.setThemePreference(it) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
