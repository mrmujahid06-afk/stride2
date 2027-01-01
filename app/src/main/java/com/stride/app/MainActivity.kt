package com.stride.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.stride.app.ui.MainViewModel
import com.stride.app.ui.Root
import com.stride.app.ui.StrideTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) route(intent)
        setContent { StrideTheme(model) { Root(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        route(intent)
    }

    private fun route(intent: Intent) {
        model.requestedRoute.value = intent.getStringExtra("route")
    }

    override fun onStart() {
        super.onStart()
        (application as App).foreground = true
    }

    override fun onResume() {
        super.onResume()
        // Permissions may have changed in system settings while we were away.
        val app = application as App
        app.scope.launch { app.scheduler.rescheduleAll() }
        model.permissionTick.value++
    }

    override fun onStop() {
        (application as App).foreground = false
        super.onStop()
    }
}
