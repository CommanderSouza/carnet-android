package local.carnet.android

import android.content.Context
import android.os.Bundle
import android.os.Environment
import local.carnet.core.NoteBrief
import local.carnet.core.NoteIndex
import local.escale.integration.EscaleProvider
import java.io.File

/** Notes for Escale: `search` (the words in arg) and `recent`, each with a `limit`. */
class ShareWithEscale : EscaleProvider() {
    private var index: NoteIndex? = null

    override fun answer(context: Context, method: String, arg: String?, extras: Bundle?): Bundle? {
        val limit = (extras?.getInt("limit", 10) ?: 10).coerceIn(1, 50)
        return when (method) {
            "search" -> notes(index(context)?.also { it.refresh(2000) }?.search(arg.orEmpty(), limit))
            "recent" -> notes(index(context)?.also { it.refresh() }?.recent(limit))
            else -> null
        }
    }

    /** The vault last opened, or null until Carnet has been set up. */
    @Synchronized
    private fun index(context: Context): NoteIndex? {
        if (!Environment.isExternalStorageManager()) return null
        Hub.init(context)
        val root = Hub.lastVault?.let(::File) ?: Hub.defaultVault
        if (!root.isDirectory) return null
        index?.takeIf { it.root == root }?.let { return it }
        return NoteIndex(root).also { index = it }
    }

    /** `ready` is false when Carnet has to be opened first. */
    private fun notes(found: List<NoteBrief>?) = Bundle().apply {
        putBoolean("ready", found != null)
        val list = found.orEmpty()
        putStringArray("paths", Array(list.size) { list[it].path })
        putStringArray("titles", Array(list.size) { list[it].title })
        putStringArray("excerpts", Array(list.size) { list[it].excerpt })
        putLongArray("modified", LongArray(list.size) { list[it].modified })
    }
}
