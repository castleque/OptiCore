<h1 align="center">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/logo-dark.png">
  <img src="docs/logo-light.png" alt="OptiCore" width="520">
</picture>
</h1>

<p align="center">
  <img src="docs/banner.png" alt="OptiCore on a computer finds 5.9 GB of junk; the app on an Android phone receives a file over Wi-Fi" width="100%">
</p>

<p align="center">
  <a href="https://github.com/castleque/OptiCore/releases/latest"><img src="https://img.shields.io/github/v/release/castleque/OptiCore?style=flat-square&labelColor=1A1A1A&color=E8E8E8" alt="Latest release"></a>
  <a href="https://github.com/castleque/OptiCore/actions/workflows/release.yml"><img src="https://img.shields.io/github/actions/workflow/status/castleque/OptiCore/release.yml?branch=main&style=flat-square&labelColor=1A1A1A" alt="Build status"></a>
  <a href="https://github.com/castleque/OptiCore/releases"><img src="https://img.shields.io/github/downloads/castleque/OptiCore/total?style=flat-square&labelColor=1A1A1A&color=E8E8E8" alt="Downloads"></a>
  <a href="https://github.com/castleque/OptiCore/stargazers"><img src="https://img.shields.io/github/stars/castleque/OptiCore?style=flat-square&labelColor=1A1A1A&color=E8E8E8" alt="Stars"></a>
  <br>
  <a href="https://openjdk.org/projects/jdk/25/"><img src="https://img.shields.io/badge/Java-25-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8&logo=openjdk&logoColor=white" alt="Java 25"></a>
  <a href="https://openjfx.io/"><img src="https://img.shields.io/badge/JavaFX-25-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8" alt="JavaFX 25"></a>
  <a href="https://maven.apache.org/"><img src="https://img.shields.io/badge/build-Maven-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8&logo=apachemaven&logoColor=white" alt="Built with Maven"></a>
  <a href="https://github.com/castleque/OptiCore/releases/latest"><img src="https://img.shields.io/badge/Windows-10%20%7C%2011-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8" alt="Windows 10 and 11"></a>
  <a href="https://github.com/castleque/OptiCore/releases/latest"><img src="https://img.shields.io/badge/Linux-x64-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8&logo=linux&logoColor=white" alt="Linux x64"></a>
  <a href="https://github.com/castleque/OptiCore/releases/latest"><img src="https://img.shields.io/badge/Android-10%2B-E8E8E8?style=flat-square&labelColor=1A1A1A&color=E8E8E8&logo=android&logoColor=white" alt="Android 10+"></a>
</p>

<p align="center">
  <b>OptiCore keeps a Windows or Linux computer clean, fast and in order.</b><br>
  One program instead of a dozen small utilities, with a companion app for Android.<br>
  It shows what it is going to change and asks before it does.
</p>

<p align="center">
  <a href="https://github.com/castleque/OptiCore/releases/latest"><b>[ DOWNLOAD OPTICORE ]</b></a>
</p>

<p align="center">
  <img src="docs/demo.gif" alt="OptiCore at work: cleanup asks before deleting, Windows settings are explained, Downloads are sorted, files open in quick look, then clipboard history, transfer to the phone, internet check and benchmark" width="100%"><br>
  <sub>OptiCore 13.8. The files, the phone and the results of the tests are examples.</sub>
</p>

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/installation-dark.png">
  <img src="docs/installation-light.png" alt="Installation" width="140">
</picture>
</h2>

