package com.v8core.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.v8core.app.ui.V8CoreApp
import com.v8core.app.ui.theme.V8CoreTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as V8CoreApplication
        setContent {
            V8CoreTheme {
                V8CoreApp(app = app)
            }
        }
    }
}
