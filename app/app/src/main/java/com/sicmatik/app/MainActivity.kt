package com.sicmatik.app

import android.content.Intent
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
        if (savedInstanceState == null) openInvite(intent) // or else it was handled before the screen was rebuilt
        splash.setKeepOnScreenCondition { !repository.ready.value }
        lifecycleScope.launch {
            // Connected only while the app is on screen.
            repeatOnLifecycle(Lifecycle.State.STARTED) { repository.stayLive() }
        }
        setContent { SicmatikTheme { App(app) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openInvite(intent)
    }

    /** https://…/j/CODE */
    private fun openInvite(intent: Intent) {
        val path = intent.data?.pathSegments ?: return
        if (path.size == 2 && path[0] == "j") (application as SicmatikApp).invite.value = path[1]
    }
}
