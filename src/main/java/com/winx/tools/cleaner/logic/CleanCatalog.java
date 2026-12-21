package com.winx.tools.cleaner.logic;

import com.winx.tools.cleaner.logic.CleanCategory.Group;
import com.winx.tools.cleaner.logic.CleanCategory.Kind;
import com.winx.tools.cleaner.logic.CleanCategory.Preset;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.winx.core.L.tr;

/**
 * Every kind of junk OptiCore knows (SRS 5.2 plus programs, games, video drivers and
 * developer tools that Windows' own cleanup does not look at). Only the CONTENTS of these
 * folders are ever deleted. Never listed on purpose: cookies, passwords, history and
 * sessions of browsers, Prefetch, WinSxS, System32, the user's own folders, restore points.
 */
public final class CleanCatalog {

    static final String BROWSER_ABOUT =
            tr("Только кэш страниц и картинок. Пароли, вход на сайты, история и закладки не трогаются.");
    static final String SHADER_ABOUT =
            tr("Готовые шейдеры игр. Пересоберутся сами: первый запуск игры будет чуть дольше.");

    // install folders, before ALL: static fields are set in order
    private static final String[] STEAM = {"%PROGRAMFILES(X86)%\\Steam", "%PROGRAMFILES%\\Steam", "%LOCALAPPDATA%\\Steam"};
    private static final String[] NVIDIA = {"%PROGRAMFILES%\\NVIDIA Corporation", "%LOCALAPPDATA%\\NVIDIA"};
    private static final String[] AMD = {"%PROGRAMFILES%\\AMD", "%LOCALAPPDATA%\\AMD"};
    private static final List<CleanCategory> ALL = com.winx.core.Os.LINUX ? LinuxCatalog.build() : build();

    private CleanCatalog() {}

    public static List<CleanCategory> all() {
        return ALL;
    }

    public static Optional<CleanCategory> find(String id) {
        return ALL.stream().filter(c -> c.id().equals(id)).findFirst();
    }

