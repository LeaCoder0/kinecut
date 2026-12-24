package io.github.leacoder0.kinecut

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import io.github.leacoder0.kinecut.ui.EditorScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFFF5252),
                    secondary = Color(0xFFFFB74D),
                    background = Color(0xFF121212),
                    surface = Color(0xFF1C1C1E),
                ),
            ) { Surface(color = MaterialTheme.colorScheme.background) { EditorScreen() } }
        }
    }
}
