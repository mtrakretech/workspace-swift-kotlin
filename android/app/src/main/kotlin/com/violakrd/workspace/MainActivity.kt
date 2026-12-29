package com.violakrd.workspace

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.violakrd.workspace.session.SessionState
import com.violakrd.workspace.ui.Root
import com.violakrd.workspace.ui.share.Shared
import com.violakrd.workspace.ui.theme.ViolaTheme

class MainActivity : ComponentActivity() {
    private val graph by lazy { (application as ViolaApp).graph }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        splash.setKeepOnScreenCondition { graph.session.state == SessionState.Starting }
        graph.session.start()
        // After a rotation the same link must not open a second time.
        if (savedInstanceState == null) open(intent)
        setContent { ViolaTheme(graph.fonts.brand) { Root(graph) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        (graph.session.state as? SessionState.In)?.person?.pulse?.touch()
    }

    private fun open(intent: Intent?) {
        Shared.of(intent, this)?.let { graph.shared.value = it; return }
        graph.links.open(intent?.getStringExtra("url") ?: intent?.dataString)
    }
}
