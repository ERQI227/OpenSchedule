# OpenSchedule（简时课表）

面向 Android 的开源、纯本地离线课程表应用，参考拾光课程表核心体验设计，内置 **JSON 双向兼容导入导出** 与 **可插拔 OCR 图片识别（端侧离线默认 + 预留云端 BYOK API 接口）**。

## 模块结构

- `:core-model` — 纯 Kotlin 领域模型（课程/排课 1 对 N、显式周次数组、自定义起止时间 `isCustomTime`）与 L1~L4 分级校验器
- `:core-database` — Room 本地离线 SQLite 存储（`schedules` / `time_slots` / `courses` / `course_sessions`）与事务导入仓库
- `:feature-import-export` — 自动格式探测器、简时标准 JSON v1.0 编解码、拾光课程表（`CourseJsonModel[]` / `TimeSlotJsonModel[]`）双向无损适配
- `:feature-ocr` — `ScheduleOcrProvider` 可插拔引擎接口（默认端侧离线 + 预留 `RemoteApiOcrProviderSkeleton` BYOK 接口）、纯离线二维表格结构还原算法与周次语义解析器
- `:app` — Jetpack Compose (Material 3) 界面：周课表、今日视图、全局课程管理、JSON 导入导出页、OCR 上下分屏可视化校对页

## 使用 Android Studio 打开与开发

1. 在 Android Studio 中选择 **Open**，打开本目录 `OpenSchedule`。
2. 确保本地 SDK 已安装 `Android SDK Platform 35`（或按需在各模块 `build.gradle.kts` 调整 `compileSdk`）。
3. 点击 Gradle Sync 后即可运行纯 Kotlin 单元测试（`:core-model:test`、`:feature-import-export:test`、`:feature-ocr:test`）或在真机/模拟器运行 `:app`。

## M2 接入真机端侧离线 OCR（RapidOCR ONNX）

在 `:feature-ocr` 中实现 `ScheduleOcrProvider` 接口（输出 `OcrRawOutput.TextBlocks`），并在 `OpenScheduleApplication.ocrProviders` 替换 `LocalOfflineDemoOcrProvider`，即可直接复用现有的二维网格还原、周次解析与可视化校对界面，无需改动任何 UI 代码。
