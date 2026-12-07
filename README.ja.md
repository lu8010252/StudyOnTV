<div align="center">

# StudyOnTV · テレビ / タブレット / スマホ

### まず学んで、あとで観る · お子さまの毎日の努力を「視聴時間」と「定着」に変える

**Learn first. Watch later.** · Android TV / Google TV / Fire TV・Android タブレット・スマホ対応。クラウドサーバー不要・ローカル完結のペアレンタルコントロール＆学習アプリ

[![Stars](https://img.shields.io/github/stars/chadyi/StudyOnTV?style=for-the-badge&logo=github&label=Stars)](https://github.com/chadyi/StudyOnTV/stargazers)
[![Release](https://img.shields.io/github/v/release/chadyi/StudyOnTV?style=for-the-badge&label=Release)](https://github.com/chadyi/StudyOnTV/releases/latest)
[![Website](https://img.shields.io/badge/Website-Demo-d8f45c?style=for-the-badge)](https://chadyi.github.io/StudyOnTV/en/)
[![Platform](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/chadyi/StudyOnTV)
[![License](https://img.shields.io/badge/license-Personal%20Use%20Only-orange?style=for-the-badge)](./LICENSE)

</div>

---

[简体中文](./README.md) · [繁體中文](./README.zh-TW.md) · [English](./README.en.md) · [Tiếng Việt](./README.vi.md) · **日本語** · [한국어](./README.ko.md) · [Español](./README.es.md) · [Français](./README.fr.md) · [Deutsch](./README.de.md) · [Русский](./README.ru.md) · [ไทย](./README.th.md) · [Bahasa Indonesia](./README.id.md)

---

**StudyOnTV** は、**Android TV / Google TV / Fire TV・Android タブレット・スマートフォン** 向けの **ペアレンタルコントロール（子供のテレビ時間制限・視聴制限）** と **オフライン学習（学習クイズ・分散学習フラッシュカード）** を一体化した家庭向けアプリです。

お子さまがクイズやフラッシュカードなどの学習ミッションをクリアすると視聴時間がアンロックされ、制限時間に達すると自動的に次の学習画面が表示されます。問題集、学習ルール、解答履歴、誤答ノートはすべてご家庭の端末内（ローカル SQLite）に保存され、外部サーバーに依存しません。外部通信を一切行わない **ローカル完結プライバシー版（Local-Only）** もビルド・利用可能です。

---

## ダウンロード・インストール

端末の種類に応じた APK を [GitHub Releases（最新版）](https://github.com/chadyi/StudyOnTV/releases/latest) からダウンロードできます（すべてのエディションで共通の問題集とルールを使用できます）。

- **[GitHub Releases で全 APK をダウンロード](https://github.com/chadyi/StudyOnTV/releases/latest)**
  - **TV 版（`tv`）**：Android TV / Google TV / Fire TV / テレビボックス / プロジェクター向け（リモコン操作に最適化）
  - **スマホ / タブレット版（`mobile`）**：お子さまが使う Android スマホ・タブレット向け（タッチ操作・手書き対応）
  - **保護者管理アプリ（`parent`）**：保護者の Android スマホ向け（同一 Wi-Fi 上の端末を自動検出し、**USB メモリや PC なしでテレビへワイヤレス APK インストール＆権限設定**が可能）

**導入方法：**
- **お子さま用のスマホ / タブレット**：`mobile` 版 APK を直接インストールしてください。
- **テレビ / TV ボックス**：保護者の Android スマホに `parent` アプリを入れ、テレビ側で「開発者向けオプション」と「ネットワークデバッグ」をオンにすると、同一 Wi-Fi 経由でそのままインストールと権限設定が完了します。USB メモリや PC からの `adb install` にも対応しています。
- **iPhone / PC からの管理**：専用アプリは不要です。テレビやタブレットに表示される QR コードまたは LAN アドレスをブラウザで開くだけで管理できます。

初回起動時に管理パスワードを設定します。権限は必要に応じて後から有効化でき、画面ロックを使わない「学習専用モード」から始めることも可能です。アップデート時はアンインストールせず上書きインストールしてください。

👉 **[詳しいインストール・ADB 設定ガイド → docs/install.md](./docs/install.md)**

---

## 主な機能

- **学習クイズで視聴時間を獲得**：単一選択、複数選択、○×、穴埋め、記述・手書き問題に対応。問題文と選択肢は同梱の KaTeX により **オフラインで LaTeX 数式表示** が可能です。
- **分散学習フラッシュカード（間隔反復）**：忘却曲線に基づき、復習期限が来た問題を優先出題。正解すると復習間隔が延び、間違えると早めに再出題されます。進捗は再起動後も保持されます。
- **誤答ノート＆追加練習プール**：間違えた問題は自動で誤答ノートに蓄積され、設定したしきい値に達すると追加練習プールに問題が追加されます。正解するごとに1問ずつ消化され、日付変更や再起動でもリセットされません。
- **柔軟な視聴時間制限・スケジュール管理**：
  - 1日の最大視聴時間、1セットの問題数、合格正答率、1日のクリア回数上限、難易度別（星1〜5）の報酬時間を設定可能。
  - 曜日・30分単位のスケジュール設定に対応。「指定時間帯のみ利用可能」または「指定時間帯のみ学習が必要（それ以外の時間は自由視聴・残高消費なし）」を選べます。祝日を日曜日扱いにする設定や、オンライン授業時間帯・大人用免除時間帯にも対応。
- **多様な解答方法と即時フィードバック**：キーボード入力、音声入力、ページ内手書きメモに対応。解答直後に正誤・正解・解説が表示され、お子さまが納得してから「つづける」で次へ進みます。
- **テレビリモコン完全対応＆音声制御**：十字キーと決定キーだけで解答・文字入力・アップデートまで完結。学習画面が表示されると再生中の動画を自動で一時停止し、音声フォーカスを取得（必要時は消音フォールバック）して、解除後に元の状態へ戻します。
- **AI 問題作成・自動採点（任意）**：記述問題や手書き解答は、保護者による手動採点のほか、OpenAI 互換の AI API（DeepSeek、Qwen、ローカル Ollama など）や外部 Agent で採点・類題生成が可能です。AI を有効にした場合のみ、設定したプロバイダーへ問題と解答が送信されます。
- **システム保護＆アイコン非表示**：制限中の「システム設定」起動ブロック、アンインストール防止（デバイス管理機能対応端末）、ホームアイコン非表示などの保護機能を備えています（すべて任意設定）。
- **ローカル完結プライバシー版（Local-Only）**：オンライン更新チェック・クラウド通信・外部統計を完全に遮断し、家庭内 LAN だけで完結するプライバシー重視ビルドにも対応しています。
- **12 言語ネイティブ対応**：TV・スマホ／タブレット・保護者アプリ・Web パネルすべてが端末のシステム言語に自動追従（日本語・英語・中国語・韓国語・ベトナム語・欧州各国語など全 12 言語）。設定からいつでも手動切替できます。

[遊び方・ルール詳細](./docs/gameplay.md) · [AI / 問題集 API 仕様](./docs/ai-api.md) · [Home Assistant 連携](./docs/home-assistant.md) · [対応端末情報](./docs/platform-support.md) · [サンプル問題集](./data/banks/open-play.json)

---

## スクリーンショット

<div align="center">

<img src="./docs/screenshots/ja/tablet-hub.png" width="780" alt="自主学習ハブ"><br>
<sub>自主学習ハブ · きおく復習・まちがい復習・フラッシュカード・クイズ練習</sub><br><br>

<img src="./docs/screenshots/ja/tablet-quiz.png" width="780" alt="タブレットでの数式・クイズ学習"><br>
<sub>タブレット学習 · オフライン LaTeX 数式表示・音声入力・テキスト入力</sub><br><br>

<img src="./docs/screenshots/ja/tablet-handwriting.png" width="780" alt="タブレットでの手書き解答"><br>
<sub>ページ内手書き解答 · 保護者採点やマルチモーダル AI 採点に対応</sub><br><br>

<table><tr>
<td align="center"><img src="./docs/screenshots/ja/phone-quiz.png" width="240" alt="スマホ学習画面"><br><sub>スマホ学習 · タブレットと問題集・ルールを共有</sub></td>
<td align="center"><img src="./docs/screenshots/ja/parent-home.png" width="240" alt="保護者ホームと一時解除"><br><sub>保護者ホーム · ワンタップ一時解除と直近7日間の記録</sub></td>
<td align="center"><img src="./docs/screenshots/ja/parent-review.png" width="240" alt="保護者採点と AI 採点"><br><sub>解答の採点 · 保護者手動採点と AI 自動採点</sub></td>
</tr></table>

<br>

<table><tr>
<td align="center"><img src="./docs/screenshots/ja/parent-wrongbook.png" width="240" alt="誤答ノートと追加練習"><br><sub>誤答ノート · ワンタップで追加練習プールへ</sub></td>
<td align="center"><img src="./docs/screenshots/ja/parent-ai-generate.png" width="240" alt="AI 類題生成"><br><sub>AI 問題作成 · 誤答から自動で類題を生成</sub></td>
<td align="center"><img src="./docs/screenshots/ja/parent-log.png" width="240" alt="学習分析と定着度"><br><sub>学習分析 · 記憶定着度と教科別の習得状況</sub></td>
</tr></table>

<br>

<img src="./docs/screenshots/ja/parent-desktop.png" width="780" alt="PC ブラウザの保護者管理パネル"><br>
<sub>PC 管理パネル · ルール・問題集・採点・学習分析を一画面で管理</sub><br><br>

<img src="./docs/screenshots/ja/tv-quiz.png" width="780" alt="Android TV でのクイズ画面"><br>
<sub>テレビ学習 · リモコンの方向キーで操作・問題の読み上げに対応</sub><br><br>

<img src="./docs/screenshots/ja/tv-flashcard.png" width="780" alt="Android TV での分散学習フラッシュカード"><br>
<sub>分散学習フラッシュカード · 解説を確認し、習得度に応じて次回の復習間隔を自動設定</sub>

</div>

---

## 保護者パネルで設定できる項目

| 設定項目 | 内容 |
|---|---|
| 1日の最大視聴時間 | 上限に達すると当日ロックされ、翌日にリセット |
| クリア報酬時間 | 1セット完了ごとにアンロックされる分数 |
| 1セットの問題数 / 正答率 | クリアに必要な問題数と合格ライン（%） |
| 1日の最大クリア回数 | 上限回数に達するとその日の新規アンロックを停止 |
| スケジュール管理 | 曜日・30分単位で視聴可能時間や学習時間帯を設定（日付跨ぎ・終日対応） |
| システム設定保護 | 制限中の設定画面起動をブロック（保護者認証で2分間一時許可） |
| 間隔反復（フラッシュカード） | 復習期限の来た問題を優先出題し、記憶の定着を最適化 |
| 誤答優先・追加練習 | 間違えた問題を優先出題し、しきい値超過で追加練習を自動追加 |
| 星別報酬 | 難易度（星1〜5）ごとに異なる報酬時間を設定 |
| 記述問題採点 | 保護者手動 / 外部 Agent / AI API による採点と合格点設定 |

---

## 仕組み（ローカル完結アーキテクチャ）

```
お子さま側アプリ（スマホ/タブレット版・TV 版）
├── 内蔵 Web UI：学習・フラッシュカード・ロック・ペアリング画面（オフライン動作）
├── 内蔵 HTTP サーバー：家庭内 LAN ポート 8099
└── ローカル SQLite：学習ルール・問題集・解答ログ・誤答ノート

保護者側（スマホ / PC ブラウザ）
└── QR コードまたは http://<端末IP>:8099/admin/ にアクセス → 管理パスワードでログイン
```

管理パスワードは初回設定時に端末ローカルへ保存されます。プロジェクト独自のクラウドサーバーやアカウント登録は一切ありません。

---

## よくある質問（FAQ）

**Q：クラウドアカウントや月額課金は必要ですか？**
A：不要です。問題集・ルール・解答履歴はすべて端末ローカルの SQLite に保存されます。AI 採点を利用する場合のみ設定した API へ送信され、**Local-Only プライバシー版**（`-PlocalOnly=true`）ではすべての外部通信が遮断されます。

**Q：対応している端末は？**
A：Android 5.0 以上の Android TV / Google TV / Fire TV / テレビボックス・タブレット・スマートフォンに対応しています（Samsung Tizen・LG webOS は非対応）。

**Q：子どもが強制終了やアンインストールをした場合は？**
A：他のアプリの上に重ねて表示・ユーザー補助・自動起動を有効にでき、保護者アプリからのワイヤレス ADB 権限修復でアンインストール保護も自動適用を試みます。

**Q：テレビを買い替えてもデータを移行できますか？**
A：保護者パネルの「設定 → 端末」から JSON バックアップを書き出し、新しい端末へインポートできます。

👉 **[さらに詳しい公式 FAQ を見る → StudyOnTV Website](https://chadyi.github.io/StudyOnTV/en/faq/)**

---

## ライセンス

個人・ご家庭での非商用利用に限りソースコードを公開しています。詳細は [LICENSE](./LICENSE) をご確認ください（MIT ライセンスではありません）。サードパーティ製コンポーネントのライセンスについては [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md) をご覧ください。
