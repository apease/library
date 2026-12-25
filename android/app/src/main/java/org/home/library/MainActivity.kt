package org.home.library

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.home.library.sync.SyncScheduler
import org.home.library.ui.LibraryNavHost
import org.home.library.ui.theme.LibraryTheme

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        lifecycleScope.launch {
            if ((application as LibraryApp).settings.sync.first().paired) SyncScheduler.requestNow(this@MainActivity)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            LibraryTheme {
                LibraryNavHost(application as LibraryApp)
            }
        }
    }
}
