# 二改同步记录：上游 v0.7.7+（2026-12-26）

## 同步范围

- 二改版 v0.9.7（versionCode 54，上次同步上游 v0.6.4）→ **v0.9.8（versionCode 55）**
- 上游：chadyi/StudyOnTV `v0.6.4` → `bfe4ca8`（v0.7.7 + 3 个提交：分屏锁屏修复、RELAY_URL 打包注入、远程维护提示），共 164 个提交
- 合并方式：以 v0.6.4 为三方合并基线（base=v0.6.4，ours=二改 main，theirs=上游 main），二改功能逐项移植到上游新结构上，而不是整文件保留旧版
- 数据库版本 13 → **14**：二改的 13 = 上游 11 + 星星屋积分表；14 = 上游 12（runtime_docs 表）+ 13（last_wrong_answer 列）+ 积分表兜底创建。升级映射写在 `StoreSchema.kt` 注释里，积分账本数据保留

## 保留的二改功能

星星屋积分同步、一键授权、每分钟保活自唤醒、无障碍自愈、抽题最低星级/抽题偏好、极米拦截页兜底（悬浮窗挂上 1.5 秒后拉 Activity）、UsageBackfill、grade4 数学题库、adb-watchdog、debug.keystore、自有 CI（`.github/workflows/apk.yml`）。

更新检查只看二改仓库 `lu8010252/StudyOnTV` 的 GitHub Release；上游蒲公英通道、Bugly 崩溃上报保持关闭（`BuglyInit.APP_ID` 为空）。上游的 `site/`、上游 workflows、issue/PR 模板、`update.json` 保持删除。

## 热更新与远程控制：关闭（2026-12-26 决定）

上游 v0.7.x 新增了签名 runtime 热更新内核和远程控制 Beta。两者的默认通道都指向**上游**（GitHub raw / 蒲公英 appKey 拉内核、打包注入的中继地址），直接启用会把上游内核推到二改版上、冲掉二改功能，或连到上游中继。因此本版在源头关闭，内置的 runtime 代码随整包发布、照常运行，只是不再联网拉新内核/建远程连接：

| 关闭点 | 文件 / 函数 |
| --- | --- |
| TV/手机热更检查、下载、自动应用 | `RuntimeManager.kt`：`FORK_HOT_UPDATE_ENABLED = false`，`init` 只激活内置模块不加载磁盘内核，`startCheck/checkNow/autoApplyIfReady` 空操作，`startUpdate` 返回 403 `fork_disabled` |
| TV/手机远程中继连接与配对 | `runtime/RuntimeRemoteRelay.kt`：`FORK_REMOTE_ENABLED = false`，`start()` 不建连，`/api/remote-relay` 返回禁用状态；`RuntimeEntryImpl` 能力列表移除 `remoteRelay` |
| 家长端热更 | `parent/ParentRuntimeManager.kt`：`FORK_HOT_UPDATE_ENABLED = false`，不加载已下载内核、不查清单 |
| 家长端远程隧道/探测 | `parent-runtime/ParentRemoteTunnel.kt`：`FORK_REMOTE_ENABLED = false`，`probeRemote` 直接返回错误，隧道 `start()` 抛错 |
| 家长端更新检查/蒲公英直链 | `parent/ParentUpdater.kt`：`check` 直接回调无更新，`fetchPgyerDirectApkUrl` 返回 null；清单/回退地址改指二改仓库 |
| 家长端给电视装包 | `parent/ReleaseApkFetcher.kt`：去掉蒲公英拉包，只认二改仓库 `update.json`（当前仓库未发布该文件，在线获取会失败并提示改选本地安装包，不会装上上游包） |
| 整包更新下载候选 | `Updater.kt`：剔除蒲公英直链，只用二改仓库 Release / 家长配置的镜像 |

题库广场（`BankMarket.kt`，上游共享题库 `chadyi/StudyOnTV-banks`）是内容订阅、不是装包通道，保持开启。

## 如何重新开启

1. **热更新**：需要二改自己的 runtime 发布通道——用二改密钥签名 runtime 包、发布 `runtime.json` 清单到二改仓库（或自建 CDN），把 `RuntimeManager` 的清单地址/蒲公英 appKey 换成二改的，再把 `FORK_HOT_UPDATE_ENABLED` 改回 `true`。家长端同理（`parent-runtime.json`）。
2. **远程控制**：需要自建中继服务，打包时通过 `local.properties` / 环境变量 `RELAY_URL` 注入二改中继地址（仓库内默认为空），再把 TV 侧 `RuntimeRemoteRelay.FORK_REMOTE_ENABLED` 与家长端 `ParentRemoteTunnel.FORK_REMOTE_ENABLED` 改回 `true`，并恢复 `RuntimeEntryImpl` 能力列表里的 `remoteRelay`。

## 已知事项

- 家长端 App 二改 CI 不构建；其版本号沿用上游 `parent-version.properties`（0.7.6/85），与电视端 0.9.8/55 独立。
- 上游 Impl 拆分后的逻辑全面生效（恢复了上游 status/answer 等修复），与 v0.9.7 实际行为有差异，需真机回归：极米保活/无障碍、积分同步、一键授权、DB 13→14 升级、抽题最低星级、LanServer 抢端口。
