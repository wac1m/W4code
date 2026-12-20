package dev.myagent.app.data

import android.os.Environment
import java.io.File

/** Projects live in Documents/MyAgent so you can open them from any file manager. Needs All-files access. */
class Workspace(val root: File = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "MyAgent")) {
    fun project(name: String) = File(root, name).also { it.mkdirs() }
    // TODO: guard paths so tools can't escape `root`; request MANAGE_EXTERNAL_STORAGE on first launch
}
