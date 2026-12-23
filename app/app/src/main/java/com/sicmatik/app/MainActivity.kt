package com.sicmatik.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.sicmatik.app.push.Notifications
import com.sicmatik.app.ui.App
import com.sicmatik.app.ui.theme.SicmatikTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        Notifications.clearReminders(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as SicmatikApp
        val repository = app.repository
        splash.setKeepOnScreenCondition { !repository.ready.value }
        lifecycleScope.launch {
            // Connected only while the app is on screen.
            repeatOnLifecycle(Lifecycle.State.STARTED) { repository.stayLive() }
        }
        setContent { SicmatikTheme { App(repository, app.photos) } }
    }
}
