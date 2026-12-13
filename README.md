<h1 align="center">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/logo-dark.png">
  <img src="docs/logo-light.png" alt="OptiCore" width="637">
</picture>
</h1>

<p align="center">
  <b>Windows maintenance terminal:</b> cleanup, optimization, Downloads sorting, quick look at files, clipboard history, file transfer to Android, internet check and benchmark.<br>
  Kyrgyz, Russian and English. Dark and white theme.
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

Download `OptiCore-<version>-windows-x64.zip` (about 46 MB) from the **[latest release](https://github.com/castleque/OptiCore/releases/latest)**.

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

Current version: `OPTICORE v11.5`