    static List<CleanCategory> build() {
        List<CleanCategory> l = new ArrayList<>();

        // ---------------------------------------------------------------- system
        l.add(c("temp-user", Group.SYSTEM, tr("Временные файлы: папка %TEMP%"),
                tr("Остатки установок и работы программ. Файлы моложе суток не трогаю — ими могут пользоваться."))
                .roots("%TEMP%").aged().build());
        l.add(c("temp-windows", Group.SYSTEM, tr("Временные файлы: папка Windows\\Temp"),
                tr("То же для самой Windows и служб."))
                .roots("%WINDIR%\\Temp").admin().aged().build());
        l.add(c("thumbnails", Group.SYSTEM, tr("Кэш миниатюр и значков"),
                tr("Проводник нарисует картинки заново. Пока он открыт, часть файлов занята — их пропущу."))
                .roots("%LOCALAPPDATA%\\Microsoft\\Windows\\Explorer").files("{thumbcache_*,iconcache_*}.db").build());
        l.add(c("crash-user", Group.SYSTEM, tr("Отчёты об ошибках программ"),
                tr("Дампы и отчёты о сбоях. Нужны только разработчикам программ."))
                .roots("%LOCALAPPDATA%\\CrashDumps", "%LOCALAPPDATA%\\Microsoft\\Windows\\WER\\ReportArchive",
                        "%LOCALAPPDATA%\\Microsoft\\Windows\\WER\\ReportQueue").build());
        l.add(c("crash-windows", Group.SYSTEM, tr("Отчёты об ошибках Windows"),
                tr("Системные отчёты о сбоях, уже отправленные или ненужные."))
                .roots("%PROGRAMDATA%\\Microsoft\\Windows\\WER\\ReportArchive",
                        "%PROGRAMDATA%\\Microsoft\\Windows\\WER\\ReportQueue").admin().build());
        l.add(c("store-apps", Group.SYSTEM, tr("Кэш приложений Microsoft Store"),
                tr("Временные файлы и интернет-кэш приложений из Store (WhatsApp, Netflix, Фото…)."))
                .roots("%LOCALAPPDATA%\\Packages\\*\\AC\\INetCache", "%LOCALAPPDATA%\\Packages\\*\\AC\\Temp",
                        "%LOCALAPPDATA%\\Packages\\*\\TempState").aged().deep().beyond().build());
        l.add(c("directx-shaders", Group.SYSTEM, tr("Кэш шейдеров DirectX"), SHADER_ABOUT)
                .roots("%LOCALAPPDATA%\\D3DSCache").deep().build());
        l.add(c("windows-update", Group.SYSTEM, tr("Кэш Windows Update"),
                tr("Скачанные файлы уже установленных обновлений. На время очистки службы обновления останавливаются и сразу запускаются снова. Свежие файлы не трогаю — вдруг загрузка ещё идёт."))
                .roots("%WINDIR%\\SoftwareDistribution\\Download").services("wuauserv", "bits")
                .admin().aged().deep().build());
        l.add(c("delivery-optimization", Group.SYSTEM, tr("Кэш оптимизации доставки"),
                tr("Куски обновлений, которыми Windows делится с другими компьютерами."))
                .roots("%WINDIR%\\ServiceProfiles\\NetworkService\\AppData\\Local\\Microsoft\\Windows\\DeliveryOptimization\\Cache")
                .services("dosvc").admin().aged().deep().build());
        l.add(c("cbs-logs", Group.SYSTEM, tr("Старые журналы обслуживания Windows"),
                tr("Архивы журналов установки обновлений (CbsPersist). Текущий журнал не трогаю."))
                .roots("%WINDIR%\\Logs\\CBS").files("CbsPersist_*").admin().aged().deep().beyond().build());
        l.add(c("opticore-updates", Group.SYSTEM, tr("OptiCore: остатки обновлений"), tr("Скачанный архив и прежняя версия, оставшиеся от обновлений OptiCore. Обычно они удаляются сами при следующем запуске; если файл был занят, остаются здесь. Сама программа, настройки и «Сейф» не трогаются."))
                .roots("%OPTICORE_PROGRAM%\\.update").beyond().build());
        l.add(c("recycle-bin", Group.SYSTEM, tr("Корзина"),
                tr("Выключено по умолчанию: вдруг там что-то лежит специально. Очищается средствами Windows."))
                .kind(Kind.RECYCLE_BIN).manual().build());

        // ---------------------------------------------------------------- browsers
        chromium(l, "chrome", "Google Chrome", "%LOCALAPPDATA%\\Google\\Chrome", "chrome.exe", Preset.QUICK);
        chromium(l, "edge", "Microsoft Edge", "%LOCALAPPDATA%\\Microsoft\\Edge", "msedge.exe", Preset.QUICK);
        chromium(l, "yandex", tr("Яндекс Браузер"), "%LOCALAPPDATA%\\Yandex\\YandexBrowser", "browser.exe", Preset.QUICK);
        chromium(l, "brave", "Brave", "%LOCALAPPDATA%\\BraveSoftware\\Brave-Browser", "brave.exe", Preset.QUICK);
        chromium(l, "vivaldi", "Vivaldi", "%LOCALAPPDATA%\\Vivaldi", "vivaldi.exe", Preset.QUICK);
        opera(l, "opera", "Opera", "Opera Stable");
        opera(l, "opera-gx", "Opera GX", "Opera GX Stable");
        l.add(c("firefox", Group.BROWSERS, "Mozilla Firefox", BROWSER_ABOUT)
                .app("Mozilla Firefox", "%APPDATA%\\Mozilla\\Firefox", "%PROGRAMFILES%\\Mozilla Firefox",
                        "%PROGRAMFILES(X86)%\\Mozilla Firefox")
                .roots("%LOCALAPPDATA%\\Mozilla\\Firefox\\Profiles\\*\\cache2",
                        "%LOCALAPPDATA%\\Mozilla\\Firefox\\Profiles\\*\\startupCache",
                        "%LOCALAPPDATA%\\Mozilla\\Firefox\\Profiles\\*\\thumbnails")
                .procs("firefox.exe").beyond().build());

        // ---------------------------------------------------------------- programs
        l.add(c("discord", Group.APPS, "Discord", tr("Кэш картинок, видео и интерфейса. Сообщения и вход остаются."))
                .app("Discord", "%APPDATA%\\discord", "%LOCALAPPDATA%\\Discord")
                .roots(electron("%APPDATA%\\discord")).procs("discord.exe").deep().beyond().build());
        l.add(c("telegram", Group.APPS, "Telegram Desktop",
                tr("Кэш фото и видео из чатов. Переписка и вход остаются, медиа скачается заново при открытии."))
                .app("Telegram Desktop", "%APPDATA%\\Telegram Desktop")
                .roots("%APPDATA%\\Telegram Desktop\\tdata\\user_data").procs("telegram.exe").deep().beyond().build());
        l.add(c("teams", Group.APPS, tr("Microsoft Teams (классический)"), tr("Кэш интерфейса и картинок. Чаты хранятся в облаке."))
                .app(tr("Microsoft Teams (классический)"), "%APPDATA%\\Microsoft\\Teams", "%LOCALAPPDATA%\\Microsoft\\Teams")
                .roots(electron("%APPDATA%\\Microsoft\\Teams")).procs("teams.exe").deep().beyond().build());
        l.add(c("teams-new", Group.APPS, "Microsoft Teams", tr("Кэш интерфейса и картинок нового Teams. Чаты хранятся в облаке."))
                .app("Microsoft Teams", "%LOCALAPPDATA%\\Packages\\MSTeams_8wekyb3d8bbwe")
                .roots(electron("%LOCALAPPDATA%\\Packages\\MSTeams_8wekyb3d8bbwe\\LocalCache\\Microsoft\\MSTeams\\EBWebView\\Default"))
                .procs("ms-teams.exe").deep().beyond().build());
        l.add(c("spotify", Group.APPS, "Spotify", tr("Кэш прослушанных треков. Скачанные для офлайна песни не трогаются."))
                .app("Spotify", "%APPDATA%\\Spotify", "%LOCALAPPDATA%\\Spotify")
                .roots("%LOCALAPPDATA%\\Spotify\\Data").procs("spotify.exe").deep().beyond().build());
        l.add(c("adobe-media", Group.APPS, tr("Adobe: кэш медиа"),
                tr("Кэш Premiere Pro и After Effects. Пересоздаётся при открытии проекта."))
                .app("Adobe Premiere Pro / After Effects", "%APPDATA%\\Adobe\\Common", "%PROGRAMFILES%\\Adobe")
                .roots("%APPDATA%\\Adobe\\Common\\Media Cache Files", "%APPDATA%\\Adobe\\Common\\Media Cache")
                .procs("adobe premiere pro.exe", "afterfx.exe").deep().beyond().build());

        // ---------------------------------------------------------------- games
        l.add(c("steam-web", Group.GAMES, tr("Steam: кэш магазина"), tr("Картинки и страницы магазина и сообщества."))
                .app("Steam", STEAM)
                .roots("%LOCALAPPDATA%\\Steam\\htmlcache").procs("steam.exe", "steamwebhelper.exe").deep().beyond().build());
        l.add(c("steam-logs", Group.GAMES, tr("Steam: журналы и дампы"), tr("Журналы работы и отчёты о сбоях клиента."))
                .app("Steam", STEAM)
                .roots("%PROGRAMFILES(X86)%\\Steam\\logs", "%PROGRAMFILES(X86)%\\Steam\\dumps")
                .procs("steam.exe").aged().deep().beyond().build());
        l.add(c("steam-shaders", Group.GAMES, tr("Steam: кэш шейдеров игр"),
                tr("Выключено по умолчанию: после очистки игры могут подтормаживать, пока кэш не соберётся снова."))
                .app("Steam", STEAM)
                .roots("%PROGRAMFILES(X86)%\\Steam\\steamapps\\shadercache").procs("steam.exe").manual().beyond().build());
        l.add(c("epic", Group.GAMES, "Epic Games Launcher", tr("Кэш магазина и журналы. Игры не трогаются."))
                .app("Epic Games Launcher", "%LOCALAPPDATA%\\EpicGamesLauncher", "%PROGRAMFILES(X86)%\\Epic Games",
                        "%PROGRAMFILES%\\Epic Games")
                .roots("%LOCALAPPDATA%\\EpicGamesLauncher\\Saved\\webcache*", "%LOCALAPPDATA%\\EpicGamesLauncher\\Saved\\Logs")
                .procs("epicgameslauncher.exe").deep().beyond().build());
        l.add(c("battlenet", Group.GAMES, "Battle.net", tr("Кэш браузера внутри клиента."))
                .app("Battle.net", "%LOCALAPPDATA%\\Battle.net", "%PROGRAMFILES(X86)%\\Battle.net")
                .roots("%LOCALAPPDATA%\\Battle.net\\BrowserCaches").procs("battle.net.exe").deep().beyond().build());

        // ---------------------------------------------------------------- video card
        l.add(c("nvidia-shaders", Group.GPU, tr("NVIDIA: кэш шейдеров"), SHADER_ABOUT)
                .app(tr("драйвер NVIDIA"), NVIDIA)
                .roots("%LOCALAPPDATA%\\NVIDIA\\DXCache", "%LOCALAPPDATA%\\NVIDIA\\GLCache").deep().beyond().build());
        l.add(c("nvidia-installers", Group.GPU, tr("NVIDIA: старые установщики драйверов"),
                tr("Распакованные и скачанные установщики. Драйвер уже стоит — они не нужны."))
                .app(tr("драйвер NVIDIA"), NVIDIA)
                .roots("%SYSTEMDRIVE%\\NVIDIA", "%PROGRAMDATA%\\NVIDIA Corporation\\Downloader")
                .admin().aged().deep().beyond().build());
        l.add(c("amd-shaders", Group.GPU, tr("AMD: кэш шейдеров"), SHADER_ABOUT)
                .app(tr("драйвер AMD"), AMD)
                .roots("%LOCALAPPDATA%\\AMD\\DxCache", "%LOCALAPPDATA%\\AMD\\DxcCache", "%LOCALAPPDATA%\\AMD\\VkCache",
                        "%LOCALAPPDATA%\\AMD\\GLCache", "%LOCALAPPDATA%\\AMD\\DX9Cache").deep().beyond().build());
        l.add(c("amd-installers", Group.GPU, tr("AMD: старые установщики драйверов"),
                tr("Распакованные установщики драйверов. Драйвер уже стоит — они не нужны."))
                .app(tr("драйвер AMD"), AMD)
                .roots("%SYSTEMDRIVE%\\AMD").admin().aged().deep().beyond().build());
        l.add(c("intel-shaders", Group.GPU, tr("Intel: кэш шейдеров"), SHADER_ABOUT)
                .app(tr("драйвер видеокарты Intel"), "%LOCALAPPDATA%\\Intel", "%PROGRAMFILES%\\Intel\\Intel(R) Graphics Software")
                .roots("%LOCALAPPDATA%\\Intel\\ShaderCache").deep().beyond().build());

        // ---------------------------------------------------------------- development
        l.add(c("vscode", Group.DEV, "Visual Studio Code", tr("Кэш интерфейса, журналы и скачанные пакеты расширений."))
                .app("Visual Studio Code", "%APPDATA%\\Code", "%LOCALAPPDATA%\\Programs\\Microsoft VS Code")
                .roots(electron("%APPDATA%\\Code"), "%APPDATA%\\Code\\CachedData", "%APPDATA%\\Code\\CachedExtensionVSIXs",
                        "%APPDATA%\\Code\\logs").procs("code.exe").deep().beyond().build());
        l.add(c("npm", Group.DEV, tr("Кэш npm"), tr("Пакеты Node.js. Скачаются заново при следующей установке."))
                .app("Node.js", "%PROGRAMFILES%\\nodejs", "%APPDATA%\\npm", "%LOCALAPPDATA%\\npm-cache")
                .roots("%LOCALAPPDATA%\\npm-cache").deep().beyond().build());
        l.add(c("pip", Group.DEV, tr("Кэш pip"), tr("Пакеты Python. Скачаются заново при следующей установке."))
                .app("Python", "%LOCALAPPDATA%\\Programs\\Python", "%LOCALAPPDATA%\\pip", "%PROGRAMFILES%\\Python*")
                .roots("%LOCALAPPDATA%\\pip\\cache").deep().beyond().build());
        l.add(c("yarn", Group.DEV, tr("Кэш Yarn"), tr("Пакеты Node.js. Скачаются заново при следующей установке."))
                .app("Yarn", "%LOCALAPPDATA%\\Yarn")
                .roots("%LOCALAPPDATA%\\Yarn\\Cache").deep().beyond().build());
        l.add(c("jetbrains-logs", Group.DEV, tr("JetBrains: журналы"), tr("Журналы IntelliJ IDEA, PyCharm и других. Проекты не трогаются."))
                .app("IntelliJ IDEA / PyCharm (JetBrains)", "%LOCALAPPDATA%\\JetBrains", "%APPDATA%\\JetBrains")
                .roots("%LOCALAPPDATA%\\JetBrains\\*\\log").aged().deep().beyond().build());
        l.add(c("gradle", Group.DEV, tr("Кэш Gradle"),
                tr("Выключено по умолчанию: всё скачается заново при сборке, это может занять долго."))
                .app("Gradle", "%USERPROFILE%\\.gradle")
                .roots("%USERPROFILE%\\.gradle\\caches").manual().beyond().build());
        l.add(c("maven", Group.DEV, tr("Репозиторий Maven (.m2)"),
                tr("Выключено по умолчанию: библиотеки скачаются заново при сборке, это может занять долго."))
                .app("Maven", "%USERPROFILE%\\.m2")
                .roots("%USERPROFILE%\\.m2\\repository").manual().beyond().build());
        l.add(c("nuget", Group.DEV, tr("Кэш NuGet"),
                tr("Выключено по умолчанию: пакеты .NET скачаются заново при сборке."))
                .app(".NET / NuGet", "%LOCALAPPDATA%\\NuGet", "%USERPROFILE%\\.nuget")
                .roots("%LOCALAPPDATA%\\NuGet\\v3-cache", "%USERPROFILE%\\.nuget\\packages").manual().beyond().build());
        return List.copyOf(l);
    }

