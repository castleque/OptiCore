package com.winx.tools.cleaner.logic;

import com.winx.tools.cleaner.logic.CleanCategory.Group;
import com.winx.tools.cleaner.logic.CleanCategory.Kind;

import java.util.ArrayList;
import java.util.List;

import static com.winx.core.L.tr;
import static com.winx.tools.cleaner.logic.CleanCatalog.BROWSER_ABOUT;
import static com.winx.tools.cleaner.logic.CleanCatalog.SHADER_ABOUT;
import static com.winx.tools.cleaner.logic.CleanCatalog.c;

/**
 * Junk of a Linux desktop. The same rules as on Windows: only caches that are made again, never
 * passwords, history, settings or the user's own files. %CACHE% is ~/.cache, %CONFIG% is ~/.config.
 */
final class LinuxCatalog {

    private LinuxCatalog() {}

    static List<CleanCategory> build() {
        List<CleanCategory> l = new ArrayList<>();

        // ---------------------------------------------------------------- system
        l.add(c("thumbnails", Group.SYSTEM, tr("Кэш миниатюр"), tr("Маленькие картинки файлов. Файловый менеджер нарисует их заново."))
                .roots("%CACHE%/thumbnails").build());
        l.add(c("flatpak-apps", Group.SYSTEM, tr("Кэш приложений Flatpak"),
                tr("Временные данные приложений из Flathub. Настройки и вход остаются, свежие файлы не трогаю."))
                .roots("%HOME%/.var/app/*/cache").aged().deep().build());
        l.add(c("packages", Group.SYSTEM, tr("Скачанные пакеты системы"),
                tr("Установочные файлы программ и обновлений, которые уже стоят (apt, dnf, pacman, zypper). Понадобятся — скачаются снова."))
                .roots("/var/cache/apt/archives", "/var/cache/pacman/pkg", "/var/cache/dnf/*/packages",
                        "/var/cache/libdnf5/*/packages", "/var/cache/zypp/packages/*/*")
                .files("*.{deb,rpm,pkg.tar.zst,pkg.tar.xz}").admin().deep().build());
        l.add(c("unused-packages", Group.SYSTEM, tr("Ненужные пакеты и старые ядра"),
                tr("Остались от удалённых программ и прошлых обновлений, ни одной программе они больше не нужны. Список составляет сама система."))
                .roots("/var/lib/apt").kind(Kind.UNUSED_PACKAGES).admin().manual().build());
        l.add(c("unused-flatpak", Group.SYSTEM, tr("Неиспользуемые части Flatpak"),
                tr("Общие библиотеки удалённых программ Flatpak. Понадобятся — скачаются снова."))
                .roots("/var/lib/flatpak", "%DATA%/flatpak").kind(Kind.UNUSED_FLATPAK).manual().build());
        l.add(c("snap-cache", Group.SYSTEM, tr("Скачанные пакеты Snap"), tr("Копии пакетов Snap, которые уже установлены."))
                .roots("/var/lib/snapd/cache").admin().aged().deep().build());
        l.add(c("snap-old", Group.SYSTEM, tr("Старые версии Snap"),
                tr("Snap хранит прошлые версии программ, чтобы к ним можно было вернуться. Сами программы и ваши данные остаются, но вернуть прошлую версию потом не получится."))
                .roots("/var/lib/snapd/snaps").kind(Kind.OLD_SNAPS).admin().manual().build());
        l.add(c("system-log", Group.SYSTEM, tr("Старые журналы системы"),
                tr("Записи о работе системы за прошлые месяцы. Последние 200 МБ остаются: их хватает, чтобы разобраться в сбое."))
                .roots("/var/log/journal").kind(Kind.SYSTEM_LOG).admin().deep().build());
        l.add(c("coredumps", Group.SYSTEM, tr("Снимки памяти упавших программ"),
                tr("Большие файлы, которые система сохраняет при сбоях. Нужны только разработчикам программ."))
                .roots("/var/lib/systemd/coredump").admin().aged().deep().build());
        l.add(c("opticore-updates", Group.SYSTEM, tr("OptiCore: остатки обновлений"), tr("Скачанный архив и прежняя версия, оставшиеся от обновлений OptiCore. Обычно они удаляются сами при следующем запуске; если файл был занят, остаются здесь. Сама программа, настройки и «Сейф» не трогаются."))
                .roots("%OPTICORE_PROGRAM%/.update", "%OPTICORE_DATA%/update").build());
        l.add(c("recycle-bin", Group.SYSTEM, tr("Корзина"), tr("Выключено по умолчанию: вдруг там что-то лежит специально."))
                .kind(Kind.RECYCLE_BIN).manual().build());

        // ---------------------------------------------------------------- browsers
        l.add(c("firefox", Group.BROWSERS, "Mozilla Firefox", BROWSER_ABOUT)
                .app("Mozilla Firefox", "%HOME%/.mozilla/firefox", "%CONFIG%/mozilla/firefox", "%HOME%/snap/firefox")
                .roots(firefox("%CACHE%/mozilla/firefox"), firefox("%HOME%/snap/firefox/common/.cache/mozilla/firefox"))
                .procs("firefox", "firefox-bin", "firefox-esr").build());
        chromium(l, "chrome", "Google Chrome", "google-chrome", "chrome");
        chromium(l, "chromium", "Chromium", "chromium", "chromium", "chromium-browser", "chrome");
        chromium(l, "edge", "Microsoft Edge", "microsoft-edge", "msedge");
        chromium(l, "yandex", tr("Яндекс Браузер"), "yandex-browser", "yandex_browser", "browser");
        chromium(l, "brave", "Brave", "BraveSoftware/Brave-Browser", "brave");
        chromium(l, "vivaldi", "Vivaldi", "vivaldi", "vivaldi-bin");
        chromium(l, "opera", "Opera", "opera", "opera");

        // ---------------------------------------------------------------- programs
        l.add(c("discord", Group.APPS, "Discord", tr("Кэш картинок, видео и интерфейса. Сообщения и вход остаются."))
                .app("Discord", "%CONFIG%/discord").roots(electron("%CONFIG%/discord")).procs("discord").deep().build());
        l.add(c("telegram", Group.APPS, "Telegram Desktop",
                tr("Кэш фото и видео из чатов. Переписка и вход остаются, медиа скачается заново при открытии."))
                .app("Telegram Desktop", "%DATA%/TelegramDesktop")
                .roots("%DATA%/TelegramDesktop/tdata/user_data").procs("telegram", "telegram-desktop").deep().build());
        l.add(c("spotify", Group.APPS, "Spotify", tr("Кэш прослушанных треков. Скачанные для офлайна песни не трогаются."))
                .app("Spotify", "%CONFIG%/spotify")
                .roots("%CACHE%/spotify/Data").procs("spotify").deep().build());

        // ---------------------------------------------------------------- games and the video card
        l.add(c("steam-web", Group.GAMES, tr("Steam: кэш магазина"), tr("Картинки и страницы магазина и сообщества."))
                .app("Steam", "%DATA%/Steam")
                .roots("%DATA%/Steam/config/htmlcache/Cache", "%DATA%/Steam/config/htmlcache/Code Cache", "%DATA%/Steam/appcache/httpcache")
                .procs("steam", "steamwebhelper").deep().build());
        l.add(c("steam-shaders", Group.GAMES, tr("Steam: кэш шейдеров игр"),
                tr("Выключено по умолчанию: после очистки игры могут подтормаживать, пока кэш не соберётся снова."))
                .app("Steam", "%DATA%/Steam")
                .roots("%DATA%/Steam/steamapps/shadercache").procs("steam").manual().build());
        l.add(c("shaders", Group.GPU, tr("Кэш шейдеров видеокарты"), SHADER_ABOUT)
                .roots("%CACHE%/mesa_shader_cache", "%CACHE%/mesa_shader_cache_db", "%CACHE%/radv_builtin_shaders",
                        "%CACHE%/nvidia/GLCache", "%HOME%/.nv/GLCache").deep().build());

        // ---------------------------------------------------------------- development
        l.add(c("vscode", Group.DEV, "Visual Studio Code", tr("Кэш интерфейса, журналы и скачанные пакеты расширений."))
                .app("Visual Studio Code", "%CONFIG%/Code")
                .roots(electron("%CONFIG%/Code"), "%CONFIG%/Code/CachedData", "%CONFIG%/Code/CachedExtensionVSIXs", "%CONFIG%/Code/logs")
                .procs("code").deep().build());
        l.add(c("npm", Group.DEV, tr("Кэш npm"), tr("Пакеты Node.js. Скачаются заново при следующей установке."))
                .app("Node.js", "%HOME%/.npm").roots("%HOME%/.npm/_cacache").deep().build());
        l.add(c("pip", Group.DEV, tr("Кэш pip"), tr("Пакеты Python. Скачаются заново при следующей установке."))
                .roots("%CACHE%/pip").deep().build());
        l.add(c("yarn", Group.DEV, tr("Кэш Yarn"), tr("Пакеты Node.js. Скачаются заново при следующей установке."))
                .roots("%CACHE%/yarn").deep().build());
        l.add(c("jetbrains-logs", Group.DEV, tr("JetBrains: журналы"), tr("Журналы IntelliJ IDEA, PyCharm и других. Проекты не трогаются."))
                .app("IntelliJ IDEA / PyCharm (JetBrains)", "%CONFIG%/JetBrains")
                .roots("%CACHE%/JetBrains/*/log").aged().deep().build());
        l.add(c("gradle", Group.DEV, tr("Кэш Gradle"),
                tr("Выключено по умолчанию: всё скачается заново при сборке, это может занять долго."))
                .app("Gradle", "%HOME%/.gradle").roots("%HOME%/.gradle/caches").manual().build());
        l.add(c("maven", Group.DEV, tr("Репозиторий Maven (.m2)"),
                tr("Выключено по умолчанию: библиотеки скачаются заново при сборке, это может занять долго."))
                .app("Maven", "%HOME%/.m2").roots("%HOME%/.m2/repository").manual().build());
        return List.copyOf(l);
    }

    /** Browsers made from Chromium keep their caches of every profile in ~/.cache. */
    private static void chromium(List<CleanCategory> l, String id, String title, String folder, String... processes) {
        CleanCatalog.Builder b = c(id, Group.BROWSERS, title, BROWSER_ABOUT).app(title, "%CONFIG%/" + folder, "%CACHE%/" + folder)
                .roots("%CACHE%/" + folder + "/*/Cache", "%CACHE%/" + folder + "/*/Code Cache",
                        "%CONFIG%/" + folder + "/*/GPUCache", "%CONFIG%/" + folder + "/ShaderCache", "%CONFIG%/" + folder + "/GrShaderCache")
                .procs(processes);
        if (id.equals("chromium")) b.roots("%HOME%/snap/chromium/common/.cache/chromium/*/Cache", "%HOME%/snap/chromium/common/.cache/chromium/*/Code Cache");
        l.add(b.build());
    }

    private static String[] firefox(String base) {
        return new String[]{base + "/*/cache2", base + "/*/startupCache", base + "/*/thumbnails"};
    }

    private static String[] electron(String base) {
        return new String[]{base + "/Cache", base + "/Code Cache", base + "/GPUCache"};
    }
}
