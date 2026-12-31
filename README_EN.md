<h1 align="center">
  <img src=".github/assets/readme-icon.svg" width="96" alt="ArcSaveEditor icon"><br>
  ArcSaveEditor
</h1>

<p align="center">
  <a href="README.md">简体中文</a> | <strong>English</strong>
</p>

<p align="center"><em>This README was translated from <a href="README.md">Simplified Chinese</a> using AI. If the two versions differ, please refer to the Chinese original.</em></p>

<p align="center">A save manager for editing, merging and backing up local Arcaea scores</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-13%2B-387A60?logo=android&amp;logoColor=white" alt="Android 13 or later">
  <img src="https://img.shields.io/badge/ROOT-Magisk%20%7C%20KernelSU%20%7C%20APatch-red" alt="Root">
  <a href="https://github.com/wsd233/ArcSaveEditor/releases/latest"><img src="https://img.shields.io/github/v/release/wsd233/ArcSaveEditor?label=Release&amp;logo=github" alt="Latest stable version"></a>
  <a href="https://github.com/wsd233/ArcSaveEditor/actions/workflows/build.yml"><img src="https://github.com/wsd233/ArcSaveEditor/actions/workflows/build.yml/badge.svg?branch=main" alt="CI build status"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache--2.0-735A83" alt="Apache-2.0"></a>
</p>

## Features

1. Search by song title and view scores, judgments and clear records for each difficulty.
2. Edit scores, judgment counts, recollection rates and clear types. Calculate scores from judgments or delete multiple scores at once.
3. Merge two saves. Keep the highest score, prioritize one save or resolve conflicts individually.
4. Manage backups by source, set a backup limit and export individual backups or bundle several into a ZIP archive.
5. Manage cloned or side-by-side installations of Arcaea by package name and Android user.
6. Update song data and cover art automatically or manually.
7. Switch between Simplified Chinese and English, enable dark mode and customize the theme color.

## Usage

### Before you start

- You can import, edit, merge, back up and export existing `st3` saves without root access.
- Reading a save directly from the game or writing scores back to it requires root access. Close Arcaea first.
- More ways to import saves ~~coming s∞n~~

### Edit an existing file

1. Go to **Home → Import save**, select an `st3` file, check the score count and confirm the import.
2. Open **Scores**, search for a song, select a difficulty and tap **Save** after editing.
3. Return to **Home** and choose **Export save** or **Write to game**.

**Tapping Save only updates the editor’s working copy. You still need to export the save or write it back to the game manually.**

### Read and write game saves directly

1. Enable **Root access** in **Settings** and approve the request in your root manager.
2. Go to **Home → Current game**, add or select a game, then check the package name and Android user.
3. Once the save loads, edit and save your scores. Return to **Home**, tap **Write to game** and check the destination before confirming.

### Merge and restore

1. Go to **Home → Merge saves** and choose two saves. You can use the current save, an imported file or a game save the app has permission to read.

2. To resolve conflicts individually, set **Conflict handling** to **Manual**, then tap **Choose scores**.

3. For the merged save, choose **View and edit scores**, **Export as an st3 file** or **Write to a game**.

## Build from source

### 1. Set up the build tools

Install [JDK 21](https://adoptium.net/temurin/releases/?version=21) and [Gradle 9.4.1](https://services.gradle.org/distributions/gradle-9.4.1-bin.zip). The project has no Gradle Wrapper, so it uses your local Gradle installation.

Download the [Android SDK Command-Line Tools](https://developer.android.com/studio#command-tools) and place the extracted contents, including `bin` and `lib`, in `cmdline-tools/latest/` under the SDK root.

### 2. Set the environment variables

Set `ANDROID_HOME` to the Android SDK root directory.

Add the JDK and Gradle `bin` directories and the Android SDK’s `cmdline-tools/latest/bin` directory to `PATH`.

Check that Gradle reports version `9.4.1`, the Launcher JVM is version `21` and `sdkmanager` prints its version.

```sh
gradle --version
sdkmanager --version
```

### 3. Install the SDK packages

Install the same Android SDK Platform and Build Tools versions used by [CI](.github/workflows/build.yml).

```sh
sdkmanager --licenses
sdkmanager "platforms;android-37.0" "build-tools;36.0.0"
```

### 4. Get the source and build the APK

```sh
git clone https://github.com/wsd233/ArcSaveEditor.git
cd ArcSaveEditor
gradle :app:assembleDebug
```

The APK is saved to `app/build/outputs/apk/debug/app-debug.apk`. It uses your local debug key, so its signature differs from that of APKs published in this repository.

## License

- The original code and build scripts in [ArcSaveEditor](https://github.com/wsd233/ArcSaveEditor) are licensed under the [Apache License 2.0](LICENSE).

- Arcaea and related game assets belong to lowiro and their respective rights holders. The project license does not cover them.

## Acknowledgements

- [suqi8/coui](https://github.com/suqi8/coui) is a ColorOS-styled UI library for Compose Multiplatform, based on [Miuix](https://github.com/compose-miuix-ui/miuix).
- [wsd233/ArcAssets](https://github.com/wsd233/ArcAssets) provides song data and cover art.
- [wsd233/OpenArcaeaArts](https://github.com/wsd233/OpenArcaeaArts/tree/clear-types-and-mini-grades) provides clear type and grade icons.
