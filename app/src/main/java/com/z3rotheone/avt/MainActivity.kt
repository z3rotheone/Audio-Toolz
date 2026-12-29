package com.z3rotheone.avt

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import com.z3rotheone.avt.ui.App
import com.z3rotheone.avt.ui.AvtTheme
import com.z3rotheone.avt.ui.Toolz

class MainActivity : ComponentActivity() {
    val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(dark, dark)
        if (savedInstanceState == null) accept(intent)
        setContent {
            AvtTheme {
                // Sets the default text colour for everything drawn on it.
                Surface(Modifier.fillMaxSize(), color = Toolz.Bg, contentColor = Toolz.Text) {
                    Box(Modifier.background(Toolz.Backdrop)) { App(vm) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        accept(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.pause()
    }

    /** A file shared to the app, or opened with it, from somewhere else. */
    private fun accept(intent: Intent?) {
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
            else -> null
        }
        if (uri != null && uri.scheme == "content") vm.offer(uri)
    }
}