Take the file for your system from the **[latest release](https://github.com/castleque/OptiCore/releases/latest)** (65 to 70 MB for a computer):

| System | File |
|---|---|
| **Windows 10, 11** | **`OptiCore-<version>-windows-x64-setup.exe`** |
| Windows without installing | `OptiCore-<version>-windows-x64.zip` |
| Ubuntu, Debian, Linux Mint | `OptiCore-<version>-linux-x64.deb` |
| Fedora, Arch and other Linux | `OptiCore-<version>-linux-x64.tar.gz` |
| Android phone, for file transfer | `OptiCore-android.apk` |

There is no separate Java to set up: everything OptiCore needs is inside.

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/how-to-install-dark.png">
  <img src="docs/how-to-install-light.png" alt="How to install" width="166">
</picture>
</h2>

**Windows**

1. Run `OptiCore-<version>-windows-x64-setup.exe`.
2. Choose the language, theme and folder. Administrator rights are not needed.
3. Open OptiCore from the Start menu or the desktop.

Without installing: unpack the `.zip` into any folder, for example into Documents, and run `OptiCore\OptiCore.exe`.

If Windows shows "Windows protected your PC", click **More info**, then **Run anyway**. Windows greets programs without a paid digital signature this way.

To update, open **Update** in the menu on the left and press the button: OptiCore downloads the new version, checks it and opens again. With **Get test versions** there, new versions come earlier, before they are offered to everybody.

To remove OptiCore, use **Settings → Apps → Installed apps**; if you unpacked the `.zip`, delete the folder. Settings and history are kept in `%APPDATA%\OptiCore`.

**Linux**

On Ubuntu, Debian and Mint open a terminal in the folder with the file and install it. OptiCore appears in the application menu:

```bash
sudo apt install ./OptiCore-*-linux-x64.deb
```

On other systems unpack the archive and start the program:

```bash
tar -xzf OptiCore-*-linux-x64.tar.gz
./OptiCore/bin/OptiCore
```

To update, open **Update** in the menu on the left. If OptiCore was installed from the `.deb`, the system asks for the password. To remove it, run `sudo apt remove opticore` or delete the folder; settings and history are kept in `~/.config/OptiCore`.

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/requirements-dark.png">
  <img src="docs/requirements-light.png" alt="Requirements" width="142">
</picture>
</h2>

- Windows 10 or 11, 64-bit; or Linux with a desktop, x64: Ubuntu 22.04 or newer, Debian 12 or 13, Mint 21 or newer, a recent Fedora.
- About 100 MB of free disk space.
- Languages: Kyrgyz, Russian and English. Dark and white theme.
- Administrator rights only for some actions; OptiCore asks when it needs them.
- Internet only for the internet check, for updates and for a few Windows components that Windows downloads itself.

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/features-dark.png">
  <img src="docs/features-light.png" alt="What it does" width="142">
</picture>
</h2>

<table>
  <tr>
    <td width="50%" valign="top"><img src="docs/screen-cleanup.png" alt="Cleanup: Shows how much space can be freed before anything is deleted"><br><b>Cleanup</b><br>Shows how much space can be freed before anything is deleted</td>
    <td width="50%" valign="top"><img src="docs/screen-privacy.png" alt="Windows optimization: Every setting explained, with its current state"><br><b>Windows optimization</b><br>Every setting explained, with its current state</td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="docs/screen-sorting.png" alt="Sorting: Downloads go into folders; any sorting can be undone"><br><b>Sorting</b><br>Downloads go into folders; any sorting can be undone</td>
    <td width="50%" valign="top"><img src="docs/screen-quick-look.png" alt="Quick look: Space in Explorer opens a file at once"><br><b>Quick look</b><br>Space in Explorer opens a file at once</td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="docs/screen-clipboard.png" alt="Clipboard: Everything you copied, in tabs and with search"><br><b>Clipboard</b><br>Everything you copied, in tabs and with search</td>
    <td width="50%" valign="top"><img src="docs/screen-transfer.png" alt="Transfer: Files go straight to the phone, without the internet"><br><b>Transfer</b><br>Files go straight to the phone, without the internet</td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="docs/screen-internet.png" alt="Internet: Speed, ping and whether it is enough for games and calls"><br><b>Internet</b><br>Speed, ping and whether it is enough for games and calls</td>
    <td width="50%" valign="top"><img src="docs/screen-benchmark.png" alt="Benchmark: Scores for the processor, memory and disk"><br><b>Benchmark</b><br>Scores for the processor, memory and disk</td>
  </tr>
</table>

The numbers and files in the pictures are examples.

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

**On Linux** there are Cleanup, Startup, Services and power, Sorting, Transfer, Internet and Benchmark. Cleanup knows the caches of browsers, programs and games, downloaded packages of the system, packages and kernels that are no longer needed (Ubuntu, Debian, Mint), unused parts of Flatpak, old Snap versions, old system logs and the trash. Startup turns off programs that open by themselves after signing in and shows what the system spent its start on. Services and power switches the power mode and turns off background services you do not use, such as printing or Bluetooth; they can be turned on again. The other sections change Windows itself or work inside Explorer, so they are not there. DNS is compared but not changed, and the program works only while its window is open.

Optimization changes nothing until you confirm it. OptiCore remembers the earlier values of Windows settings and can put them back. Removed apps, cleaned files and old update files do not come back this way: apps are installed again from Microsoft Store. Create a restore point before big changes; there is a button for it.

The internet check exchanges test data with public servers such as Cloudflare. Every few hours OptiCore asks GitHub for the number of the latest version; this can be turned off in Update. OptiCore does not send your settings, history or log anywhere.

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/build-dark.png">
  <img src="docs/build-light.png" alt="Build from source" width="202">
</picture>
</h2>

You need JDK 25. Maven is not needed: `mvnw` (Linux, macOS) and `mvnw.cmd` (Windows) download it.

```powershell
.\mvnw.cmd javafx:run
```

```powershell
.\mvnw.cmd test
```

Build `dist\OptiCore\OptiCore.exe` with its own Java inside (close OptiCore first):

```powershell
powershell -ExecutionPolicy Bypass -File packaging\build-exe.ps1
```

On Linux this makes the `.deb` and the `.tar.gz` in `dist`:

```bash
bash packaging/build-linux.sh
```

`-Shortcut` adds a desktop shortcut, `-Zip` makes the same archive as on the Releases page, `-Installer` makes `OptiCore-<version>-windows-x64-setup.exe` (the setup wizard of OptiCore with the program inside; built with the C# compiler that comes with Windows, nothing to install). A new version in `src/main/resources/com/winx/news.txt` publishes a release by itself.

- Java 25, JavaFX 25. The package is still called `com.winx`, after the first name of the program, WINX.
- The specification is in [`SRS/`](SRS/00-README.md) (in Russian).
- Translations are in `src/main/resources/com/winx/lang/`.

<h2>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/course-project-dark.png">
  <img src="docs/course-project-light.png" alt="Course project: the Vault" width="298">
</picture>
</h2>

OptiCore is the Capstone project of the course *Java Programming Language* (E|C LA, Fall 2026). The part written for the course is the **Vault**: a tab of the Clipboard tool that keeps passwords, bank cards and notes behind a password. The rest of OptiCore was there before and is not part of the assessment.

Its code is in [`src/main/java/com/winx/tools/vault/`](src/main/java/com/winx/tools/vault/), its screens in FXML in [`src/main/resources/com/winx/tools/vault/`](src/main/resources/com/winx/tools/vault/), its tests in [`VaultTest`](src/test/java/com/winx/tools/vault/VaultTest.java).

| Part | Where |
|---|---|
| `security/` | `PasswordUtil` (PBKDF2 hash), `Crypto` (AES-GCM), `Lockout` (5 wrong passwords, 30 s pause) |
| `db/` | `VaultDb` (SQLite file, tables, backup and restore), `AccountDao`, `ItemDao` (every SQL value through `PreparedStatement`) |
| `model/` | `Kind`, `VaultItem`, `VaultCheck` (input checks) |
| `controller/` | `IntroController`, `LoginController` for `vault-intro.fxml` and `vault-login.fxml` |
| `ui/` | the table, the record form, the summary, backup and restore, password change |

<h3>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/how-it-works-dark.png">
  <img src="docs/how-it-works-light.png" alt="How it works" width="142">
</picture>
</h3>

- **First start.** The Vault explains what it is for, then asks for a name and a password (at least 8 characters, typed twice). Nothing is shown before that.
- **Login.** The password is never stored: only a PBKDF2-HMAC-SHA256 hash with a random 16-byte salt and 600,000 rounds. A wrong name and a wrong password give the same message. After 5 wrong attempts in a row no attempt is accepted for 30 seconds.
- **Encryption.** Login, password or PIN, card expiry, holder, CVV and note are encrypted with AES-256-GCM, each value with its own random 12-byte IV. The key is made from the password with PBKDF2 and a second salt and lives only in memory. «Lock the vault», the idle timer and a restore wipe it; the records cannot be read again without the password.
- **Records.** Add, open, change and delete (with a confirmation), search by title, filter by kind, a summary report. Input is checked field by field: card numbers by the Luhn check digit, expiry as MM/YY, CVV 3 or 4 digits.
- **Backup and restore.** A copy of the whole database to a file chosen in a file dialog; the copy stays encrypted. Restoring asks first, checks that the file is a Vault, then locks the Vault.
- **Data.** `%APPDATA%\OptiCore\vault\vault.db` on Windows, `~/.config/OptiCore/vault/vault.db` on Linux.

<h3>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/database-design-dark.png">
  <img src="docs/database-design-light.png" alt="Database design" width="178">
</picture>
</h3>

```mermaid
erDiagram
    category ||--o{ item : "kind of"
    account {
        INTEGER id PK "always 1"
        TEXT username
        TEXT password_hash "PBKDF2, salt:hash in Base64"
        TEXT key_salt "salt of the encryption key"
        TEXT created
    }
    category {
        INTEGER id PK
        TEXT code UK "PASSWORD, CARD, NOTE, OTHER"
        INTEGER sort
    }
    item {
        INTEGER id PK
        INTEGER category_id FK
        TEXT title "plain: the search looks here"
        TEXT login "encrypted"
        TEXT secret "encrypted"
        TEXT expiry "encrypted"
        TEXT holder "encrypted"
        TEXT cvv "encrypted"
        TEXT note "encrypted"
        TEXT created
        TEXT updated
    }
```

| Table | Column | Type | Notes |
|---|---|---|---|
| `account` | `id` | INTEGER | primary key, `CHECK (id = 1)`: one account |
| | `username` | TEXT | not null |
| | `password_hash` | TEXT | not null; never the password itself |
| | `key_salt` | TEXT | not null; Base64 |
| | `created` | TEXT | ISO date and time |
| `category` | `id` | INTEGER | primary key |
| | `code` | TEXT | not null, unique |
| | `sort` | INTEGER | order on screen |
| `item` | `id` | INTEGER | primary key, autoincrement |
| | `category_id` | INTEGER | not null, foreign key → `category.id` (foreign keys are switched on) |
| | `title` | TEXT | not null |
| | `login`, `secret`, `expiry`, `holder`, `cvv`, `note` | TEXT | AES-GCM, Base64 of IV + ciphertext |
| | `created`, `updated` | TEXT | `yyyy-MM-dd HH:mm` |

One category has many items. The table of records reads them with `item JOIN category`; the summary counts them with `category LEFT JOIN item … GROUP BY`, so kinds without records show 0.

<h3>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/install-dark.png">
  <img src="docs/install-light.png" alt="Install" width="80">
</picture>
</h3>

Download `OptiCore-<version>-windows-x64-setup.exe` from [Releases](https://github.com/castleque/OptiCore/releases) and run it. A wizard in the style of OptiCore asks for the language, theme and folder, then installs for the current user without administrator rights (by default into `%LOCALAPPDATA%\Programs\OptiCore`), adds OptiCore to the Start menu and the desktop, and needs no Java. Remove it with *Uninstall OptiCore* in the Start menu or in *Settings → Apps → Installed apps*: settings, history and the Vault stay in `%APPDATA%\OptiCore`.

The user guide of the whole program is [`docs/guide/OptiCore-User-Guide.pdf`](docs/guide/OptiCore-User-Guide.pdf), in Russian [`OptiCore-User-Guide-RU.pdf`](docs/guide/OptiCore-User-Guide-RU.pdf). How AI was used is in [`AI_LOG.md`](AI_LOG.md).

OptiCore is open source under the [MIT License](LICENSE). The libraries inside it are listed in [`THIRD-PARTY.md`](THIRD-PARTY.md).

Current version: `OPTICORE v13.8`
