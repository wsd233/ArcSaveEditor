<h1 align="center">
  <img src=".github/assets/readme-icon.svg" width="96" alt="ArcSaveEditor 图标"><br>
  ArcSaveEditor
</h1>

<p align="center">
  <strong>简体中文</strong> | <a href="README_EN.md">English</a>
</p>

<p align="center">一款用于编辑、合并和备份 Arcaea 本地成绩的存档管理器</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-13%2B-387A60?logo=android&amp;logoColor=white" alt="Android 13 及以上">
  <img src="https://img.shields.io/badge/ROOT-Magisk%20%7C%20KernelSU%20%7C%20APatch-red" alt="Root">
  <a href="https://github.com/wsd233/ArcSaveEditor/releases/latest"><img src="https://img.shields.io/github/v/release/wsd233/ArcSaveEditor?label=Release&amp;logo=github" alt="最新正式版版本号"></a>
  <a href="https://github.com/wsd233/ArcSaveEditor/actions/workflows/build.yml"><img src="https://github.com/wsd233/ArcSaveEditor/actions/workflows/build.yml/badge.svg?branch=main" alt="CI 构建状态"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache--2.0-735A83" alt="Apache-2.0"></a>
</p>

## 功能

1. 按曲名搜索，查看不同难度的成绩、判定和通关记录
2. 编辑分数、判定数量、回忆率和通关类型，支持按判定计算分数和批量删除成绩
3. 合并两份存档，自动保留最高分、优先采用指定存档或手动逐条处理
4. 按来源管理备份，设置备份数量上限，单独导出或批量打包为 ZIP
5. 支持管理多开或共存的 Arcaea，区分应用包名和 Android 用户
6. 自动或手动更新曲目数据与曲绘
7. 支持支持简体中文和英文，可切换深色模式和自定义主题色


## 使用方法

### 使用前须知

- 无需 Root 权限即可导入、编辑、合并、备份和导出已有的 `st3` 存档
- 直接读取游戏存档或将成绩写回游戏需要授予 Root 权限，操作前请先关闭 Arcaea
- 更多存档导入方法 ~~coming s∞n~~


### 编辑已有文件

1. 在「首页 → 导入存档」选择 `st3` 文件，核对成绩数量后确认导入
2. 在「成绩」页搜索曲目，选择难度，编辑后点击「保存」
3. 返回「首页」，选择「导出存档」或「写回游戏」
  
 **「保存」只会更新编辑器中的副本，不会主动导出或写回游戏，修改完成后需要手动导出或写回游戏**


### 直接读写游戏存档

1. 在「设置」中开启「Root 权限」，并在 Root 管理器中授权
2. 打开「首页 → 当前游戏」，添加或选择游戏，核对包名和 Android 用户
3. 读取成功后，编辑并保存成绩，返回首页选择「写回游戏」，核对目标后确认

### 合并与恢复

1. 在「首页 → 合并存档」选择两份存档，来源可以是当前存档、导入的文件或已授权读取的游戏存档

2. 若要自行决定每条冲突成绩，在「冲突处理方式」中选「手动选择」，再点击下方的「逐条选择」

3. 可选择对合并后的存档「在成绩页查看和编辑」「导出为 st3 文件」「写入指定游戏」操作


## 自行构建

### 1. 准备构建环境

安装 [JDK 21](https://adoptium.net/temurin/releases/?version=21) 和 [Gradle 9.4.1](https://services.gradle.org/distributions/gradle-9.4.1-bin.zip)。项目未附带 Gradle Wrapper，构建时使用本机安装的 Gradle

下载 [Android SDK 命令行工具](https://developer.android.com/studio#command-tools)，将解压后的 `bin`、`lib` 等内容放入 SDK 根目录下的 `cmdline-tools/latest/`

### 2. 配置环境变量

将 `ANDROID_HOME` 指向 Android SDK 根目录

将 JDK 和 Gradle 的 `bin` 目录以及 Android SDK 的 `cmdline-tools/latest/bin` 目录加入 `PATH`

确认 Gradle 版本为 `9.4.1`，Launcher JVM 为 `21`，且 `sdkmanager` 能正常输出版本号

```sh
gradle --version
sdkmanager --version
```

### 3. 安装 SDK 组件

安装与 [CI](.github/workflows/build.yml) 一致的 Android SDK Platform 和 Build Tools

```sh
sdkmanager --licenses
sdkmanager "platforms;android-37.0" "build-tools;36.0.0"
```

### 4. 获取源码并构建 APK

```sh
git clone https://github.com/wsd233/ArcSaveEditor.git
cd ArcSaveEditor
gradle :app:assembleDebug
```

生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`，其使用本机的调试签名，与仓库发布的 APK 签名不同

## 许可证

- [ArcSaveEditor](https://github.com/wsd233/ArcSaveEditor) 的原创代码和构建脚本采用 [Apache License 2.0](LICENSE)

- Arcaea 及相关游戏素材的权利归 lowiro 及其他权利人所有，不在本项目的授权范围内

## 鸣谢

- [suqi8/coui](https://github.com/suqi8/coui) A ColorOS-styled UI library for Compose Multiplatform, based on [Miuix](https://github.com/compose-miuix-ui/miuix).
- [wsd233/ArcAssets](https://github.com/wsd233/ArcAssets) 提供曲目数据和曲绘
- [wsd233/OpenArcaeaArts](https://github.com/wsd233/OpenArcaeaArts/tree/clear-types-and-mini-grades) 提供通关类型和成绩评级图标
