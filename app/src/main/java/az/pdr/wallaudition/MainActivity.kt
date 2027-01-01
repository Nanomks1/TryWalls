package az.pdr.wallaudition

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import az.pdr.wallaudition.ui.WallAuditionApp
import az.pdr.wallaudition.ui.theme.WallAuditionTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WallAuditionTheme {
                WallAuditionApp()
            }
        }
    }
}
