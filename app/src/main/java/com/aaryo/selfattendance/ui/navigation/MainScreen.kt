package com.aaryo.selfattendance.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.*
import com.aaryo.selfattendance.R
import com.aaryo.selfattendance.ui.calendar.CalendarScreen
import com.aaryo.selfattendance.ui.christmas.ChristmasColors
import com.aaryo.selfattendance.ui.christmas.ChristmasDecorationState
import com.aaryo.selfattendance.ui.christmas.ChristmasFairyLightsGarland
import com.aaryo.selfattendance.ui.christmas.ChristmasSnowfallOverlay
import com.aaryo.selfattendance.ui.christmas.SantaSleighOverlay
import com.aaryo.selfattendance.ui.dashboard.DashboardScreen
import com.aaryo.selfattendance.ui.profile.EditProfileScreen
import com.aaryo.selfattendance.ui.rewards.RewardsScreen
import com.aaryo.selfattendance.ui.settings.AboutScreen
import com.aaryo.selfattendance.ui.settings.ManageSubscriptionScreen
import com.aaryo.selfattendance.ui.settings.SettingsScreen
import com.aaryo.selfattendance.ui.salarycalculator.SalaryCalculatorScreen
import com.aaryo.selfattendance.ui.referral.ReferAndEarnScreen
import com.aaryo.selfattendance.ui.leaderboard.LeaderboardScreen
import com.aaryo.selfattendance.ads.AdsController
import com.aaryo.selfattendance.ads.BannerAdComposable

@Composable
fun MainScreen(
    notificationStartScreen: String? = null
) {
    val context = LocalContext.current
    remember(context) { ChristmasDecorationState.init(context); true }
    val isChristmasActive by ChristmasDecorationState.isEnabled.collectAsStateWithLifecycle()
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val navController = rememberNavController()

    val items = listOf(
        BottomItem(route = Routes.DASHBOARD,   title = stringResource(R.string.nav_home),        icon = Icons.Default.Home),
        BottomItem(route = Routes.CALENDAR,    title = stringResource(R.string.nav_calendar),    icon = Icons.Default.CalendarMonth),
        BottomItem(route = Routes.REWARDS,     title = stringResource(R.string.nav_rewards),     icon = Icons.Default.CardGiftcard),
        BottomItem(route = Routes.SETTINGS,    title = stringResource(R.string.nav_settings),    icon = Icons.Default.Settings)
    )

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    // Har screen change par banner aur native ad refresh karo.
    // onScreenChanged() internally guards against duplicate calls for the
    // same route, so recompositions that don't change the route are no-ops.
    LaunchedEffect(currentRoute) {
        currentRoute?.let { AdsController.onScreenChanged(it) }
    }

    LaunchedEffect(notificationStartScreen) {
        when (notificationStartScreen) {
            Routes.CALENDAR -> navController.navigate(Routes.CALENDAR) {
                popUpTo(Routes.DASHBOARD) { inclusive = false }
                launchSingleTop = true
            }
            Routes.SETTINGS -> navController.navigate(Routes.SETTINGS) {
                popUpTo(Routes.DASHBOARD) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
            Routes.DASHBOARD -> {
                navController.popBackStack(route = Routes.DASHBOARD, inclusive = false)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                Column {
                    // Banner ad sits directly above the bottom navigation bar.
                    // BannerAdView already refreshes itself on every screen change
                    // via AdsController.onScreenChanged() (throttled to once per
                    // 60s per AdMob policy) — no extra wiring needed here.
                    BannerAdComposable()
                    NavigationBar(
                        containerColor = if (isChristmasActive) {
                            if (isDarkTheme) Color(0xFF102019) else Color(0xFFF6FBF7)
                        } else {
                            NavigationBarDefaults.containerColor
                        }
                    ) {
                        val navItemColors = if (isChristmasActive) {
                            NavigationBarItemDefaults.colors(
                                selectedIconColor = if (isDarkTheme) ChristmasColors.GoldBright else ChristmasColors.PineDeep,
                                selectedTextColor = if (isDarkTheme) ChristmasColors.GoldBright else ChristmasColors.PineDeep,
                                indicatorColor = if (isDarkTheme) {
                                    ChristmasColors.Pine.copy(alpha = 0.28f)
                                } else {
                                    ChristmasColors.Pine.copy(alpha = 0.16f)
                                },
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            NavigationBarItemDefaults.colors()
                        }

                        items.forEach { item ->
                            NavigationBarItem(
                                selected = currentRoute == item.route,
                                onClick = {
                                    navController.navigate(item.route) {
                                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                                        launchSingleTop = true
                                        restoreState    = true
                                    }
                                },
                                icon  = { Icon(item.icon, contentDescription = item.title) },
                                label = { Text(item.title) },
                                colors = navItemColors
                            )
                        }
                    }
                }
            }
        ) { paddingValues ->
            NavHost(
                navController    = navController,
                startDestination = Routes.DASHBOARD,
                modifier         = Modifier
                    .padding(paddingValues)
                    .consumeWindowInsets(paddingValues)
            ) {
                composable(Routes.DASHBOARD)    { DashboardScreen(navController) }
                composable(Routes.CALENDAR)     { CalendarScreen(navController)  }
                composable(Routes.REWARDS)      { RewardsScreen(navController)   }
                composable(Routes.SETTINGS)     { SettingsScreen(navController)  }
                composable(Routes.MANAGE_SUBSCRIPTION) { ManageSubscriptionScreen(navController) }
                composable(Routes.ABOUT)        { AboutScreen(navController)     }
                composable(Routes.EDIT_PROFILE) { EditProfileScreen(navController) }

                composable(Routes.SALARY_CALCULATOR){ SalaryCalculatorScreen(navController) }

                composable(Routes.REFER_AND_EARN) { ReferAndEarnScreen(navController) }
                composable(Routes.LEADERBOARD)    { LeaderboardScreen(navController) }
                composable(Routes.PRIVACY_SETTINGS) { com.aaryo.selfattendance.ui.settings.PrivacySettingsScreen(navController) }
            }
        }

        // Pure Canvas overlays — never intercept touches or scroll gestures
        if (isChristmasActive) {
            ChristmasSnowfallOverlay(
                modifier = Modifier.fillMaxSize(),
                isDarkTheme = isDarkTheme
            )
            SantaSleighOverlay(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                topOffsetDp = 26f,
                isDarkTheme = isDarkTheme
            )
            ChristmasFairyLightsGarland(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
            )
        }
    }
}
