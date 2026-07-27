# Golf Analyzer 可分享分析报告功能说明

更新日期：2026-07-22
功能范围：结果页、纯文本报告、Android 系统分享与隐私保护

## 1. 功能目标

分析结果原先只能在应用中查看。新增“分享报告”后，用户可以将关键结果发送到微信、邮件、备忘录或训练群，同时避免直接分享体积较大的原视频和动作图片。

该功能生成结构化纯文本，因此接收方不需要安装 Golf Analyzer。

## 2. 报告内容

完整报告由以下部分组成：

```text
Golf Analyzer 挥杆分析报告
职业参考
总分和等级
有效阶段数

[评分可信度]
可信度、参考覆盖、稳定性、评分构成

[个人基线]
近期均分、本次变化、历史排名、个人最佳

[挥杆节奏]
节奏分、上杆/下杆时间、节奏比

[阶段分数]
P01-P12 中文阶段名和分数

[训练重点]
相对强项和优先提升阶段

2D 动作相似度说明
```

评分可信度、个人基线和节奏都是可选章节。旧记录缺少某个数据对象时只省略该章节。

## 3. 阶段输出规则

- 只输出有限分数；
- NaN 和 Infinity 阶段会被跳过；
- 使用 `positionIndex` 排序；
- 相同序号时使用 `phaseName` 保证稳定顺序；
- 阶段序号补齐为 P01、P02……P12；
- 分数保留 1 位小数；
- 中文名称中的换行会转换成空格，防止破坏报告结构。

## 4. 分享方式

结果页底部现在提供两个入口：

- `报告预览`：进入报告预览中心，选择章节后复制文本或打开 Android 系统分享面板；
- `训练计划`：保留原有个性化训练功能。

分享使用：

```text
Intent.ACTION_SEND
MIME type: text/plain
EXTRA_SUBJECT: Golf Analyzer 挥杆分析报告
EXTRA_TEXT: 本地生成的报告正文
```

不需要存储权限，也不需要创建临时文件或 `FileProvider`。

## 5. 隐私边界

报告允许包含：

- 用户主动查看的分数和等级；
- 所选职业参考球员；
- 可信度、基线、节奏和阶段文字结果；
- 动作训练重点。

报告明确不包含：

- 原始挥杆视频；
- 用户动作帧或职业参考图片；
- 应用缓存目录和文件路径；
- 历史 JSON 文件名或记录 ID；
- 后端 IP、端口和接口地址；
- 设备标识或账户信息。

只有用户在系统分享面板中主动选择接收应用后，文本才会交给该应用。

## 6. 报告示例

```text
Golf Analyzer 挥杆分析报告
职业参考：Rory McIlroy
总分：73.0（ADVANCED）
有效阶段：12

[评分可信度]
可信度：100.0（高）
职业参考覆盖：100.0%
阶段稳定性：82.9

[个人基线]
同参考近 3 次均分 52.0，本次 +21.0
历史排名：第 1/4

[挥杆节奏]
节奏分：91.0（节奏稳定）
上杆：2.50s · 下杆：0.94s
节奏比：2.66 : 1

[阶段分数]
P01 瞄准站位：84.3
...
P12 收势：75.0

[训练重点]
相对强项：瞄准站位 84.3
优先提升：半程上杆 61.2
```

## 7. 自动化测试

`AnalysisTextReportTest` 覆盖：

- 完整报告包含可信度、个人基线、节奏和训练重点；
- 阶段按真实序号排序；
- 旧历史自动省略不可用章节；
- 无效阶段分数不输出；
- 用户可见标签中的换行被清理；
- 报告包含 2D 相似度能力边界说明。
- 关闭全部可选章节后仍保留总分、阶段分数和能力边界；
- 旧历史只暴露实际可用的章节，章节计数会跟随选择更新。

测试与构建命令：

```powershell
$env:JAVA_HOME='F:\and\jbr'
.\gradlew.bat testDebugUnitTest assembleDebug
```

本轮验证结果（Pixel 8 / Android 模拟器）：

- Android 单元测试共 25 项，失败 0、错误 0、跳过 0；
- 后端算法测试共 14 项，全部通过；
- Debug APK 构建、覆盖安装和启动成功；
- 从最新 73 分、12 阶段历史结果进入“报告预览”并点击“系统分享”，系统分享面板成功识别为 `Sharing text`；
- 分享预览完整显示可信度、个人基线、节奏、P01-P12 阶段分数和训练重点；
- 对分享面板实际收到的文本扫描 `/data/`、`/storage/`、`content://`、视频/图片扩展名及 HTTP(S) 地址，匹配数均为 0。

模拟器截图：`golf_share_report_chooser.png`。截图中的系统分享面板保留应用结果页作为背景，可直观看到报告入口与文本预览均已接通。

章节选择、复制文本与旧历史兼容的最新验证见 `reports/report_preview_center_feature_zh.md`。

## 8. 主要文件

- `app/src/main/java/com/golf/analyzer/data/AnalysisTextReport.kt`：报告数据结构和文本生成；
- `app/src/main/java/com/golf/analyzer/ResultActivity.kt`：组装当前结果并打开报告预览；
- `app/src/main/java/com/golf/analyzer/AnalysisReportPreviewActivity.kt`：章节选择、实时预览、复制和系统分享；
- `app/src/main/res/layout/activity_analysis_report_preview.xml`：报告预览中心界面；
- `app/src/main/res/layout/activity_result.xml`：报告预览和训练计划入口；
- `app/src/test/java/com/golf/analyzer/AnalysisTextReportTest.kt`：报告格式与兼容性测试。

## 9. 后续扩展

- 导出带图表的 PDF 训练报告；
- 增加中英文报告切换；
- 保存用户上一次的章节选择。
