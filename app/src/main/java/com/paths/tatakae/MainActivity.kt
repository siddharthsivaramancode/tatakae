package com.paths.tatakae

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.paths.tatakae.data.Store
import com.paths.tatakae.ui.Shell
import com.paths.tatakae.ui.TatakaeTheme

class MainActivity : ComponentActivity() {
    private var tab by mutableIntStateOf(TAB_HOME)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        window.isNavigationBarContrastEnforced = false
        tab = savedInstanceState?.getInt(EXTRA_TAB) ?: intent.getIntExtra(EXTRA_TAB, TAB_HOME)
        setContent {
            TatakaeTheme {
                BackHandler(tab != TAB_HOME) { tab = TAB_HOME }
                Shell(tab) { tab = it }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Store.refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasExtra(EXTRA_TAB)) tab = intent.getIntExtra(EXTRA_TAB, TAB_HOME)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(EXTRA_TAB, tab)
    }

    companion object {
        private const val EXTRA_TAB = "tab"
        const val TAB_HOME = 0
        const val TAB_HABITS = 1
        const val TAB_FOCUS = 2
        const val TAB_LIMITS = 3
        const val TAB_PLAN = 4
        const val TAB_EREN = 5
        const val TAB_STATS = 6

        fun intent(context: Context, tab: Int): Intent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_TAB, tab)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
