package com.sally.gallery.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

// Beranda sekaligus pencarian: query kosong = post terbaru.
private const val HOME_ROUTE = "home?q={q}"

@Composable
fun AppNav() {
    val nav = rememberNavController()

    NavHost(navController = nav, startDestination = HOME_ROUTE) {
        composable(
            route = HOME_ROUTE,
            arguments = listOf(navArgument("q") {
                type = NavType.StringType
                defaultValue = ""
            }),
        ) { entry ->
            FeedScreen(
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
                onTagClick = { tag ->
                    nav.navigate("home?q=${Uri.encode(tag)}") {
                        popUpTo(HOME_ROUTE) { inclusive = true }
                    }
                },
            )
        }
    }
}
