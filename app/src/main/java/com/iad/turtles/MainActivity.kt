package com.iad.turtles

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.iad.turtles.feature.camera.CameraScreen
import com.iad.turtles.feature.importer.ImportScreen
import com.iad.turtles.feature.library.LibraryDetailScreen
import com.iad.turtles.feature.library.LibraryScreen
import dagger.hilt.android.AndroidEntryPoint

private val RouteCamera = "camera"
private val RouteImport = "import"
private val RouteLibrary = "library"
private val RouteDetail = "library/{assetId}"

private data class BottomDestination(
    val route: String,
    val labelRes: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

private val bottomDestinations = listOf(
    BottomDestination(RouteCamera, R.string.camera, Icons.Filled.PhotoCamera),
    BottomDestination(RouteImport, R.string.import_media, Icons.Filled.UploadFile),
    BottomDestination(RouteLibrary, R.string.library, Icons.Filled.PhotoLibrary),
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TurtlesTheme {
                TurtlesRoot()
            }
        }
    }
}

@Composable
private fun TurtlesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Color(0xFF1F7A4D),
            secondary = Color(0xFF3F6B57),
            tertiary = Color(0xFF6B5B2E),
        ),
        content = content,
    )
}

@Composable
private fun TurtlesRoot() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute == RouteCamera || currentRoute == RouteImport || currentRoute == RouteLibrary
    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    bottomDestinations.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                val label = stringResource(destination.labelRes)
                                Icon(destination.icon, contentDescription = label)
                            },
                            label = { Text(stringResource(destination.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = RouteCamera,
            modifier = Modifier.padding(padding),
        ) {
            composable(RouteCamera) {
                CameraScreen()
            }
            composable(RouteImport) {
                ImportScreen()
            }
            composable(RouteLibrary) {
                LibraryScreen(
                    onOpenAsset = { assetId -> navController.navigate("library/$assetId") },
                )
            }
            composable(
                route = RouteDetail,
                arguments = listOf(navArgument("assetId") { type = NavType.LongType }),
            ) {
                LibraryDetailScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}
