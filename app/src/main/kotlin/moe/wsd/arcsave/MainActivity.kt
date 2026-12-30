package moe.wsd.arcsave

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import io.github.suqi8.coui.kmp.theme.COUITheme
import moe.wsd.arcsave.ui.navigation.EditorNavigation
import moe.wsd.arcsave.ui.theme.EditorTheme

class MainActivity : ComponentActivity() {
    private val model by viewModels<EditorViewModel>()
    private lateinit var editor: EditorSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        editor = EditorSession(this, model)
        editor.start(savedInstanceState == null)
        setContent {
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides this@MainActivity
            ) {
                EditorTheme(window, editor.appearance) {
                    val dark = COUITheme.colorScheme.isDark
                    SideEffect {
                        val bars = WindowCompat.getInsetsController(window, window.decorView)
                        bars.isAppearanceLightStatusBars = !dark
                        bars.isAppearanceLightNavigationBars = !dark
                    }
                    editor.catalogState.ObserveCatalogSelection()
                    editor.EditorNavigation()
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        editor.configurationChanged()
    }

    override fun onResume() {
        super.onResume()
        editor.resume()
    }

    override fun onStop() {
        editor.stop()
        super.onStop()
    }

    override fun onDestroy() {
        editor.destroy()
        super.onDestroy()
    }
}
