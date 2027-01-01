package az.pdr.wallaudition

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import az.pdr.wallaudition.ui.WallAuditionApp
import az.pdr.wallaudition.ui.theme.WallAuditionTheme

class MainActivity : ComponentActivity() {
    private val deepLinkNonce = mutableIntStateOf(0)
    private val openSettingsFlag = mutableStateOf(false)
    private val openTagsFlag = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeDeepLink(intent)
        enableEdgeToEdge()
        setContent {
            WallAuditionTheme {
                WallAuditionApp(
                    deepLinkNonce = deepLinkNonce.intValue,
                    openSettingsRequest = openSettingsFlag.value,
                    openTagsRequest = openTagsFlag.value,
                    onDeepLinkConsumed = {
                        openSettingsFlag.value = false
                        openTagsFlag.value = false
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeDeepLink(intent)
    }

    private fun consumeDeepLink(intent: Intent?) {
        intent ?: return
        val wantsSettings = intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)
        val wantsTags = intent.getBooleanExtra(EXTRA_OPEN_TAGS, false)
        if (wantsSettings || wantsTags) {
            openSettingsFlag.value = wantsSettings || wantsTags
            openTagsFlag.value = wantsTags
            deepLinkNonce.intValue += 1
            intent.removeExtra(EXTRA_OPEN_SETTINGS)
            intent.removeExtra(EXTRA_OPEN_TAGS)
        }
    }

    companion object {
        const val EXTRA_OPEN_SETTINGS = "az.pdr.wallaudition.OPEN_SETTINGS"
        const val EXTRA_OPEN_TAGS = "az.pdr.wallaudition.OPEN_TAGS"
    }
}
