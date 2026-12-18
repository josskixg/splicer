package dev.splicer.josjis.system

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import moe.shizuku.api.BinderContainer

/**
 * Zero-dependency ContentProvider receiving Shizuku / Shizuku-Next's privileged Binder (`sendBinder`).
 */
class SplicerShizukuProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        extras?.classLoader = BinderContainer::class.java.classLoader
        return when (method) {
            METHOD_SEND_BINDER -> {
                val container = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    extras?.getParcelable(EXTRA_BINDER, BinderContainer::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    extras?.getParcelable(EXTRA_BINDER)
                }
                val binder = container?.binder ?: extras?.getBinder(EXTRA_BINDER)
                if (binder != null) {
                    ShizukuShellClient.onBinderReceived(binder, context?.packageName.orEmpty())
                }
                Bundle()
            }
            METHOD_GET_BINDER -> {
                val alive = ShizukuShellClient.rawBinder()?.takeIf {
                    runCatching { it.pingBinder() }.getOrDefault(false)
                } ?: return null
                Bundle().apply { putParcelable(EXTRA_BINDER, BinderContainer(alive)) }
            }
            else -> super.call(method, arg, extras)
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val SHIZUKU_PERMISSION = "moe.shizuku.manager.permission.API_V23"
        const val ACTION_REQUEST_BINDER = "rikka.shizuku.intent.action.REQUEST_BINDER"
        const val METHOD_SEND_BINDER = "sendBinder"
        const val METHOD_GET_BINDER = "getBinder"
        private const val EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER"
    }
}
