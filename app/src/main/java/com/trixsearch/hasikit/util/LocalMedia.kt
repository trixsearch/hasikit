package com.trixsearch.hasikit.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log

/**
 * v1.1.15 (the "local videos still don't play" fix): SAF document URIs
 * (content://com.android.providers.media.documents/…) only open while the app
 * still holds a read GRANT. The user's log showed the exact failure:
 *
 *   PLAYER_DEBUG: [PLAY] … SOURCE=REMOTE URL=content://…media.documents/…
 *   PLAYER_DEBUG: [ERROR] errorCode=2000 msg=Source error  (EACCES underneath)
 *
 * Grants silently die on some OEM pickers (the OPPO/ColorOS multi-select
 * quirk), expire when an ACTION_VIEW hand-off is recreated, or hit the
 * 512-persisted-grant cap — and until now playback then just died with a
 * generic Source error.
 *
 * The repair chain here mirrors what VLC falls back to:
 *   1. try the URI as-is (grant still valid → done);
 *   2. a media.documents "msf:N" ID IS a MediaStore row — rebuild the
 *      content://media/external/video/media/N URI, which opens under the
 *      plain READ_MEDIA_VIDEO runtime permission with NO SAF grant at all;
 *   3. neither works → the caller offers re-selecting the file.
 */
object LocalMedia {

    private const val TAG = "LocalMedia"

    /** True when this process can currently READ [uri] (opens + closes a descriptor). */
    fun canOpen(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length >= 0 } ?: false
    }.getOrDefault(false)

    /** Best effort: take a PERSISTABLE grant when the provider offered one (no-op otherwise). */
    fun takePersistableGrant(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }.onFailure { Log.d(TAG, "no persistable grant for $uri: ${it.message}") }
    }

    /**
     * media.documents document ID ("msf:123", also behind a tree:…/document/msf:123)
     * → the equivalent MediaStore collection URI, or null for any other provider.
     */
    fun mediaStoreFallback(uri: Uri): Uri? {
        if (uri.authority != "com.android.providers.media.documents") return null
        val docId = DocumentsContract.getDocumentId(uri) // tree-scoped variants resolve too
        val rowId = docId?.substringAfterLast("msf:", "")?.toLongOrNull() ?: return null
        return Uri.withAppendedPath(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, rowId.toString()
        )
    }

    /**
     * The URI to actually play: [uri] itself when it opens, otherwise the
     * MediaStore twin when THAT opens, otherwise null (caller offers re-select).
     */
    fun resolvePlayable(context: Context, uri: Uri): Uri? {
        if (canOpen(context, uri)) return uri
        val fallback = mediaStoreFallback(uri) ?: run {
            Log.w(TAG, "cannot open $uri and no MediaStore twin exists")
            return null
        }
        if (canOpen(context, fallback)) {
            Log.i(TAG, "grant lost for $uri — playing MediaStore twin $fallback instead")
            return fallback
        }
        Log.w(TAG, "cannot open $uri nor MediaStore twin $fallback (video permission?)")
        return null
    }

    /** Display name of a content URI via OpenableColumns (null-safe, null on failure). */
    fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull()
}
