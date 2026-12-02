package com.sally.gallery.ui

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.sally.gallery.kit.Kit

private const val HOME_ROUTE = "home?q={q}"
private const val DOWNLOADS_ROUTE = "downloads"
private const val LIBRARY_ROUTE = "library"

@Composable
fun AppNav() {
    val nav = rememberNavController()

    Box(Modifier.fillMaxSize().background(Kit.colors.background)) {
        NavHost(navController = nav, startDestination = HOME_ROUTE) {
            composable(
                route = HOME_ROUTE,
                arguments = listOf(navArgument("q") {
                    type = NavType.StringType
                    defaultValue = ""
                }),
            ) { entry ->
                val query = entry.arguments?.getString("q").orEmpty()
                FeedScreen(
                    initialQuery = query,
                    onPost = { post, bounds ->
                        TransitionHub.setSource(post.id, bounds)
                        nav.navigate("viewer/${post.id}")
                    },
                    onOpenDownloads = {
                        nav.navigate(DOWNLOADS_ROUTE) { launchSingleTop = true }
                    },
                )
            }

            // Tanpa transisi bawaan: animasi membesar ditangani sendiri oleh ViewerScreen.
            composable(
                route = "viewer/{id}",
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None },
            ) { entry ->
                val id = entry.arguments?.getLong("id") ?: 0L
                ViewerScreen(
                    postId = id,
                    onBack = { nav.popBackStack() },
                    onTagClick = { tag ->
                        nav.navigate("home?q=${Uri.encode(tag)}") {
                            popUpTo(HOME_ROUTE) { inclusive = true }
                        }
                    },
                    onPostClick = { next -> nav.navigate("viewer/$next") },
                    onOpenDownloads = {
                        nav.navigate(DOWNLOADS_ROUTE) { launchSingleTop = true }
                    },
                )
            }

            composable(DOWNLOADS_ROUTE) {
                DownloadsScreen(
                    onBack = { nav.popBackStack() },
                    onOpenLibrary = { nav.navigate(LIBRARY_ROUTE) { launchSingleTop = true } },
                )
            }

            composable(LIBRARY_ROUTE) {
                LibraryScreen(onBack = { nav.popBackStack() })
            }
        }
    }
}
