# 安装指南

支持 Android 5.0 及以上设备；Android 4.x、鸿蒙 NEXT、Tizen 与 webOS 暂不支持。

## 安装到手机或平板

优先从 [GitHub Release](https://github.com/chadyi/StudyOnTV/releases/latest) 下载对应设备的正式 APK。无法访问 GitHub 时可使用蒲公英备用入口：[家长管理端](https://www.pgyer.com/tilegetijiazhangduan)、[手机 / 平板版](https://www.pgyer.com/StudyOnTVMobile)、[TV 版](https://www.pgyer.com/StudyOnTVTV)。手机和平板直接打开 APK 安装，允许当前下载工具安装应用。

**安卓手机给电视无线装机**：免 U 盘、免电脑。先在家长安卓手机安装「家长管理端」`StudyOnTV-Parent`，按下方第一步在电视开启 USB 调试与网络调试后，手机与电视连接同一 Wi-Fi，在家长管理端点击「给电视装机」即可推送安装 TV 版并一键开启悬浮窗、使用情况访问与无障碍权限。

首次打开先设置管理密码，权限可按需开启；不开权限也可进入家长设置或学习。电视无法开启无障碍时，可用悬浮窗管理。另一台家长设备用家长管理端或浏览器扫码，输入管理密码即可连接。受控设备本身可连点标题 5 次或短按遥控器「上」5 次，验证密码后重新打开连接页。

以下为电视开启调试与电脑或 U 盘安装方法。

---

## 第一步：开启 ADB 调试

1. **打开开发者选项**：设置 → 关于 / 关于本机 → 连点「版本号」或「内部版本号」**7 次** → 返回上一级出现「开发者选项」。
2. **打开调试开关**：进入开发者选项 → 打开 **USB 调试**；走无线连接时同步打开 **网络调试 / ADB over network**。
3. **记下电视 IP**：设置 → 网络 / 关于，形如 `192.168.1.100`。

### 三种连接方式

| 方式 | 电视端设置 | 电脑端命令 |
|---|---|---|
| **无线 · 推荐** | USB 调试 + 网络调试 | `adb connect 192.168.1.100:5555` |
| **有线** | USB 调试 | 用 USB A-A 双公头线连电脑与电视 → `adb devices` |
| **配对码 · Android 11+** | 开发者选项 → 无线调试 → 使用配对码配对 | `adb pair 192.168.1.100:37861` → 输入电视 6 位码 → `adb connect 192.168.1.100:<端口>` |

首次连接时电视会弹出「允许 USB 调试 / 允许网络调试」，**点击确定**，否则状态会一直停在 `unauthorized`。

### 各品牌开 ADB 的位置

| 品牌 | 路径 |
|---|---|
| 小米 / Redmi | 设置 → 关于 → 连点「产品型号」→ 开发者选项 |
| TCL / 雷鸟 | 设置 → 关于 → 本机信息 → 遥控器按「上 下 左 右」→ 底部「更多」→ ADB |
| 索尼 | 设置 → 设备偏好设置 → 关于 → 连点「内部版本号」7 次 |
| 海信 / Vidda | 关于页面开开发者选项，部分型号有专门菜单 |
| 创维 / 酷开 | 关于页面或开发者菜单 |
| 康佳 / 长虹 | 按具体型号查找开发者选项 |
| OPPO | 设置 → 系统 → 关于本机 → 设备型号 + 按键组合 |

---

## 第二步：装包

### 方式 a：交给 Agent

复制以下指令发给任意可执行命令的 AI Agent，如 Claude Code、Cursor、Codex、通义灵码或 WorkBuddy：

```
帮我在这台电视上安装 StudyOnTV。ADB 调试已经开好了。
电视 IP：<填>

1. 优先从 https://github.com/chadyi/StudyOnTV/releases/latest 下载 TV APK；无法访问时再从 https://www.pgyer.com/StudyOnTVTV 下载
2. adb connect <IP>:5555，然后 adb devices 确认设备出现；
   没出现就等我到电视上点「允许」，还是不行再告诉我怎么处理
3. adb install -r <刚下载的 apk>
4. adb shell monkey -p com.studyontv.tv -c android.intent.category.LAUNCHER 1 打开应用
5. 最后列出可以按需开启的权限：显示在其他应用上层、使用情况访问、无障碍、自启动；不要求全部开启

报错你先自己排查并修复；确实修不了，再把错误原文和你建议我自己动手的解决办法一起告诉我。
```

### 方式 b：手动 ADB

```bash
adb connect 192.168.1.100:5555     # 换成电视 IP
adb devices                        # 出现 device 即连接成功
adb install -r StudyOnTV.apk       # 看到 Success 即安装完成
adb shell monkey -p com.studyontv.tv -c android.intent.category.LAUNCHER 1
```

装完建议关闭 ADB 调试以减少暴露面。

### 方式 c：图形界面工具

| 工具 | 运行环境 | 许可 | 特点 |
|---|---|---|---|
| [tvhelper-docker](https://github.com/wukongdaily/tvhelper-docker) | Docker：电脑 / NAS / 软路由 / OpenWrt | GPL-3.0 | 网页上传装包、批量装、支持 XAPK / APKM |
| [SmartTV-Toolkit](https://github.com/xiazheteng8/SmartTV-Toolkit) | Windows | 未标注许可，仅参考思路 | 国产电视品牌适配、扫已装应用、投屏遥控 |
| [android-tv-toolkit](https://github.com/VictorTran1023/android-tv-toolkit) | ADB 工具箱 | MIT | 各品牌开 ADB 路径、`adb unauthorized` 重握手、分品牌安装通道 |
| [Android-TV-Desktop-Toolkit](https://github.com/deepsadness/Android-TV-Desktop-Toolkit) | Windows / macOS | AGPL-3.0 | 图形化装包、投屏录屏、电脑当遥控器 |
| [TvToolsPro](https://github.com/deekshith0509/TvToolsPro) | 手机 | 实验性 | 手机无线 ADB 装包，无需电脑 |

### 方式 d：U 盘安装

1. 将 U 盘格式化为 **NTFS**，APK 放根目录。
2. 插入电视 → 打开文件管理器或媒体播放器 → 点击 APK 安装。
3. 提示「未知来源」时在设置中允许后再装一次。

- **TCL / 雷鸟 2026 年 12 月及之后新固件**：全局封禁 ADB、文件管理器与第三方市场安装，均返回 `INSTALL_FAILED_VERIFICATION_FAILURE`。请改走官方侧载通道：**U 盘 → TCL 安全卫士 → 应用管理 → 应用安装 → 选择 APK**；若安全卫士被禁用，先执行 `adb shell pm enable com.tcl.guard` 恢复。
- 部分海信、创维、华为智慧屏**禁止安装第三方应用**，无法通过 U 盘安装，需使用 ADB。

---

## 家长面板地址

装好后电视屏幕会显示二维码和地址，形如 `http://192.168.1.30:8099/`。同一局域网下的手机或电脑浏览器直接打开该地址即进入家长面板，`.../admin` 与 `.../admin/` 指向同一入口。电视自身学习页仅访问 `127.0.0.1`。

**固定局域网 IP**：电视重启后路由器可能分配新 IP，本应用无权修改系统网络配置，需按以下方式之一设置一次：

| 做法 | 适用范围 | 说明 |
|---|---|---|
| 路由器固定 DHCP 租约，绑定电视 MAC | 所有电视，推荐 | 电视端保持 DHCP 不改配置，路由器每次分配同一 IP |
| 电视系统手动设静态 IP：设置 → 网络 → 高级 | 大部分电视 | 需填对网关和 DNS，否则无法联网或检查更新 |
| `adb root` 后修改 Wi-Fi 配置 | 仅 root / userdebug 固件 | 普通应用与普通 adb shell 无法修改系统网络配置 |

**跨网络远程管理**：面板默认仅对局域网开放，外网访问需借助 Tailscale、Lucky 或 frp，做法见 [远程管理电视](./remote-access.md)。

---

## 按需开启权限

| 权限 | 位置 | 作用 |
|---|---|---|
| 显示在其他应用上层 | 设置 → 应用 → 特殊权限 | 到时间后弹出学习页，无需强制开启无障碍 |
| 使用情况访问 | 设置 → 应用 → 特殊权限 → 使用情况访问 | 识别应用、准确计时，并配合悬浮窗拦截系统设置；桌面与系统设置默认不扣时，桌面内播放音视频时仍正常计时 |
| 无障碍服务 | 设置 → 无障碍 → 已下载的服务 → 题了个题 | 及时识别应用切换并显示学习页，可选 |
| 自启动 / 后台白名单 | 设置 → 应用 → 自启动管理 | 减少系统清理，适合电视后台运行 |
| 防卸载 · 可选 | App 权限页 → 防卸载 → 设备管理员授权 | 需先解除管理员才能卸载，家长可随时在设置中解除 |

只开启悬浮窗、未授应用识别权限时，按离开学习页后的亮屏时间计时，包含桌面停留时间。未开启任何权限时，仍可学习和管理题库，暂不拦截其他应用。

创维酷开等精简了「显示在其他应用上层」入口的电视，可用 ADB 授权：

```bash
adb shell appops set com.studyontv.tv SYSTEM_ALERT_WINDOW allow
```

调试包将包名替换为 `com.studyontv.tv.debug`。授权后重开一次 App，在家长面板「设置 → 设备与保活」可查看服务、悬浮窗、使用情况和无障碍状态。Android 10+ 若系统拒绝悬浮窗，App 会尝试拉起全屏学习页并发送一条「到学习时间了」通知兜底。

电视系统调大字体时，学习页不随系统字体放大，仅按家长面板「学习页字号」缩放；题干或选项超出单屏时自动收紧排版，仍放不下时允许整页滚动。系统无「无障碍」入口的电视，面板显示「未开启，可以忽略」，不影响悬浮窗与使用情况访问计时。

规则中的「锁定时禁止改系统设置」默认开启，自由时段不拦截，家长在设备验证密码后可临时进入。可靠拦截系统设置依赖无障碍，或悬浮窗配合使用情况访问；仅开悬浮窗时无法准确区分系统设置。

### 开机启动与小米 / Redmi 复活权限

首次设置完成后，App 会监听 Android 开机、部分电视快速开机及覆盖安装广播以恢复前台服务，仍需在厂商设置中允许自启动与后台运行。小米等电视的遥控器待机与关机清后台未必发出开机广播，系统强停或禁用后台启动后仍需重新打开 App。

部分小米 / Redmi TV 固件无自启动白名单入口。若出现「打开正常、退回桌面数秒后管理页断开」，应通过日志区分崩溃与厂商强停：`has system window, so kill it`、`PeriodicCleaner`、`killAllThirdApp`、`Force stopping` 分别对应系统窗口策略、周期清理与待机清理，参见 [#43](https://github.com/chadyi/StudyOnTV/issues/43)、[#48](https://github.com/chadyi/StudyOnTV/issues/48)、[#73](https://github.com/chadyi/StudyOnTV/issues/73)、[#219](https://github.com/chadyi/StudyOnTV/issues/219)。

部分小米 / 红米电视冷启动会关闭 ADB 调试开关，但已授予本应用的权限通常会保留。装机时补开以下两条权限后，退桌面被强停约 0.5 秒内可自动拉活进程与 `8099` 面板；独立家长端 App 的「一键配权限」已自动包含这两条：

```bash
# 1. 开启通知监听复活通道：仅利用系统重绑生命周期，不读取通知内容
# Android 9+ 优先第一条；Android 5–8 用第二条，注意保留原有值
adb shell cmd notification allow_listener com.studyontv.tv/com.studyontv.tv.RevivalListener
# 若提示 Unknown command，改为非破坏性追加：
# adb shell settings put secure enabled_notification_listeners "<原有值>:com.studyontv.tv/com.studyontv.tv.RevivalListener"

# 2. 授予无障碍自愈权限：系统强停摘掉无障碍后自动写回
adb shell pm grant com.studyontv.tv android.permission.WRITE_SECURE_SETTINGS
```

**悬浮窗权限必须保持 `allow`，不要设为 `ignore`**。在 `MiTV-ANTL0` 等部分老小米电视上设为 `ignore` 会导致反复弹窗刷屏且仍被强停。

部分机型报告关闭悬浮窗、仅保留无障碍与使用情况访问后存活更稳，但依赖具体固件，且 Android 10+ 后台全屏启动可能受限，改动后需实测能否按时拦截视频应用。规则里的「显示剩余时间角标」仅控制角标显隐，不移除服务 anchor 窗口，也不等同于撤销悬浮窗权限。

首次配置后建议分别测试遥控器待机唤醒与断电冷启动，再于家长端「设置 → 设备与保活」核对状态。若无障碍已授权但未连接，在系统设置里关开一次；被系统撤销则需重新授权。开放问题见 [issue 排查记录](./issue-triage.md)，用常开电脑或 NAS 做外部 ADB 保活见 [外部看门狗与 tv-vigil 源码分析](./background-recovery.md)。

### 应用更新

家长面板检查更新仅查询蒲公英，发版须将 APK 同步上传到蒲公英。TV 版与手机 / 平板版分别更新，下载后校验包名、版本与签名，覆盖安装保留本地数据。

Android 8 起「安装未知应用」按应用单独授权。新装电视默认未开启时，更新页会显示「去允许安装应用」，进入系统设置开启后返回再点一次即可。安装走系统 PackageInstaller，失败原因原文写入诊断日志和面板「上次安装失败」；少数定制电视限制后台拉起安装确认页时会自动退回系统安装器，均失败时再用「手动下载」或 ADB 安装。

<img src="./screenshots/v0.3.0/setup-mobile.png" width="260" alt="手机权限页：未授权也可进入设置和学习">

<img src="./screenshots/v0.3.0/setup-tv.png" width="760" alt="电视权限页：只开悬浮窗即可启用简易管理">

---

## 装不上排查

| 现象 | 原因 | 处理 |
|---|---|---|
| 「应用未安装」或解析包错误 | 系统低于 Android 5.0 | 暂不支持 |
| 没有「未知来源」开关 | 各厂商菜单命名不同 | 在系统设置搜索「安全」或「安装」 |
| `adb connect` 拒绝或超时 | 未开网络调试或端口不同 | 返回第一步核对第 2 步开关与端口 |
| `adb unauthorized` 且电视不弹窗 | 厂商 adbd 公钥格式特殊 | 使用 android-tv-toolkit 的重握手流程 |
| `INSTALL_FAILED_VERIFICATION_FAILURE` | TCL 新固件封禁 ADB 与文件管理器安装 | 用 U 盘经「TCL 安全卫士 → 应用管理 → 应用安装」侧载 |
| U 盘插入无反应 | 文件管理器不识别文件系统 | 换 NTFS 格式 U 盘，或改用 ADB |
| 安装后闪退 | 电视 WebView 版本过老 | 在 Issues 或交流群反馈具体型号 |
| 华为鸿蒙 NEXT / 三星 Tizen / LG webOS | 非 Android 系统 | 暂不支持 |
