package org.unryu.audiobrowser

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.content.ComponentName
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors

/**
 * スマホ側の画面。車の画面には出ない。
 * 音声を読む許可を得ることと、いま何が見えているかを確かめることが役目。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var statusView: TextView

    private val requestPermission = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        root.addView(TextView(this).apply {
            text = "車内音声ブラウザ　v$version"
            textSize = 24f
            gravity = Gravity.START
        })
        root.addView(TextView(this).apply {
            text = "スマホの中の音声を、車の画面から選んで聴くためのアプリ。\n" +
                "このアプリ自体の画面は車には出ない。車ではAndroid Autoのアプリ一覧から選ぶ。\n"
            textSize = 14f
            setPadding(0, 24, 0, 24)
        })
        root.addView(Button(this).apply {
            text = "音声を読む許可を与える"
            setOnClickListener { askPermission() }
        })
        root.addView(Button(this).apply {
            text = "いま見えている音声を数え直す"
            setOnClickListener { refresh() }
        })
        root.addView(Button(this).apply {
            text = "車が見る階層を自己診断する"
            setOnClickListener { selfTest() }
        })
        statusView = TextView(this).apply {
            textSize = 13f
            setPadding(0, 32, 0, 0)
        }
        val scroll = ScrollView(this).apply { addView(statusView) }
        root.addView(scroll)

        setContentView(root)
        refresh()
        // 許可があるなら、開いた時点で車から見える階層まで自動で調べる
        if (hasPermission()) selfTest()
    }

    private fun permissionName(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, permissionName()) == PackageManager.PERMISSION_GRANTED

    private fun askPermission() {
        requestPermission.launch(permissionName())
    }

    private fun refresh() {
        if (!hasPermission()) {
            statusView.text = "音声を読む許可がまだ無い。上のボタンで許可を与える。"
            return
        }
        MediaRepository.scan(this)
        val folders = MediaRepository.folders
        val total = folders.values.sumOf { it.size }
        val builder = StringBuilder()
        builder.append("許可あり。音声ファイル ${total} 件、フォルダ ${folders.size} 個が見えている。\n\n")
        if (total == 0) {
            builder.append(
                "1件も見えていない。スマホの Music フォルダなどに音声ファイル（mp3, m4a, wav など）を置く。\n" +
                    "パソコンからUSBで転送するか、ファイルアプリで移動する。\n"
            )
        } else {
            folders.forEach { (folder, tracks) ->
                builder.append("■ $folder （${tracks.size} 件）\n")
                tracks.take(5).forEach { builder.append("　・${it.title}\n") }
                if (tracks.size > 5) builder.append("　　… 他 ${tracks.size - 5} 件\n")
                builder.append("\n")
            }
        }
        statusView.text = builder.toString()
    }

    private companion object {
        const val TAG = "AudioBrowserSelfTest"
    }

    /** 車の再生機は本体側の担当なので、操作は必ず本体側の流れで行う。 */
    private fun <T> onMainThread(block: () -> T): T {
        val holder = java.util.concurrent.CompletableFuture<T>()
        Handler(Looper.getMainLooper()).post {
            try {
                holder.complete(block())
            } catch (e: Throwable) {
                holder.completeExceptionally(e)
            }
        }
        return holder.get()
    }

    /**
     * 車と同じやり方で自分のサービスに接続し、見える階層と、実際に音が出るかを確かめる。
     * 車に行かなくても、車から何がどう見えるかをここで確認できる。
     */
    private fun selfTest() {
        statusView.text = "自己診断中…"
        val token = SessionToken(this, ComponentName(this, AudioLibraryService::class.java))
        val future = MediaBrowser.Builder(this, token).buildAsync()
        future.addListener({
            // 待ち合わせで本体側を止めないよう、調べる作業は別の流れで行う
            Thread { runDiagnosis(future.get()) }.start()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun runDiagnosis(browser: MediaBrowser) {
        val report = StringBuilder()
        try {
            val root = onMainThread { browser.getLibraryRoot(null) }.get().value
            if (root == null) {
                report.append("接続はできたが、入口の項目が返ってこない。")
            } else {
                report.append("車から見える階層\n\n入口: ${root.mediaMetadata.title}\n\n")
                val folders = onMainThread { browser.getChildren(root.mediaId, 0, 100, null) }.get().value
                if (folders.isNullOrEmpty()) {
                    report.append("フォルダが1つも見えない。音声を読む許可と、音声ファイルの有無を確かめる。")
                } else {
                    var firstTrack: MediaItem? = null
                    folders.forEach { folder ->
                        report.append("■ ${folder.mediaMetadata.title}\n")
                        val tracks = onMainThread { browser.getChildren(folder.mediaId, 0, 5, null) }.get().value
                        tracks?.forEach { track ->
                            if (firstTrack == null) firstTrack = track
                            val playable = track.mediaMetadata.isPlayable == true
                            report.append("　・${track.mediaMetadata.title}")
                            report.append(if (playable) " （再生できる）\n" else " （再生できない）\n")
                        }
                        report.append("\n")
                    }
                    report.append(tryPlay(browser, firstTrack))
                }
            }
        } catch (e: Exception) {
            report.append("自己診断に失敗した。\n${e.javaClass.simpleName}: ${e.message}")
        } finally {
            onMainThread { browser.release() }
        }
        Log.i(TAG, report.toString())
        runOnUiThread { statusView.text = report.toString() }
    }

    /** 車がするのと同じく、識別子だけを渡して鳴らしてみる。音源の場所の解決が働いているかの確認になる。 */
    private fun tryPlay(browser: MediaBrowser, track: MediaItem?): String {
        if (track == null) return "試し再生: 対象の音声が無い。"
        onMainThread {
            browser.setMediaItem(MediaItem.Builder().setMediaId(track.mediaId).build())
            browser.prepare()
            browser.play()
        }
        Thread.sleep(5000)
        return onMainThread {
            val state = when (browser.playbackState) {
                androidx.media3.common.Player.STATE_READY -> "再生できる状態"
                androidx.media3.common.Player.STATE_BUFFERING -> "読み込み中"
                androidx.media3.common.Player.STATE_ENDED -> "再生し終わった"
                else -> "止まっている"
            }
            val sounding = browser.isPlaying
            val wants = browser.playWhenReady
            // 再生が抑えられている理由。音声の焦点を取れないときはここに出る。
            val suppression = when (browser.playbackSuppressionReason) {
                androidx.media3.common.Player.PLAYBACK_SUPPRESSION_REASON_NONE -> null
                androidx.media3.common.Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS ->
                    "他のアプリに音声の権利を取られている"
                else -> "いまの音の経路では鳴らせないと判断されている"
            }
            browser.stop()
            buildString {
                append("試し再生: 「${track.mediaMetadata.title}」は$state。")
                append(if (sounding) "再生は動いている。\n" else "再生が動いていない。\n")
                append("　鳴らす意思: ${if (wants) "あり" else "なし"}\n")
                if (suppression != null) append("　抑えられている理由: $suppression\n")
                append("\n")
                append(audioRouteReport())
            }
        }
    }

    /**
     * 音がどこから出ようとしているかと、音量を書き出す。
     * 車の中でこれを見れば、再生は進むのに聞こえないときの原因を切り分けられる。
     */
    private fun audioRouteReport(): String {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val volume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .map { deviceName(it.type) }
            .distinct()
            .filter { it.isNotBlank() }
        return buildString {
            append("音の出口の候補: ${devices.joinToString("、").ifBlank { "見つからない" }}\n")
            append("音量: $volume / $maxVolume")
            if (volume == 0) append("（消音になっている）")
            append("\n\n")
            append(
                if (devices.any { it.contains("車") || it.contains("Bluetooth") }) {
                    "車につながっているなら、車側の音量と音の入力先の選択も確かめる。"
                } else {
                    "いまはスマホ本体から音が出る状態。車につないだ状態でもう一度診断すると、車が候補に現れる。"
                }
            )
        }
    }

    private fun deviceName(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "スマホ本体のスピーカー"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth接続の音響機器（車を含む）"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth通話用の経路"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "有線のイヤホン"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB接続の音響機器"
        AudioDeviceInfo.TYPE_BUS -> "車の音響系統"
        else -> ""
    }
}
