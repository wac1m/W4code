package dev.myagent.app.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** True when the app can read and write project files in Documents/MyAgent. */
fun hasStorageAccess(ctx: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun openAllFilesSettings(ctx: Context) {
    val appIntent = Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${ctx.packageName}"),
    )
    try {
        ctx.startActivity(appIntent)
    } catch (_: Exception) {
        try {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        } catch (_: Exception) {
            // Last resort: the app's details page, where the user can enable storage manually.
            openAppDetailsSettings(ctx)
        }
    }
}

private fun openAppDetailsSettings(ctx: Context) {
    ctx.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
    )
}

/**
 * Asks for storage access as soon as the app opens, before any project file is read or written.
 *
 * Android 11+ requires All-files access, which can only be toggled on a system settings screen,
 * so the dialog explains that and opens the right screen. Older Android versions get the normal
 * runtime permission dialog. The gate re-checks whenever the app returns to the foreground.
 */
@Composable
fun StoragePermissionGate(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(hasStorageAccess(ctx)) }
    var requestedLegacy by remember { mutableStateOf(false) }

    val legacyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok || hasStorageAccess(ctx)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = hasStorageAccess(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // If the app starts while the settings screen is still open, refresh once composed too.
    LaunchedEffect(Unit) {
        granted = hasStorageAccess(ctx)
    }

    if (granted) {
        content()
        return
    }

    Box(Modifier.fillMaxSize().background(Tokens.Background))

    AlertDialog(
        onDismissRequest = {},
        title = { Text("Storage access needed") },
        text = {
            Text(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    "MyAgent stores projects, sessions and pushed repos in Documents/MyAgent. " +
                        "Tap Allow access, then turn on \"Allow access to manage all files\" for MyAgent."
                } else {
                    "MyAgent stores projects, sessions and pushed repos in Documents/MyAgent. " +
                        "Allow storage access to continue."
                }
            )
        },
        confirmButton = {
            Button(onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    openAllFilesSettings(ctx)
                } else {
                    val activity = ctx.findActivity()
                    if (requestedLegacy && activity != null &&
                        !activity.shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    ) {
                        openAppDetailsSettings(ctx)
                    } else {
                        requestedLegacy = true
                        legacyLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                }
            }) { Text("Allow access") }
        },
        dismissButton = {
            TextButton(onClick = { openAppDetailsSettings(ctx) }) { Text("App settings") }
        },
    )
}
