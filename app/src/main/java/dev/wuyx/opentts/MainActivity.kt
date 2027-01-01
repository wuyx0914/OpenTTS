package dev.wuyx.opentts

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.wuyx.opentts.ui.AppRoot
import dev.wuyx.opentts.ui.MainViewModel
import dev.wuyx.opentts.ui.theme.OpenTtsTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val mode by vm.themeMode.collectAsState()
            OpenTtsTheme(mode) { AppRoot(vm) }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.watchDefaultEngine()
    }

    override fun onResume() {
        super.onResume()
        vm.refreshEngineStatus()
    }

    override fun onStop() {
        vm.unwatchDefaultEngine()
        super.onStop()
    }
}
