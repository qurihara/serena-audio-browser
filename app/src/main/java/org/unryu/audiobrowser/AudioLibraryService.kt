package org.unryu.audiobrowser

import android.os.Bundle
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * 車の画面に音声の階層を見せ、再生を担うサービス。
 * メディアカテゴリのアプリなので、車側の画面は Android Auto が描く。
 * こちらは「どんな階層か」と「どの音を鳴らすか」だけを答える。
 */
class AudioLibraryService : MediaLibraryService() {

    private var mediaSession: MediaLibrarySession? = null

    override fun onCreate() {
        super.onCreate()
        MediaRepository.scan(this)
        // 音声の焦点を要求しないと、車は音の経路を自分のスピーカーに切り替えてくれない。
        // 再生位置だけが進んで無音になるのはこれが原因になる。
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus= */ true,
            )
            // 再生機器が外れたときは鳴らしっぱなしにしない
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "再生に失敗した: ${error.errorCodeName}", error)
            }
        })
        mediaSession = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaSession

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            // 接続のたびに走査し直す。スマホに音声を足したらすぐ車に反映される。
            MediaRepository.scan(this@AudioLibraryService)
            return Futures.immediateFuture(LibraryResult.ofItem(browsableItem(ROOT_ID, "すべて"), params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val children: List<MediaItem> = when {
                parentId == ROOT_ID -> {
                    val folders = MediaRepository.folders
                    if (folders.isEmpty()) {
                        listOf(browsableItem(EMPTY_ID, "音声が見つかりません（スマホ側の設定を確認）"))
                    } else {
                        folders.map { (folder, tracks) ->
                            browsableItem(FOLDER_PREFIX + folder, "$folder （${tracks.size}）")
                        }
                    }
                }
                parentId.startsWith(FOLDER_PREFIX) -> {
                    val folder = parentId.removePrefix(FOLDER_PREFIX)
                    MediaRepository.folders[folder].orEmpty().map { playableItem(it) }
                }
                else -> emptyList()
            }
            return Futures.immediateFuture(
                LibraryResult.ofItemList(ImmutableList.copyOf(children), params)
            )
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val track = MediaRepository.trackById(mediaId)
            return if (track != null) {
                Futures.immediateFuture(LibraryResult.ofItem(playableItem(track), null))
            } else {
                Futures.immediateFuture(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
            }
        }

        /**
         * 車から再生を指示されたとき、項目の識別子しか渡ってこないので、
         * ここで実際の音声の場所（URI）を解決して返す。これが無いと無音になる。
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                MediaRepository.trackById(item.mediaId)?.let { playableItem(it) } ?: item
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }
    }

    private fun browsableItem(id: String, title: String): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            .build()
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata).build()
    }

    private fun playableItem(track: MediaRepository.Track): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.folder)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(Bundle().apply { putLong("durationMs", track.durationMs) })
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(track.uri)
            .setMediaMetadata(metadata)
            .build()
    }

    companion object {
        private const val TAG = "AudioBrowserService"
        private const val ROOT_ID = "root"
        private const val EMPTY_ID = "empty"
        private const val FOLDER_PREFIX = "folder:"
    }
}
