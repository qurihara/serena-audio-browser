package org.unryu.audiobrowser

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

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
        root.addView(TextView(this).apply {
            text = "車内音声ブラウザ"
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
        statusView = TextView(this).apply {
            textSize = 13f
            setPadding(0, 32, 0, 0)
        }
        val scroll = ScrollView(this).apply { addView(statusView) }
        root.addView(scroll)

        setContentView(root)
        refresh()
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
}
