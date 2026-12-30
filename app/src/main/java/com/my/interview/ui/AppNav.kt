package com.my.interview.ui

import android.widget.Toast
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.my.interview.ExamApp
import com.my.interview.ui.config.ConfigScreen
import com.my.interview.ui.prompts.PromptsScreen
import com.my.interview.ui.exam.ExamScreen
import com.my.interview.ui.exam.ExamViewModel
import com.my.interview.ui.home.HomeScreen
import com.my.interview.ui.results.ResultDetailScreen
import com.my.interview.ui.results.ResultsScreen

object Routes {
    const val HOME = "home"
    const val PROMPTS = "home/prompts"
    const val CONFIG = "home/config"
    const val EXAM = "exam"
    const val RESULTS = "results"
    const val RESULT_DETAIL = "results/{id}"

    fun resultDetail(id: Long) = "results/$id"
}

enum class TopTab(val route: String, val label: String, val icon: ImageVector) {
    HOME(Routes.HOME, "Home", Icons.Rounded.Home),
    EXAM(Routes.EXAM, "Exam", Icons.Rounded.CameraAlt),
    RESULTS(Routes.RESULTS, "Results", Icons.Rounded.History),
}

@Composable
fun InterviewApp() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val container = (context.applicationContext as ExamApp).container
    // Lives as long as the activity, so a running cycle survives switching tabs.
    val examVm: ExamViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ExamViewModel(container.settingsStore, container.promptRepository, container.examCycle, container.webHost) }
        },
    )
    LaunchedEffect(examVm) {
        examVm.toasts.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    // Loads prompts once at start so a fresh install gets its default (first) prompt without opening Prompts.
    LaunchedEffect(Unit) { container.promptRepository.refresh() }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val showBottomBar = TopTab.entries.any { tab -> destination?.route == tab.route }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    TopTab.entries.forEach { tab ->
                        val selected = destination?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(22.dp)) },
                            label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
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
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    onOpenPrompts = { navController.navigate(Routes.PROMPTS) },
                    onOpenConfig = { navController.navigate(Routes.CONFIG) },
                )
            }
            composable(Routes.PROMPTS) { PromptsScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.CONFIG) { ConfigScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.EXAM) { ExamScreen(examVm) }
            composable(Routes.RESULTS) { ResultsScreen(onOpen = { id -> navController.navigate(Routes.resultDetail(id)) }) }
            composable(
                route = Routes.RESULT_DETAIL,
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                ResultDetailScreen(id = entry.arguments?.getLong("id") ?: 0L, onBack = { navController.popBackStack() })
            }
        }
    }
}
