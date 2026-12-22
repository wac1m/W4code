package dev.myagent.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.myagent.app.ui.AppNav
import dev.myagent.app.ui.StoragePermissionGate
import dev.myagent.app.ui.W4Theme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            W4Theme {
                StoragePermissionGate { AppNav() }
            }
        }
    }
}
