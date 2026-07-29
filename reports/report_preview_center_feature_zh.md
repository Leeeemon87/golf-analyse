# Golf Analyzer 报告预览中心功能说明

更新日期：2026-07-22
功能范围：报告章节选择、实时预览、复制文本、系统分享和旧历史兼容

## 1. 优化目标

原有流程点击“分享报告”后立即进入系统分享面板，用户无法在发送前检查最终内容，也不能按使用场景精简报告。本轮将入口升级为独立的“报告预览中心”，让用户先确认内容，再决定复制或分享。

该功能属于结果应用层扩展，不改变姿态评分、阶段节点、可信度或个人基线算法。

## 2. 页面能力

报告预览中心提供：

- 完整纯文本预览；
- 完整版、教练版和精简版快捷模板；
- 当前章节数和字符数统计；
- 评分可信度开关；
- 个人基线开关；
- 挥杆节奏开关；
- 训练重点开关；
- 一键复制到系统剪贴板；
- 通过 Android 系统分享面板发送 `text/plain`。

用户每次切换选项后，预览、章节数和字符数会立即同步更新，复制与分享使用的都是屏幕当前版本。

模板与选择记忆的详细规则见 `reports/report_templates_preferences_feature_zh.md`。

## 3. 必选与可选内容

以下内容始终保留：

- 报告标题、职业参考、总分和等级；
- 有效阶段数；
- 按真实 `positionIndex` 排列的阶段分数；
- “2D 动作相似度不等于差点或击球结果”说明。

以下内容允许独立关闭：

- 评分可信度；
- 个人基线；
- 挥杆节奏；
- 训练重点。

这样既避免用户误删报告的核心判读依据，也能针对训练群、教练沟通或个人备忘录生成不同精简程度的文本。

## 4. 旧历史兼容

预览页只显示实际存在的可选章节。例如旧历史没有个人基线或评分可信度时，相应复选框会隐藏，而不是显示空章节。阶段分数不存在时仍可展示总分和能力边界说明。

页面所需文本章节通过 Intent 字符串参数传递，不依赖临时文件；进程内打开页面时不需要重新请求后端。

## 5. 复制与分享

“复制文本”使用 Android `ClipboardManager`，复制标签为 `Golf Analyzer 挥杆分析报告`。复制成功后页面给出明确提示。

“系统分享”使用：

```text
Intent.ACTION_SEND
MIME type: text/plain
EXTRA_SUBJECT: Golf Analyzer 挥杆分析报告
EXTRA_TEXT: 当前预览文本
```

系统分享面板只会收到用户当前勾选后的文本。

## 6. 隐私边界

本轮没有新增视频、图片或文件读取能力。预览文档仍不包含：

- 原始或裁剪视频；
- 用户/职业参考动作图片；
- 缓存目录、本地路径或内容 URI；
- 历史记录 ID；
- 后端 IP、端口或接口地址；
- 账户和设备标识。

## 7. 自动化验证

新增测试覆盖：

- 关闭四个可选章节后，核心结果继续保留；
- 未选择的章节不会出现在输出文本；
- 文档只暴露当前历史实际具备的章节；
- 章节计数跟随用户选择变化。

当前 Android 单元测试共 27 项，失败 0、错误 0、跳过 0；后端算法测试 14 项全部通过；Debug APK 构建成功。

Pixel 8 模拟器端到端验证结果：

- 最新 73 分、12 阶段记录默认显示 7 个章节、516 字；
- 关闭全部四个可选章节后实时变为 3 个章节、285 字；
- 精简预览不含可信度、基线、节奏和训练重点，但继续包含 P01-P12 与 2D 说明；
- 剪贴板服务收到当前 285 字精简报告，标签和 MIME 类型均正确；
- 系统分享面板收到的预览长度同样为 285 字，证明复制和分享没有继续使用旧的完整报告；
- 打开 41 分旧历史时，仅挥杆节奏选项可见，页面显示 4 个章节、290 字；
- 实际分享文本中的本地路径、内容 URI、媒体扩展名与 HTTP(S) 地址匹配数均为 0；
- 应用崩溃、ANR 和异常进程退出均为 0。

模拟器截图：

- `golf_report_preview_center.png`：完整报告及四个章节开关；
- `golf_report_minimal_share.png`：精简报告进入系统分享面板；
- `golf_report_copy_confirmation.png`：精简报告预览与复制入口。

构建命令：

```powershell
$env:JAVA_HOME='F:\and\jbr'
.\gradlew.bat testDebugUnitTest assembleDebug
```

## 8. 主要文件

- `app/src/main/java/com/golf/analyzer/data/AnalysisTextReport.kt`
- `app/src/main/java/com/golf/analyzer/AnalysisReportPreviewActivity.kt`
- `app/src/main/java/com/golf/analyzer/ResultActivity.kt`
- `app/src/main/res/layout/activity_analysis_report_preview.xml`
- `app/src/main/res/layout/activity_result.xml`
- `app/src/test/java/com/golf/analyzer/AnalysisTextReportTest.kt`

## 9. 后续方向

- 中英文报告切换；
- 导出包含阶段曲线的 PDF；
- 对教练沟通场景增加简短版摘要。
