# Golf Analyzer 开发工具与技术组件说明

## 1. 开发环境概述

Golf Analyzer 采用“Android 客户端 + Python 本地分析服务”的双端结构。Android 端负责视频录制、文件选择、职业球员选择、结果展示、历史记录和训练计划；Python 后端负责视频解码、姿态推理、挥杆阶段定位、生物力学计算和评分聚合。两端通过模拟器访问宿主机服务的方式完成联调。

## 2. 核心开发工具

| 工具 | 所属部分 | 项目中的作用 |
|---|---|---|
| Android Studio | Android 开发环境 | 用于编辑 Kotlin/XML、Gradle 同步、构建 APK、查看 Logcat、运行单元测试和管理 Android 模拟器。 |
| Kotlin | Android 编程语言 | 实现页面逻辑、视频上传、CameraX 录制、结果展示、历史比较、训练计划和本地状态管理。 |
| Java 17 / Android JBR | 编译运行环境 | 为 Android Gradle Plugin 和 Kotlin 编译任务提供 JDK；项目源码兼容级别设置为 Java 17。 |
| Gradle Wrapper | 构建工具 | 统一依赖下载、资源编译、Kotlin 编译、单元测试和 Debug APK 打包流程。 |
| Android Gradle Plugin 9.1.1 | Android 构建插件 | 管理 `compileSdk 36`、`targetSdk 36`、资源合并、Manifest 处理、签名和 APK 输出。 |
| KSP | 代码生成工具 | 为 Room 数据库生成 DAO 和数据库访问实现，减少手写持久化样板代码。 |
| Android Emulator（Pixel 8） | 运行与演示环境 | 用于完整演示视频选择、后端上传、分析结果、P01-P12 分镜、训练计划和报告预览。 |
| ADB | 设备调试工具 | 用于安装 APK、启动 Activity、读取前台状态、截屏、录屏和检查模拟器连接。 |
| Git | 版本管理 | 记录 Android、后端、算法、测试和文档的代码变化，支持分支、提交和回滚。 |
| GitHub | 远程协作与交付 | 保存项目远程仓库，用于代码备份、版本发布、Pull Request 和项目展示。 |
| PowerShell | 本地自动化 | 用于启动后端、执行 Gradle、控制 ADB、整理测试结果和检查构建产物。 |

## 3. Android 端主要组件

| 组件 | 版本/配置 | 项目中的作用 |
|---|---|---|
| AndroidX Core KTX / AppCompat | Core KTX 1.10.1、AppCompat 1.6.1 | 提供兼容性 Activity、Kotlin 扩展和基础 Android API 封装。 |
| Material Components | 1.10.0 | 提供按钮、主题颜色和统一的 Material 控件外观；当前项目使用白底、绿色按钮的视觉体系。 |
| ConstraintLayout | 2.1.4 | 构建首页摄像预览、标题栏和底部操作区域等响应式布局。 |
| ViewBinding | 已启用 | 生成类型安全的视图引用，避免大量 `findViewById` 和错误的控件类型转换。 |
| CameraX | 1.3.1 | 提供相机预览、视频录制、生命周期绑定、画质选择和录制事件回调。 |
| RecyclerView | 1.3.2 | 展示 P01-P12 挥杆分镜、历史记录、对比阶段和训练动作列表。 |
| CardView | 1.0.0 | 构建结果卡片、历史卡片和训练计划卡片的视觉容器。 |
| Glide | 4.16.0 | 加载用户分镜和职业球员参考图片，并处理图片缩放与缓存。 |
| Room | 2.7.0 | 持久化挥杆会话数据，通过 Entity、DAO 和数据库类管理本地记录。 |
| Kotlin Coroutines | 1.7.3 | 将视频上传、文件处理、历史读取和后端请求放到后台线程，避免阻塞界面。 |
| HttpURLConnection | Android/Java 内置 | 发送 `/analyze` 和 `/pro-reference` multipart 请求，不额外引入网络框架。 |

## 4. 后端与算法工具

| 工具/组件 | 版本 | 项目中的作用 |
|---|---:|---|
| Python | 项目后端语言 | 实现 FastAPI 服务、视频处理、姿态推理、挥杆阶段检测和评分算法。 |
| FastAPI | 0.111.0 | 提供 `/health`、`/analyze` 和 `/pro-reference` 等 HTTP API，并进行参数与错误处理。 |
| Uvicorn | 0.30.1 | 运行 FastAPI ASGI 服务，监听 `0.0.0.0:8000`，供 Android 模拟器通过 `10.0.2.2` 访问。 |
| python-multipart | 0.0.9 | 解析 Android 上传的视频和职业球员参考媒体文件。 |
| OpenCV | 4.10.0.84 | 视频解码、帧采样、图像裁剪、方向处理、关键帧提取和结果图片输出。 |
| NumPy | 1.26.4 | 处理关键点数组、距离、角度、轨迹、统计量和评分聚合计算。 |
| Google LiteRT / TensorFlow Lite | LiteRT 2.1.4 | 加载和执行轻量化姿态估计模型，Windows 使用 `ai-edge-litert`，其他环境可使用 `tflite-runtime`。 |
| YOLOv8 Pose TFLite 模型 | `yolov8_pose.tflite` | 从视频帧中输出人体关键点，为阶段检测、生物力学指标和姿态相似度评分提供输入。 |

## 5. 测试与质量检查工具

| 工具 | 项目中的作用 |
|---|---|
| JUnit 4.13.2 | 执行 Android 本地单元测试，覆盖评分契约、阶段顺序、历史比较、个人基线、训练计划和报告逻辑。 |
| AndroidX Test / Espresso | 为真机或模拟器上的 UI 与交互测试提供基础依赖。 |
| Python `unittest` | 后端测试采用的主要测试框架，验证视频输入、阶段锚点、时间线稳定、评分、可靠性和聚合逻辑。 |
| Pytest | 作为测试运行器集中执行后端测试并输出简洁的通过/失败统计。 |
| Gradle Test Report | 生成 Android 测试 XML/HTML 结果，用于统计测试数量、失败、错误和跳过项。 |
| 模拟器端到端检查 | 验证 APK 安装、后端连接、视频上传、结果滚动、分镜点击、训练计划和报告预览等完整流程。 |

## 6. 当前验证基线

- Android：29 项单元测试，6 个测试套件，0 失败、0 错误、0 跳过。
- Backend：19 项测试全部通过。
- 构建：`assembleDebug` 成功，生成 `app/build/outputs/apk/debug/app-debug.apk`。
- 设备：Pixel 8 Android 模拟器完成安装和首页视觉验证。
- 服务：FastAPI/Uvicorn 使用本机 `8000` 端口，模拟器通过 `http://10.0.2.2:8000` 连接。

## 7. 工具链关系

开发者在 Android Studio 中编写 Kotlin/XML，通过 Gradle 和 Java 17 构建 APK；App 使用 CameraX 获取视频，并通过 HttpURLConnection 上传到 FastAPI。后端由 Uvicorn 启动，OpenCV 和 NumPy完成视频与数值处理，LiteRT 执行 YOLOv8 Pose 推理。分析结果返回 Android 后，由 RecyclerView、Glide、Room 和协程完成展示、缓存、历史对比和训练功能。最后使用 JUnit、Python 测试、ADB 和模拟器对各层进行验证，并通过 Git/GitHub 管理版本。
