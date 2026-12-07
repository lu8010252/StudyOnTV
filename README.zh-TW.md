<div align="center">

# 題了個題 · 平板 / 手機 / TV

### 先學習再看電視 · 讓每一點進步被看見

**Learn first. Watch later.** · 支援 Android TV / Google TV、平板與手機，免自建伺服器，離線題庫與隱私本地版一應俱全

[![Stars](https://img.shields.io/github/stars/chadyi/StudyOnTV?style=for-the-badge&logo=github&label=Stars)](https://github.com/chadyi/StudyOnTV/stargazers)
[![Release](https://img.shields.io/github/v/release/chadyi/StudyOnTV?style=for-the-badge&label=Release)](https://github.com/chadyi/StudyOnTV/releases/latest)
[![Website](https://img.shields.io/badge/官網-線上體驗-d8f45c?style=for-the-badge)](https://chadyi.github.io/StudyOnTV/)
[![Platform](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/chadyi/StudyOnTV)
[![License](https://img.shields.io/badge/license-Personal%20Use%20Only-orange?style=for-the-badge)](./LICENSE)

[![Trendshift: #1 Kotlin Repository of the Day](https://trendshift.io/api/badge/trendshift/repositories/338664/daily?language=Kotlin)](https://trendshift.io/repositories/338664)
[![Trendshift: #9 Kotlin Repository of the Week](https://trendshift.io/api/badge/trendshift/repositories/338664/weekly?language=Kotlin)](https://trendshift.io/repositories/338664)

</div>

---

[简体中文](./README.md) · **繁體中文** · [English](./README.en.md) · [Tiếng Việt](./README.vi.md) · [日本語](./README.ja.md) · [한국어](./README.ko.md) · [Español](./README.es.md) · [Français](./README.fr.md) · [Deutsch](./README.de.md) · [Русский](./README.ru.md) · [ไทย](./README.th.md) · [Bahasa Indonesia](./README.id.md)

---

## 安裝與下載

專為 **Android TV / Google TV 兒童螢幕時間管控** 與家庭自主學習打造。不同裝置安裝對應版本即可（共用同一套離線題庫與學習規則）：

- [**GitHub Releases 下載（含全部 APK 安裝包）**](https://github.com/chadyi/StudyOnTV/releases/latest)
  - **TV 版**：安裝於智能電視、Google TV、Android TV 電視盒或投影機。
  - **手機 / 平板版**：安裝於孩子使用的 Android 手機或平板。
  - **家長管理 App**：安裝於家長的 Android 手機，可自動探索區域網路內的裝置，並**免隨身碟、免電腦直接為電視無線安裝軟體並開啟權限**。
  - **隱私本地版（EU Local-Only）**：零外聯設計，僅在家庭區域網路與本機執行，適合重視資料隱私的家庭。

**安裝方式**：
- **孩子使用的手機 / 平板**：直接從 [GitHub Releases](https://github.com/chadyi/StudyOnTV/releases/latest) 下載手機／平板版 APK 安裝即可。
- **電視 / 電視盒**：若您使用 **Android 手機**，推薦先在手機安裝「家長管理 App」；電視開啟開發人員選項與網路偵錯後，在同一 Wi-Fi 下即可直接用家長管理 App 為電視無線安裝並一鍵設定權限（無需隨身碟或電腦）；也可透過隨身碟或電腦 ADB 安裝。
- **iPhone / 電腦家長**：無需安裝家長管理 App，直接掃描畫面 QR Code 或以瀏覽器開啟裝置顯示的區域網路網址即可管理。

首次開啟請設定管理密碼，權限可依需求開啟，也可先以「純學習模式」使用，日後再開啟螢幕管控權限。版本升級時請直接覆蓋安裝，切勿先解除安裝舊版，以免遺失題庫與學習記錄。

👉 **[完整安裝與各品牌電視開啟偵錯指南 → docs/install.md](./docs/install.md)**

---

## 核心特色與功能

孩子**先學習再看電視**，完成學習任務即可解鎖裝置使用時間，時間到後自動顯示新的學習任務。平板與手機支援觸控、LaTeX 公式、語音輸入與手寫作答，電視支援遙控器方向鍵操作。離線題庫、規則、使用記錄與加練池皆儲存在受控裝置本機。

- **開放多元題型**：支援單選、多選、是非、填空、問答題；題幹與選項支援 LaTeX 數學公式，完全離線渲染。
- **閃卡間隔重複（Spaced Repetition）**：內建記憶曲線排程，優先複習到期題目，答對延長複習間隔、答錯提前鞏固，學習進度跨重啟保留。
- **多種闖關玩法**：依組闖關、連續答對、自由練習，可自訂及格正確率與每組題量。時段支援「僅時段內可用」或「僅時段內需要答題」；後者在時段外可自由使用且不扣餘額，適合白天長輩看電視、傍晚再管控。
- **星級獎勵與累計加練**：1–5 星難度題目可分別設定獎勵時長（仍受每日上限約束）。答錯達閾值自動加入「加練池」，跨天與重啟皆保留，答對加練題逐題扣除。
- **問答與手寫批改**：支援家長手動批改、外部 Agent 批改，或設定 DeepSeek 等 OpenAI 相容 AI API（內建多種模型預設與本機 Ollama 區域網路支援）。
- **電視遙控器與音訊保護**：方向鍵即可完成選題、輸入與更新。學習頁彈出時會先暫停背景播放器並請求音訊焦點；若仍持續播放則自動靜音兜底，解鎖後恢復原有音量狀態。
- **深色 / 淺色主題**：電視預設深色護眼，手機與平板跟隨系統外觀，家長亦可於面板隨時切換。
- **管控防護與隱藏圖示**：可開啟「鎖定期間禁止修改系統設定」與裝置管理員防解除安裝保護；亦可在面板隱藏主畫面圖示，孩子不易誤點或隨手刪除，服務仍會在背景正常運作。
- **多語言支援**：四端原生內建 **12 種語言**（繁/簡中文、英、越、日、韓、西、法、德、俄、泰、印尼語），預設自動跟隨系統語言，亦可於設定中手動切換。
- **隱私本地版與本機架構**：所有孩子檔案、錯題庫、手寫圖片與規則皆存於裝置本機 SQLite 資料庫，無需註冊雲端帳號，亦支援純本地隱私版（`-PlocalOnly=true`）嚴格阻斷非必要外聯。

[玩法說明](./docs/gameplay.md) · [題庫與批改 API](./docs/ai-api.md) · [家庭自動化與 Home Assistant 整合](./docs/home-assistant.md) · [遠端管理電視](./docs/remote-access.md) · [示例題庫](./data/banks/open-play.json) · [題庫格式參考](./docs/question-format.md)

---

## 畫面預覽

<div align="center">

<img src="./docs/screenshots/zh-TW/tablet-hub.png" width="780" alt="自主學習中心"><br><sub>自主學習中心 · 今日記憶複習、錯題先背再測、閃卡背誦與闖關刷題</sub><br><br>

<img src="./docs/screenshots/zh-TW/tablet-quiz.png" width="780" alt="平板公式與問答題作答"><br><sub>平板學習 · 支援 LaTeX 公式、語音與文字作答</sub><br><br>

<img src="./docs/screenshots/zh-TW/tablet-handwriting.png" width="780" alt="平板手寫作答"><br><sub>頁內手寫作答 · 可送交家長、Agent 或多模態 AI 模型批改</sub><br><br>

<table><tr>
<td align="center"><img src="./docs/screenshots/zh-TW/phone-quiz.png" width="240" alt="手機學習作答"><br><sub>手機學習 · 與平板共用離線題庫與規則</sub></td>
<td align="center"><img src="./docs/screenshots/zh-TW/parent-home.png" width="240" alt="家長首頁與臨時解鎖"><br><sub>家長首頁 · 一鍵臨時解鎖與近 7 天記錄</sub></td>
<td align="center"><img src="./docs/screenshots/zh-TW/parent-review.png" width="240" alt="家長批改與 AI 設定"><br><sub>家長批改與 AI 自動批改</sub></td>
</tr></table>

<br>

<table><tr>
<td align="center"><img src="./docs/screenshots/zh-TW/parent-wrongbook.png" width="240" alt="錯題庫與加練池"><br><sub>錯題庫 · 一鍵加入加練池</sub></td>
<td align="center"><img src="./docs/screenshots/zh-TW/parent-ai-generate.png" width="240" alt="AI 錯題舉一反三出題"><br><sub>AI 智慧出題 · 錯題舉一反三</sub></td>
<td align="center"><img src="./docs/screenshots/zh-TW/parent-log.png" width="240" alt="學習診斷與分科掌握度"><br><sub>學習診斷 · 記憶成熟度與分科掌握</sub></td>
</tr></table>

<br>

<img src="./docs/screenshots/zh-TW/parent-desktop.png" width="780" alt="電腦上的家長管理面板"><br><sub>電腦管理面板 · 規則、離線題庫、批改與學習總覽</sub>

<br><br>

<img src="./docs/screenshots/zh-TW/tv-quiz.png" width="780" alt="電視端答題"><br><sub>電視端答題 · 遙控器方向鍵選題，支援題目語音朗讀</sub>

<br><br>

<img src="./docs/screenshots/zh-TW/tv-flashcard.png" width="780" alt="電視端閃卡背誦"><br><sub>閃卡間隔重複 · 翻看解析並依熟練度自動安排下次複習間隔</sub>

</div>

---

## 家長可設定項目

| 設定項目 | 說明 |
|---|---|
| 每日觀看上限 | 超出後當天鎖定，隔天自動重設 |
| 每次答題解鎖 | 完成一組題目後解鎖的觀看分鐘數 |
| 每組題量與正確率 | 自訂每組題數與及格正確率百分比 |
| 每日過關組數上限 | 達到每日組數上限即鎖定 |
| 時間規則 | 依週設定可用／管控時段（每格 30 分鐘），支援跨午夜、國定假日依週日計算與自訂時區 |
| 系統設定防護 | 管控期間攔截系統設定，家長驗證後臨時放行 2 分鐘 |
| 閃卡間隔重複 | 開啟後優先抽取到期複習題，再補充新題 |
| 錯題優先與加練 | 答錯題目優先重練，累計錯題自動進入加練池 |
| 玩法模式 | 依組闖關、連續答對、自由刷題、公益影片學習 |
| 星級獎勵 | 分別設定 1–5 星題目的時長獎勵 |
| 問答題批改 | 家長手動、外部 Agent 或 AI API 批改，支援及格分與評分標準 |

---

## 運作架構

```
受控裝置 App（手機 / 平板版 APK，獨立 TV 版 APK）
├── 內建學習頁：答題 / 閃卡 / 鎖定頁 / QR Code 連線頁（完全離線可用）
├── 內建 HTTP 服務：區域網路 8099 連接埠
└── 本機 SQLite：學習規則 + 離線題庫 + 作答與使用記錄

家長端（手機瀏覽器 / 電腦 / 獨立家長管理 App）
└── 掃描 QR Code → http://<裝置IP>:8099/admin/ → 輸入管理密碼
```

管理密碼於首次使用時在本機設定。區域網路面板與所有 API 均需驗證密碼；無任何專案自建雲端伺服器或帳號系統。

---

## 技術架構

| 層級 | 技術選型 |
|---|---|
| Android 原生 | Kotlin，零第三方執行期依賴 |
| 學習頁面 | 原生 ES5 + CSS，相容 Android 5.0+ 舊版 WebView |
| 家長管理面板 | React + TypeScript + shadcn/ui |
| 本機儲存 | SQLite（Android 內建） |
| 區域網路通訊 | Kotlin ServerSocket，HTTP/1.1 |

---

## 常見問題（FAQ）

**Q：資料會上傳到雲端嗎？**
A：不會。題庫、規則與作答記錄全部儲存在本機 SQLite。僅在開啟並自行填入 AI API Key 時才會向指定模型發送請求；若使用 **EU 僅本地隱私版**（`-PlocalOnly=true`），所有公網外聯將被徹底阻斷。

**Q：支援哪些裝置？**
A：支援 Android 5.0 以上的 Android TV、Google TV、電視盒、投影機、平板與手機（不含三星 Tizen、LG webOS 與純血鴻蒙 NEXT）。

**Q：孩子強制退出或重開機搶先解除安裝怎麼辦？**
A：建議開啟懸浮窗、無障礙與開機自啟動權限；使用獨立家長管理 App 進行無線 ADB 權限修復時，也會自動嘗試補齊防護權限與防解除安裝保護。

**Q：更換新電視會遺失題庫嗎？**
A：不會。可於家長面板「設定 → 裝置」匯出完整 JSON 備份，再匯入新裝置即可還原。

👉 **[查看更多完整問答 → 官方權威 FAQ](https://chadyi.github.io/StudyOnTV/faq/)**

---

## 授權條款（License）

原始碼公開供查閱，**僅限個人家庭非商業使用**，禁止商業用途與二次分發。詳細條款請見 [LICENSE](./LICENSE)，第三方元件聲明請見 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)。歡迎透過 [GitHub Issues](https://github.com/chadyi/StudyOnTV/issues) 回報問題與建議。
