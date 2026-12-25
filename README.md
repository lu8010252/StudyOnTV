<div align="center">

# 题了个题 · 平板 / 手机 / TV

### 先学再看 · 让每一点进步被看见

**Learn first. Watch later.** · 支持 Android 5.0+ 平板、手机与电视，无需自建服务器

[![Release](https://img.shields.io/github/v/release/chadyi/StudyOnTV?style=for-the-badge&label=Release)](https://github.com/chadyi/StudyOnTV/releases/latest)
[![Platform](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/chadyi/StudyOnTV)
[![Website](https://img.shields.io/badge/官网-在线体验-d8f45c?style=for-the-badge)](https://chadyi.github.io/StudyOnTV/)

</div>

---

**简体中文** · [繁體中文](./README.zh-TW.md) · [English](./README.en.md) · [Tiếng Việt](./README.vi.md) · [日本語](./README.ja.md) · [한국어](./README.ko.md) · [Español](./README.es.md) · [Français](./README.fr.md) · [Deutsch](./README.de.md) · [Русский](./README.ru.md) · [ไทย](./README.th.md) · [Bahasa Indonesia](./README.id.md)

## 安装与版本

- [**GitHub Release**](https://github.com/chadyi/StudyOnTV/releases/latest)：首选，含全部安装包
- [**Gitee 镜像**](https://gitee.com/chadyi/StudyOnTV)：代码、Tag 与安装包同步，适合国内下载；共享题库镜像见 [StudyOnTV-banks](https://gitee.com/chadyi/StudyOnTV-banks)
- **蒲公英备用下载**：[家长管理端](https://www.pgyer.com/tilegetijiazhangduan) · [手机 / 平板版](https://www.pgyer.com/StudyOnTVMobile) · [TV 版](https://www.pgyer.com/StudyOnTVTV)

| 版本 / 入口 | 安装位置 | 安装方式与所需权限 | 主要用途 | 联网策略 |
|---|---|---|---|---|
| **TV 版** | 智能电视、盒子、投影仪 | 用家长端 App 无线推送，或 U 盘 / 电脑 ADB；按需开悬浮窗、无障碍、使用情况访问 | 方向键答题与闪卡背诵、屏幕时长管控、内置局域网服务 | 本地优先，在线题库 / AI / 语音按需开启 |
| **手机 / 平板版** | 孩子用的安卓手机或平板 | 直接下载 APK 安装；按需开悬浮窗、无障碍、使用情况访问 | 触屏 / 手写 / 语音作答、防小窗与画中画绕过、应用时长管控 | 本地优先，在线题库 / AI / 语音按需开启 |
| **独立家长端 App** | 家长安卓手机 | 直接安装；仅需 `INTERNET` 与网络状态，零敏感权限 | 自动发现家中设备、免 U 盘免电脑无线 ADB 给电视装机与一键配权、多设备管理 | 仅局域网直连，可选外网反代 |
| **浏览器管理面板** | iPhone / 电脑 / 任意手机浏览器 | 无需安装，扫码访问 `http://<设备IP>:8099/admin/` | 管理规则、题库、批改与学情 | 同 Wi-Fi 局域网直连 |
| **EU 仅本地隐私版** | 电视 / 平板 / 手机 | 同标准版 | 编译期阻断更新、在线题库、节假日、云端 AI 与语音等全部公网请求 | 100% 离线零外联 |

首次打开设置管理密码，权限按需开启，也可先用纯学习模式稍后再开权限。覆盖升级直接安装，切勿先卸载旧版。完整步骤与各品牌电视开调试路径见 [docs/install.md](./docs/install.md)。

---

## 功能矩阵

题库、规则、学习记录与加练池全部保存在被控设备本地，不依赖自建服务器或账号体系：

| 模块 | 已支持能力 |
|---|---|
| **学习与记忆** | • **5 种题型**：单选、多选、判断、填空、主观题；内置 KaTeX 离线渲染 LaTeX 公式<br>• **多端作答**：电视方向键原生操作，平板与手机支持触屏、页内手写板与语音输入<br>• **4 种玩法 + 纯学习模式**：按组闯关、连续答对、答满 N 题计次、自由练习，支持一键切换「纯学习不锁屏」<br>• **记忆与复习**：自主学习中心、先背再测与艾宾浩斯 SM-2 间隔重复闪卡，支持「全部题 / 仅错题」范围<br>• **出题策略**：覆盖优先、新题优先、错题优先、随机出题；支持答错自动换题、按年级独立选科目、孩子自选年级、星级时长奖励与公益视频穿插 |
| **题库、朗读与 AI** | • **开箱题库与文件导入**：内置 50 道示例题，涵盖唐诗填空、100 以内加减法与英语基础单词；支持 Word `.docx`、PDF、Excel / CSV、Markdown、JSON 批量导入及 JSON 导出分享<br>• **在线与自动同步**：内置共享题库广场，自动切换 GitHub / Gitee 镜像；支持自定义题库源与定时拉取<br>• **BYOK AI 与 Agent**：内置 DeepSeek、通义千问、智谱、Kimi、硅基流动、OpenAI、本地 Ollama 预设；支持错题举一反三出题、主观题手动 / Agent / 多模态手写批改，也可将 [局域网接口](./docs/ai-api.md) 发给 Agent 直接写题<br>• **语音朗读与识别**：支持系统 TTS、Edge 神经语音与 DeepSeek 语音自动读题及解析，支持语音答题 |
| **时间与管控规则** | • **时长与组数**：每日总上限、每次答题解锁分钟数、每日最多组数、每日与开机免费额度<br>• **精细时段**：按周半小时网格设置「仅时段内可用」或「仅时段内需要答题」，时段外自由看不扣时长；可选节假日按周日时间与独立时区<br>• **特殊场景**：网课时段放行或计入、大人豁免时段、不计时应用白名单、定时护眼休息提醒<br>• **临时解锁**：家长一键按分钟放行、直到关机失效并识别电视息屏与假关机，或暂不限制 |
| **防绕过与后台保活** | • **防修改与防卸载**：锁定时禁止进入系统设置，家长验证后临时放行；支持防抢卸、可选设备管理员防卸载与隐藏桌面图标，标题连点 5 次或方向键「上」短按 5 次可重新打开验证入口<br>• **移动端防小窗**：手机和平板答题期间自动隐藏第三方悬浮小窗，并识别遮盖抖音等应用的系统画中画与厂商自由小窗<br>• **音视频与电源键**：弹题时暂停播放器并按需静音兜底，解锁后恢复音量；任意界面不拦截遥控器电源键<br>• **保活与排障**：接收开机与覆盖升级广播、双通道看门狗与同步自愈；保活页按电视与手机分别给出设置路径和可复制 ADB 命令 |
| **多孩子与学情推送** | • **多孩子隔离**：单台设备可建多个孩子档案，题库范围、规则、错题本、复习进度与观看时长完全独立，支持切换 PIN 锁<br>• **学情诊断**：记忆成熟度分布、题库覆盖率、分科目掌握度、近 14 天练习趋势与未来 7 天待复习预测<br>• **错题与加练**：自动沉淀错题本，支持累计答错自动加练与手动挑题加入加练池，跨天和重启均保留<br>• **每日学习日报**：定时推送今日答题量、正确率与观看时长到企业微信、飞书、钉钉、Bark、Server酱或自定义 Webhook |
| **多端协作与多语言** | • **局域网发现与同步**：UDP + mDNS 自动发现设备；多台电视和平板间一键同步题库、规则与孩子档案<br>• **备份与迁移**：支持全量 JSON 备份导出与跨设备增量合并导入<br>• **开放集成与多语言**：提供带鉴权的局域网 REST API，支持 Home Assistant 联动；四端内置 **12 种语言**，跟随系统并支持随时切换，深浅外观自适应 |

[玩法说明](./docs/gameplay.md) · [抽题偏好](./docs/pause-and-tune.md) · [星星屋积分同步](./docs/points-sync.md) · [新增需求使用说明](./docs/feature-requests.md) · [后台恢复与 tv-vigil 分析](./docs/background-recovery.md) · [iPad / 旧 Android / MAXHUB 支持范围](./docs/platform-support.md) · [题库与批改 API](./docs/ai-api.md) · [家庭自动化联动](./docs/integration.md) · [与 Home Assistant 联动](./docs/home-assistant.md) · [远程管理电视](./docs/remote-access.md) · [示例题库](./data/banks/open-play.json) · [题库格式参考](./docs/question-format.md)

---

## 截图

<div align="center">
<img src="./docs/screenshots/tablet-hub.png" width="780" alt="自主学习中心"><br><sub>自主学习中心 · 记忆复习、错题先背再测、闪卡背诵与闯关刷题</sub><br><br>
<img src="./docs/screenshots/tablet-quiz.png" width="780" alt="平板公式与主观题作答"><br><sub>平板学习 · 公式、语音与文字作答</sub><br><br>
<img src="./docs/screenshots/tablet-handwriting.png" width="780" alt="平板手写作答"><br><sub>页内手写作答 · 可提交家长、Agent 或多模态模型批改</sub><br><br>
<table><tr>
<td align="center"><img src="./docs/screenshots/phone-quiz.png" width="280" alt="手机公式与主观题作答"><br><sub>手机学习 · 与平板共用题库和规则</sub></td>
<td align="center"><img src="./docs/screenshots/parent-review.png" width="280" alt="家长批改与 AI 设置"><br><sub>家长批改与 AI 自动批改</sub></td>
</tr></table>

<br>

<img src="./docs/screenshots/tv-quiz.png" width="780" alt="电视端答题">
<br><sub>电视端答题 · 遥控器方向键选题，支持题目朗读</sub>

<br><br>

<img src="./docs/screenshots/tv-flashcard.png" width="780" alt="电视端艾宾浩斯闪卡背诵">
<br><sub>艾宾浩斯闪卡背诵 · 翻看解析并按熟练度自动安排下次复习间隔</sub>

<br><br>

<img src="./docs/screenshots/v0.3.0/tv-pair.png" width="780" alt="家长扫码连接">
<br><sub>家长用手机扫码，同一个 WiFi 即可管理</sub>

<br><br>

<img src="./docs/screenshots/v0.3.0/tv-lock-schedule.png" width="780" alt="未到可用时段">
<br><sub>未到可用时段时停留提示页，显示下次可用日期和时间</sub>

<br><br>

<table><tr>
<td align="center"><img src="./docs/screenshots/parent-home.png" width="220" alt="家长首页与临时解锁"><br><sub>首页状态 · 一键临时解锁与近 7 天记录</sub></td>
<td align="center"><img src="./docs/screenshots/parent-rules.png" width="220" alt="按周设置可用时间"><br><sub>学习计划 · 按周时段与节假日同步</sub></td>
<td align="center"><img src="./docs/screenshots/parent-wrongbook.png" width="220" alt="错题库与加练池"><br><sub>错题库 · 一键加入加练池</sub></td>
</tr></table>

<br>

<table><tr>
<td align="center"><img src="./docs/screenshots/parent-bank.png" width="220" alt="题库管理"><br><sub>题库管理 · 分库筛选与公式预览</sub></td>
<td align="center"><img src="./docs/screenshots/parent-ai-generate.png" width="220" alt="AI 错题举一反三出题"><br><sub>AI 智能出题 · 错题举一反三</sub></td>
<td align="center"><img src="./docs/screenshots/parent-log.png" width="220" alt="学情诊断与分科掌握度"><br><sub>学情诊断 · 记忆成熟度与分科掌握</sub></td>
</tr></table>

<br>

<img src="./docs/screenshots/parent-desktop.png" width="780" alt="电脑上的家长管理面板"><br><sub>电脑管理 · 规则、题库、批改与学情总览</sub>

</div>

---

## 工作原理

```
被控设备 App · 手机/平板包或独立 TV 包
├── 内置学习页：答题 / 锁屏 / 扫码页，离线可用
├── 内置 HTTP 服务：局域网 8099 端口
└── 本地 SQLite：规则 + 题库 + 事件记录

家长端 · 浏览器或独立家长端 App
└── 扫码或局域网发现 → http://<设备IP>:8099/admin/ → 密码或令牌鉴权
```

扫码仅打开局域网地址，管理面板和局域网 API 均需密码或令牌验证。

---

## FAQ

**Q：孩子把 App 强退了怎么办？**
A：按设备条件开启悬浮窗或无障碍并允许后台运行。系统强制停止应用、撤销权限或卸载会影响管控，重新打开后可在家长设置中调整权限。

**Q：支持开机自启动吗？**
A：已接入 Android 开机与部分快速开机广播。先打开 App 完成首次设置，并按厂商要求允许自启动与后台运行。小米等电视的遥控器待机、厂商清后台未必发送开机广播，需在实机验证，详见 [安装指南](./docs/install.md)。

**Q：支持哪些设备？**
A：Android 5.0+ 平板、手机和电视，厂商后台限制需在实机确认；鸿蒙 NEXT、Tizen、webOS 待支持。已实测机型见 [设备兼容性汇总](./docs/device-compat.md)。

**Q：数据会传到网上吗？**
A：题库和记录保存在被控设备。仅在家长主动开启 AI 批改或日报推送后，才会向所配置地址发起请求；项目第三方统计配置见 [统计说明](./docs/analytics.md)。

**Q：更换电视会丢数据吗？**
A：在手机管理页导出 JSON 备份，换电视后导入即可。

[查看更多常见问题 → 官方 FAQ](https://chadyi.github.io/StudyOnTV/faq/)

---

## 技术栈

| 层 | 技术 |
|---|---|
| Android 原生 | Kotlin，零第三方运行时依赖 |
| 学习页面 | 原生 ES5 + CSS，兼容老旧 WebView |
| 家长管理页 | React + shadcn/ui |
| 本地存储 | Android 内置 SQLite |
| 局域网通信 | Kotlin ServerSocket，HTTP/1.1 |

---

## 交流群

<div align="center">

<img src="./docs/wechat-group-2.jpg" width="200" alt="家长交流微信群二维码">

**家长交流群 3** · 使用问题、设备兼容和功能建议都可以在群里聊<br>
<sub>微信群二维码 7 天内有效，过期请在 <a href="https://github.com/chadyi/StudyOnTV/issues">Issues</a> 留言索取，也欢迎直接在 Issues 反馈</sub>

</div>

---

## 社区建议与致谢

- [LINUX DO](https://linux.do) **xiuweng**：提出手机管控、隐藏手势重开管理入口、答错累计加练与重启保留加练池。
- [LINUX DO](https://linux.do) **free-swimming**：提出题目星级难度与分难度时长奖励。
- **[Issue #2](https://github.com/chadyi/StudyOnTV/issues/2)**：补充修改密码、AI 服务预设与连接测试，改进题库管理，图表与公式按需加载。
- **[Issue #3](https://github.com/chadyi/StudyOnTV/issues/3)**：答题结果放在题目下方，显示正确答案、解析与鼓励语并由孩子手动继续，加强后台音频处理。
- **[Issue #4](https://github.com/chadyi/StudyOnTV/issues/4)**：区分可用时段与答题管控时段，增加自由时段、可选防卸载和音频静音兜底。
- **[Issue #5](https://github.com/chadyi/StudyOnTV/issues/5)**：补充开机启动说明。
- **[@yuandygo](https://github.com/yuandygo)** · [Issue #134](https://github.com/chadyi/StudyOnTV/issues/134)：梳理规则页家长文案，统一为「时间规则」「锁定时禁止改系统设置」「全天管控」「节假日按周日时间」，并补齐可用时间绿 / 灰图例。
- **[@WillRao](https://github.com/WillRao)** · [Issue #136](https://github.com/chadyi/StudyOnTV/issues/136)：提出错题库与「错题优先」，加练题从错题抽取，答对后回到正常顺序。

本项目已链接并认可 [LINUX DO](https://linux.do) 社区。

## License

源码可查阅，**仅限个人家庭使用**，禁止商业用途和二次分发。商业授权请通过 [GitHub Issues](https://github.com/chadyi/StudyOnTV/issues) 联系作者。
