package az.pdr.trywalls

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import az.pdr.trywalls.ui.TryWallsApp
import az.pdr.trywalls.ui.theme.TryWallsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TryWallsTheme {
                TryWallsApp()
            }
        }
    }
}