    /** Chrome, Edge, Yandex, Brave, Vivaldi: the same folder layout, every profile. */
    private static void chromium(List<CleanCategory> l, String id, String title, String base, String exe, Preset preset) {
        Builder b = c(id, Group.BROWSERS, title, BROWSER_ABOUT)
                .roots(base + "\\User Data\\*\\Cache", base + "\\User Data\\*\\Code Cache", base + "\\User Data\\*\\GPUCache",
                        base + "\\User Data\\ShaderCache", base + "\\User Data\\GrShaderCache",
                        base + "\\User Data\\GraphiteDawnCache")
                .procs(exe).beyond()
                .app(title, base);
        b.preset = preset;
        l.add(b.build());
    }

    /** Opera keeps the cache in Local and the rest in Roaming. */
    private static void opera(List<CleanCategory> l, String id, String title, String folder) {
        String local = "%LOCALAPPDATA%\\Opera Software\\" + folder;
        String roaming = "%APPDATA%\\Opera Software\\" + folder;
        l.add(c(id, Group.BROWSERS, title, BROWSER_ABOUT)
                .app(title, local, roaming, "%LOCALAPPDATA%\\Programs\\" + (folder.startsWith("Opera GX") ? "Opera GX" : "Opera"))
                .roots(local + "\\Cache", local + "\\*\\Cache", roaming + "\\Code Cache", roaming + "\\*\\Code Cache",
                        roaming + "\\GPUCache", roaming + "\\*\\GPUCache", roaming + "\\ShaderCache")
                .procs("opera.exe").beyond().build());
    }

