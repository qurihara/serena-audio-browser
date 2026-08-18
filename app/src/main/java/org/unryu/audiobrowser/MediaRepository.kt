package org.unryu.audiobrowser

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/**
 * スマホ内の音声ファイルを走査して、フォルダごとにまとめて持つ。
 * 車の画面にはこのフォルダ構造がそのまま階層として見える。
 */
object MediaRepository {

    data class Track(
        val id: String,
        val title: String,
        val uri: Uri,
        val folder: String,
        val durationMs: Long,
    )

    /** フォルダ名 -> その中の音声 */
    @Volatile
    var folders: Map<String, List<Track>> = emptyMap()
        private set

    val allTracks: List<Track> get() = folders.values.flatten()

    fun trackById(id: String): Track? = allTracks.firstOrNull { it.id == id }

    /**
     * MediaStoreを引いて一覧を作り直す。
     * 対象はスマホの音楽・ポッドキャスト・録音などの音声ファイル全般。
     */
    fun scan(context: Context) {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.RELATIVE_PATH,
        )
        val result = linkedMapOf<String, MutableList<Track>>()
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        context.contentResolver.query(
            collection,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.IS_PODCAST} != 0" +
                " OR ${MediaStore.Audio.Media.IS_AUDIOBOOK} != 0",
            null,
            "${MediaStore.Audio.Media.RELATIVE_PATH} ASC, ${MediaStore.Audio.Media.DISPLAY_NAME} ASC",
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val pathCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            while (cursor.moveToNext()) {
                val rawId = cursor.getLong(idCol)
                val displayName = cursor.getString(nameCol) ?: continue
                val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                    ?: displayName.substringBeforeLast('.')
                val relativePath = cursor.getString(pathCol) ?: "その他/"
                val folder = relativePath.trim('/').ifBlank { "その他" }
                val track = Track(
                    id = rawId.toString(),
                    title = title,
                    uri = ContentUris.withAppendedId(collection, rawId),
                    folder = folder,
                    durationMs = cursor.getLong(durCol),
                )
                result.getOrPut(folder) { mutableListOf() }.add(track)
            }
        }
        folders = result
    }
}
