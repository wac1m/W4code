package dev.myagent.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Opens an http(s) URL in the device browser. Returns false when no browser can handle it. */
fun openExternalUrl(ctx: Context, url: String): Boolean {
    if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return false
    return try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) {
        false
    }
}
