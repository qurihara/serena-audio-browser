# serena-audio-browser

スマホ内の音声ファイルを、車の Android Auto 画面から階層で辿って再生するアプリ。

プロジェクトの経緯と記録は cosense を正本とする:
https://scrapbox.io/qurihara/%E3%82%BB%E3%83%AC%E3%83%8Ae-power_C28%E3%81%AE%E9%96%8B%E7%99%BA

## なぜメディアアプリなのか

Android Auto の「提供元不明のアプリ」設定は、メディア・メッセージング・駐車中アプリにしか効かない。
Car App Library のテンプレートアプリ（ナビ・POI・IoT・天気）には効かず、
実車で動かすには Google Play の内部アプリ共有（有料アカウントが必要）を経る必要がある。
本アプリはメディアカテゴリなので、無料のまま実車で動く。

## 仕組み

- `MediaRepository` が MediaStore を引いて、スマホ内の音声をフォルダ単位でまとめる。
- `AudioLibraryService`（Media3 の MediaLibraryService）が、その構造を車に見せ、再生を担う。
  車の画面そのものは Android Auto が描く。こちらは階層と音源を答えるだけ。
- `MainActivity` はスマホ側の画面で、音声を読む許可の取得と、何件見えているかの確認を行う。

車から再生を指示されたときは項目の識別子しか渡ってこないため、
`onAddMediaItems` で実際の音声の場所（URI）を解決している。これが無いと無音になる。

## ビルドと配布の更新

```bash
cd /Users/kurihara/serena-audio-browser
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk docs/audio-browser-debug.apk
git add -A && git commit -m "APK更新" && git push
```

配布ページ: https://unryu.org/serena-audio-browser/

## 検証済みの動作（2026/8/18、Android 14 エミュレータ）

- MediaStore の走査でフォルダ単位に音声がまとまること
- 車が使うのと同じ経路（`android.media.browse.MediaBrowserService`）でサービスが見つかること
- 車と同じやり方（識別子だけを渡す）で再生を指示して、実際に音が出ること

3つ目はアプリ内の自己診断機能がそのまま検証になっている。
アプリを開くと自動で走り、結果は画面と logcat（タグ `AudioBrowserSelfTest`）の両方に出る。

```bash
adb logcat -d -s AudioBrowserSelfTest
```

## 今後

- 再生位置の記憶（長い音声を途中から再開する）
- 論文読み上げ音声（paper-listen スキルの出力）を入れて運転中に聴く
- 音声の並び順の調整（章番号順など）
