package com.example.valence

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.valence.ui.EditorScreen
import com.example.valence.ui.EditorViewModel
import com.example.valence.ui.HomeScreen
import com.example.valence.ui.PlacesScreen
import com.example.valence.ui.SetupScreen
import com.example.valence.ui.theme.ValenceTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the system bar icons must always be light.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent {
            ValenceTheme {
                val navigation = rememberNavController()
                NavHost(navigation, startDestination = "home") {
                    composable("home") {
                        HomeScreen(
                            onOpenNote = { navigation.navigate("note/$it") },
                            onSpokenNote = { navigation.navigate("note/$it?spoken=true") },
                            onNewNote = { navigation.navigate("note/${EditorViewModel.NEW}") },
                            onPlaces = { navigation.navigate("places") },
                            onSetup = { navigation.navigate("setup") },
                        )
                    }
                    composable(
                        "note/{id}?spoken={spoken}",
                        listOf(
                            navArgument("id") { type = NavType.LongType },
                            navArgument("spoken") { type = NavType.BoolType; defaultValue = false },
                        ),
                    ) {
                        EditorScreen(onBack = navigation::popBackStack)
                    }
                    composable("places") { PlacesScreen(onBack = navigation::popBackStack) }
                    composable("setup") { SetupScreen(onBack = navigation::popBackStack) }
                }
            }
        }
    }
}
