<p align="center">
  <img src="assets/pixdroid.png" width="160" alt="PixDroid マスコット">
</p>

<h1 align="center">PixDroid</h1>

<p align="center">スマホを操作して、あなたのことを覚えてくれる Android 用パーソナル AI アシスタント。<br><a href="README.md">English</a> · <a href="docs/REFERENCE.ja.md">リファレンス</a></p>

---

Go 製エージェントを内蔵した Android アプリです。チャットや音声で話しかけると、カレンダー・アラーム・通話・ナビ・音楽・通知などを実際に操作します。LLM への通信以外は端末内で動作します。

## 主な機能

- **既定の設定を記憶**: 既定のカレンダーに予定を保存。アラーム・地図・音楽は好みのアプリで開く。
- **呼び出し名**: 複数の名前（例: 「Pix」「פיקס」）で起動。英語の名前はオフライン（Vosk）、その他の言語は端末の音声認識を使用。声のサンプルは指定フォルダに保存。
- **メモリ**: 「覚えて」と言うと長期メモリに保存。画面で確認・編集・書き出しが可能。
- **好きなモデル**: OpenAI / Anthropic / Gemini / Groq など、OpenAI 互換 API も Base URL で利用可能。

## インストール

1. Releases から APK をダウンロード（またはソースからビルド）。
2. Play Protect にブロックされたら、インストール中だけ「アプリのスキャン」をオフにする。
3. バッテリー使用量を「制限なし」に設定する（バックエンドが停止すると「Disconnected」になります）。
4. セットアップウィザードでモデルと API キーを入力。

設定 → **設定（Preferences）** でカレンダー、既定アプリ、保存フォルダ、呼び出し名を設定できます。連絡先・通話・通知のツールは既定でオフなので、バックエンド設定で有効にしてください。

ビルド方法・全設定は[リファレンス](docs/REFERENCE.ja.md)を参照してください。

## クレジットとライセンス

[ClawDroid](https://github.com/KarakuriAgent/clawdroid)（MIT）のフォークです。MIT ライセンス。[LICENSE](LICENSE) を参照。
