# 答错后自动换题验证记录

验证日期：2026-11-29。基于 main 的 `9dffc919`（v0.5.17），PR 分支 `feat/wrong-answer-next-pr-20261129`。

## 配置与行为

家长面板「学习计划 → 答题与奖励 → 更多答题与显示设置 → 答错后自动换新题」，配置键 `wrongAnswerNext`，默认关闭，按孩子保存，新轮次生效。

开启后，答错等待已有 `wrongReviewSeconds` 结束自动进入当前答题范围内的随机其他题，优先本轮尚未出现的题；用尽后循环但不紧接重复刚答错题。仅有一道有效题时提示并继续原题。0 秒立即推进，末题进入结算。答对后的选题规则不变。

选择、填空及经家长/AI 批改的主观/手写题均支持；批改意见与原解析一起展示。刷新或重开页面恢复剩余解析时间，纯学习和自由时段也不会被学习中心截断；推进后清除批改通知，避免重复弹出。正确数、奖励和加练计数沿用原规则。

## 验证结果

- `cd parent-ui && npm test && npm run build`：通过，包含真实 ES5 脚本的假时钟反馈和页面恢复测试、类型检查及仓库守卫。
- `cd app/native && gradle testTvDebugUnitTest testMobileDebugUnitTest :parent:testDebugUnitTest assembleTvDebug assembleMobileDebug :parent:assembleDebug --no-daemon`：通过。TV 188、Mobile 188、Parent 22 项，共 398 项单元测试，失败 0。
- `gradle assembleTvDebug assembleMobileDebug -PlocalOnly=true --no-daemon`：通过。
- Android 9 TCL 真机：独立 `.debug` 应用运行 `am instrument -w -e wrongAnswerNext 1 com.studyontv.tv.debug.test/com.studyontv.tv.RegressionInstrumentation` 通过。两个安装包的 SHA256 均与最终构建一致。
- 仪器专项使用 `wrong-answer-next-regression.db`，结束删除。覆盖默认重练、随机去重、题库/科目/年级/启用过滤、单题兜底、重复提交幂等、重建及模拟重启倒计时、配置快照与孩子隔离、奖励加练、主观批改 0/60 秒、纯学习/自由时段恢复、损坏反馈回退，以及长排除集合和带引号题目 ID。
- 红绿证据：旧版本在「启用后答错必须换题」断言失败；遗漏的异步批改路径在「批改判错也必须进入自动解析流程，包含 0 秒」断言失败；最终版本全部通过。网页自动推进与纯学习恢复用例同样先失败后通过。
- 同一功能代码合入 v0.5.17 后，再次在 Android 9 TCL 设备的独立正式构建中运行上述状态机专项，结果通过。专项始终使用临时数据库，未向家庭题库写入测试答案。
- 需求与代码质量独立审核通过。临时测试组件及下载转发已移除。

## 验证范围

手机 / 平板仅完成单元测试与构建，尚未做触屏真机验收。家长端界面使用内置开发预览数据检查，见下方截图。此 PR 不更改上游版本号、包名、签名或发布配置；正式发版由维护者决定。

## 配置界面

默认关闭，保持原有答题行为：

![自动换题默认关闭](images/wrong-answer-next-off.png)

开启后沿用已有解析时间，解析结束随机进入其他题目：

![自动换题开启](images/wrong-answer-next-on.png)