    /** Electron apps (Discord, Teams, VS Code) share these cache folders. */
    private static String[] electron(String base) {
        return new String[]{base + "\\Cache", base + "\\Code Cache", base + "\\GPUCache"};
    }

    static Builder c(String id, Group group, String title, String about) {
        return new Builder(id, group, title, about);
    }

    static final class Builder {
        private final String id;
        private final Group group;
        private final String title;
        private final String about;
        private final List<String> roots = new ArrayList<>();
        private String glob;
        private boolean admin;
        private Preset preset = Preset.QUICK;
        private boolean aged;
        private boolean beyond;
        private final List<String> procs = new ArrayList<>();
        private Kind kind = Kind.FILES;
        private final List<String> services = new ArrayList<>();
        private String app;
        private final List<String> installedAt = new ArrayList<>();

        /** Builds a category step by step, so that the catalog below reads like a list. */
        Builder(String id, Group group, String title, String about) {
            this.id = id;
            this.group = group;
            this.title = title;
            this.about = about;
        }

        Builder roots(String... more) { roots.addAll(List.of(more)); return this; }
        Builder roots(String[] first, String... more) { roots.addAll(List.of(first)); roots.addAll(List.of(more)); return this; }
        Builder files(String g) { glob = g; return this; }
        Builder admin() { admin = true; return this; }
        Builder deep() { preset = Preset.DEEP; return this; }
        Builder manual() { preset = Preset.MANUAL; return this; }
        Builder aged() { aged = true; return this; }
        Builder beyond() { beyond = true; return this; }
        Builder procs(String... names) { procs.addAll(List.of(names)); return this; }
        Builder kind(Kind k) { kind = k; return this; }
        Builder services(String... names) { services.addAll(List.of(names)); return this; }
        Builder app(String name, String... markers) { app = name; installedAt.addAll(List.of(markers)); return this; }

        CleanCategory build() {
            return new CleanCategory(id, group, title, about, List.copyOf(roots), glob, admin, preset, aged, beyond,
                    List.copyOf(procs), kind, List.copyOf(services), app, List.copyOf(installedAt));
        }
    }
}
