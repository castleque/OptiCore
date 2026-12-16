# AI log

How AI was used in OptiCore, and the cases where it was wrong.

## How AI was used

The AI is **Claude** (Anthropic), used through **Claude Code**, an assistant that reads the project, writes code, runs the tests and builds the program.

- **I decided what to build.** I asked for each feature and described how it should behave. I tried every test version on my own computer before it was opened to everyone. I reported the bugs I found, with screenshots.
- **The AI wrote most of the code and the tests.** It also wrote the translations, the release workflows and the texts of the news.
- **Every change goes through the same steps.** The tests must pass before a change goes to GitHub. GitHub builds a test version (a pre-release). Only after I have tried it does it become the version everyone gets.
- **The Vault, the part made for this course,** came out of a conversation about the requirements:
  - an account that opens only a part of the program;
  - which card fields to keep: I asked to keep the CVV;
  - how the program tells a card from a password: the user chooses the kind of record, and the program only suggests one.

## Where the AI was wrong

### 1. A caption that broke the Linux build (15.12.2026, version 12.9)

- **Asked:** a group of switches for Windows tips and suggestions in Customization.
- **AI did:** named the group «Подсказки Windows». It passed the tests on Windows and was pushed.
- **What was wrong:** on Linux, OptiCore replaces the word "Windows" with "Linux" in its texts. The caption became «Подсказки Linux», and a test that compares captions failed. The release workflow stopped, so no version came out.
- **How it was found:** the GitHub build failed on Linux.
- **Fix:** the group was renamed «Советы и подсказки», with no OS name in it. The release was built again.
- **Lesson:** a text that a test compares must not contain the name of an OS.

### 2. A screenshot test that hung (15.12.2026, BitLocker in Cleanup)

- **Asked:** a button to turn off BitLocker in Cleanup.
- **AI did:** wrote a test program that draws the Cleanup screen into a picture, without a window, to check the new row.
- **What was wrong:** the row for BitLocker had no parent on that screen yet. The test program threw an error on its background thread and never closed. The AI also wrote the text «Шифрование диска C: — …», which shows the colon twice.
- **How it was found:** the test program did not finish. The picture showed "C::".
- **Fix:** a check for the missing parent, a `finally` that always closes the test, and the text changed to «диска {0} — {1}».

### 3. A lost error message (16.12.2026, version 13.1, choosing a version)

- **Asked:** a list of all versions in Update, to go back to an older one.
- **AI did:** threw a `CompletionException` with the reason when the list could not be read.
- **What was wrong:** `CompletableFuture` unwraps that exception, so the user would have seen a technical class name instead of the reason.
- **How it was found:** the AI's own test of the error case.
- **Fix:** a dedicated exception, `Updater.ListProblem`, that keeps the message.

### 4. The old context menu "did not turn on" (16.12.2026, version 13.3)

- **Reported by me:** I turned the old context menu off, then on again, and the menu stayed new.
- **What was wrong:** the switch worked; the registry value was written. But the menu changes only after Explorer restarts. OptiCore showed only a small «Перезапустить Проводник» button, which is easy to miss. The restart command also started a second Explorer when Windows had already restarted it, which opens an extra folder window.
- **Fix:**
  - OptiCore offers to restart Explorer right after such a change.
  - Explorer is started only if Windows has not brought it back.
  - The system tools are called by their full path.
- **A second mistake inside the fix:** the AI's first check of the new command used `find`, and on its own machine that was another program from the PATH. The full path `%SystemRoot%\System32\find.exe` fixed it.

### 5. A Kyrgyz translation with the wrong word (16.12.2026, version 13.3)

- **AI did:** wrote "Explorer" in the Kyrgyz texts about restarting Explorer.
- **What was wrong:** OptiCore's Kyrgyz texts call it «Проводник». The script meant to correct the word could not find its files, because of a path mistake, but the next steps ran anyway.
- **How it was found:** the AI checked the files after the script.
- **Fix:** the word was corrected in `ky.txt` and `news-ky.txt` before the change was published.

### 6. The installer check could not remove the program (16.12.2026, Windows installer)

- **Asked:** a Windows installer with Start menu and desktop shortcuts.
- **AI did:** wrote a script for GitHub that installs the program on a clean machine, checks it and removes it again.
- **What was wrong, the first time:** the script looked for the program in `HKCU\…\Uninstall`. A per-user installation made by Windows Installer is not listed there.
- **What was wrong, the second time:** the script then asked Windows Installer for the product. It read `ProductCode` directly from the COM object, which gave nothing usable, and `msiexec` answered 1619 ("package could not be opened").
- **How it was found:** both failed GitHub runs.
- **Fix:** the code is read through `InvokeMember`, checked against the pattern of a product code, and written to the log. The third run passed.

### 7. A test that could not run on Windows (16.12.2026, the Vault)

- **AI did:** wrote a test that a backup file name with a double quote in it is refused.
- **What was wrong:** such a name cannot even be made on Windows. Java threw `InvalidPathException` before the Vault code was reached, so the test failed for the wrong reason.
- **Fix:** that case was taken out of the test. The check stays in the code for other systems.
