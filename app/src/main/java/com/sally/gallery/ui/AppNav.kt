package com.sally.gallery.ui

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

private const val HOME = "home"
private const val SEARCH = "search"

@Composable
fun AppNav() {
    val nav = rememberNavController()
    val route = nav.currentBackStackEntryAsState().value?.destination?.route.orEmpty()
    val onTabs = route == HOME || route.startsWith(SEARCH)

    Scaffold(
        bottomBar = {
            if (onTabs) {
                NavigationBar {
                    NavigationBarItem(
                        selected = route == HOME,
                        onClick = {
                            nav.navigate(HOME) {
                                popUpTo(HOME) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                        label = { Text("Beranda") },
                    )
                    NavigationBarItem(
                        selected = route.startsWith(SEARCH),
                        onClick = {
                            nav.navigate("$SEARCH?q=") {
                                popUpTo(HOME) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        label = { Text("Cari") },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = HOME,
            modifier = Modifier.padding(padding),
        ) {
            composable(HOME) {
                FeedScreen(
                    onPost = { id -> nav.navigate("viewer/$id") },
                    onSearch = { nav.navigate("$SEARCH?q=") { launchSingleTop = true } },
                )
            }

            composable(
                route = "$SEARCH?q={q}",
                arguments = listOf(navArgument("q") {
                    type = NavType.StringType
                    defaultValue = ""
                }),
            ) { entry ->
                SearchScreen(
                    initialQuery = entry.arguments?.getString("q").orEmpty(),
                    onPost = { id -> nav.navigate("viewer/$id") },
                )
            }

            composable(
                route = "viewer/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
            ) { entry ->
                ViewerScreen(
                    postId = entry.arguments?.getLong("id") ?: return@composable,
                    onBack = { nav.popBackStack() },
                    onTagClick = { tag -> nav.navigate("$SEARCH?q=${Uri.encode(tag)}") },
                )
            }
        }
    }
}
