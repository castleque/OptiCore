<h1 align="center">
  <img src="docs/banner.png" alt="OptiCore: Windows maintenance terminal. The program on a computer and the app on an Android phone" width="100%">
</h1>

<p align="center">
  <a href="https://github.com/castleque/OptiCore/releases/latest"><img src="https://img.shields.io/github/v/release/castleque/OptiCore?style=flat-square&labelColor=1A1A1A&color=E8E8E8" alt="Latest release"></a>
  <a href="https://github.com/castleque/OptiCore/actions/workflows/release.yml"><img src="https://img.shields.io/github/actions/workflow/status/castleque/OptiCore/release.yml?branch=main&style=flat-square&labelColor=1A1A1A" alt="Build status"></a>
  <a href="https://github.com/castleque/OptiCore/releases"><img src="https://img.shields.io/github/downloads/castleque/OptiCore/total?style=flat-square&labelColor=1A1A1A&color=E8E8E8" alt="Downloads"></a>
  <a href="https://github.com/castleque/OptiCore/stargazers"><img src="https://img.shields.io/github/stars/castleque/OptiCore?style=flat-square&labelColor=1A1A1A&color=E8E8E8" alt="Stars"></a>
  <br>
  <a href="https://openjdk.org/projects/jdk/21/"><img src="https://img.shields.io/badge/Java-21-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8&logo=openjdk&logoColor=white" alt="Java 21"></a>
  <a href="https://openjfx.io/"><img src="https://img.shields.io/badge/JavaFX-21-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8" alt="JavaFX 21"></a>
  <a href="https://maven.apache.org/"><img src="https://img.shields.io/badge/build-Maven-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8&logo=apachemaven&logoColor=white" alt="Built with Maven"></a>
  <a href="https://github.com/castleque/OptiCore/releases/latest"><img src="https://img.shields.io/badge/Windows-10%20%7C%2011-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8" alt="Windows 10 and 11"></a>
  <a href="https://github.com/castleque/OptiCore/releases/latest"><img src="https://img.shields.io/badge/Android-10%2B-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8&logo=android&logoColor=white" alt="Android 10+"></a>
</p>

<p align="center">
  <b>OptiCore keeps a Windows computer clean, fast and in order.</b><br>
  One program instead of a dozen small utilities, with a companion app for Android.<br>
  It shows what it is going to change and asks before it does.
</p>

<p align="center">
  <a href="https://github.com/castleque/OptiCore/releases/latest"><b>[ DOWNLOAD OPTICORE ]</b></a>
</p>

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/installation-dark.png">
  <img src="docs/installation-light.png" alt="Installation" width="140">
</picture>
</h2>

Download `OptiCore-<version>-windows-x64.zip` (about 51 MB) from the **[latest release](https://github.com/castleque/OptiCore/releases/latest)**.

There is no installer and no separate Java to set up: everything OptiCore needs is inside the folder.

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/how-to-install-dark.png">
  <img src="docs/how-to-install-light.png" alt="How to install" width="166">
</picture>
</h2>

1. Unpack the archive into any folder, for example into Documents.
2. Run `OptiCore\OptiCore.exe`.
3. Choose a language. You can change it later in Settings.

If Windows shows "Windows protected your PC", click **More info**, then **Run anyway**. Windows greets programs without a paid digital signature this way.

To update, replace the folder with the new one. To remove OptiCore, delete the folder; settings and history are kept in `%APPDATA%\OptiCore`.

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/requirements-dark.png">
  <img src="docs/requirements-light.png" alt="Requirements" width="142">
</picture>
</h2>

- Windows 10 or 11, 64-bit.
- About 100 MB of free disk space.
- Languages: Kyrgyz, Russian and English. Dark and white theme.
- Administrator rights only for some actions; OptiCore asks when it needs them.
- Internet only for the internet check and for a few Windows components that Windows downloads itself.

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/features-dark.png">
  <img src="docs/features-light.png" alt="What it does" width="142">
</picture>
</h2>

| Section | What is in it |
|---|---|
| **Cleanup** | Caches and temporary files of Windows, browsers, games and programs, including those Windows does not clean. Shows the size first, deletes only what you tick. Also the Windows\Temp and WinSxS folders. Can run on a schedule. |
| **Basics** | Game mode, mouse acceleration, sticky keys, file extensions, the classic context menu and more. |
| **Privacy** | Telemetry, advertising ID, suggestions, and the scheduled tasks that collect data for Microsoft. |
| **Customization** | Windows theme, taskbar, light grey selection colour, window buttons and shadows, lock screen, the Windows startup screen. |
| **Debloat** | Removes preinstalled apps and OneDrive. |
| **Background activity** | What starts with Windows and what runs in the background. |
| **Legacy** | Old Windows components: turns off unsafe ones, turns on those that old games need. |
| **Maintenance** | Repairs system files with the tools built into Windows. |
| **Sorting** | Sorts Downloads into folders by type, name, month or site. Every sorting can be undone. Finds duplicates and old installers. |
| **Quick look** | Select a file in Explorer and press Space: photos, PDF, Word, Excel, PowerPoint, music, video, ZIP and RAR archives, HTML pages and highlighted code open at once, without their programs. The key can be changed. |
| **Clipboard** | Remembers copied texts, links, code, pictures and files, sorts them into tabs and finds them again. Ctrl+Alt+V pastes from the history in any program. Encrypted, stays on the computer. |
| **Transfer** | Files and folders to an Android phone and back, shared clipboard and links, over Wi-Fi or the phone's hotspot: no internet, no account, no compression, encrypted. Needs the OptiCore app (`OptiCore-android.apk` in the release, Android 10+). |
| **Internet** | Speed, ping under load, a game test, where the problem is, DNS comparison, monitoring. |
| **Benchmark** | Processor, memory, disk and graphics scores, a stress test and hardware advice. |

Optimization changes nothing until you confirm it. OptiCore remembers the earlier values of Windows settings and can put them back. Removed apps, cleaned files and old update files do not come back this way: apps are installed again from Microsoft Store. Create a restore point before big changes; there is a button for it.

The internet check exchanges test data with public servers such as Cloudflare. OptiCore does not send your settings, history or log anywhere.

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/build-dark.png">
  <img src="docs/build-light.png" alt="Build from source" width="202">
</picture>
</h2>

You need JDK 21 and Maven.

```powershell
mvn javafx:run
```

```powershell
mvn test
```

Build `dist\OptiCore\OptiCore.exe` with its own Java inside (close OptiCore first):

```powershell
powershell -ExecutionPolicy Bypass -File packaging\build-exe.ps1
```

`-Shortcut` adds a desktop shortcut, `-Zip` makes the same archive as on the Releases page. A new version in `src/main/resources/com/winx/news.txt` publishes a release by itself.

- Java 21, JavaFX 21. The package is still called `com.winx`, after the first name of the program, WINX.
- The specification is in [`SRS/`](SRS/00-README.md) (in Russian).
- Translations are in `src/main/resources/com/winx/lang/`.

Current version: `OPTICORE v11.6`
