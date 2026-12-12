package com.winx.tools.tweaks.logic;

import com.google.gson.JsonObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static com.winx.core.L.tr;

/**
 * Preinstalled Store apps that few people use. Only for the current user and only through
 * Remove-AppxPackage, so each one comes back from the Microsoft Store. Nothing Windows needs
 * (Store itself, Photos, Calculator, Xbox services for games, Edge, WebView) is on the list.
 */
public final class Debloat {

    /** @param recommended ticked by «Отметить рекомендуемые» */
    public record App(String pkg, String title, String about, boolean recommended) {}

    public static final List<App> KNOWN = List.of(
            new App("Microsoft.BingNews", tr("Новости (Microsoft Start)"), tr("Лента новостей MSN."), true),
            new App("Microsoft.BingWeather", tr("Погода"), tr("Погода MSN."), true),
            new App("Microsoft.BingSearch", tr("Поиск Bing"), tr("Отдельное приложение поиска Bing."), true),
            new App("Microsoft.MicrosoftSolitaireCollection", "Solitaire Collection", tr("Пасьянсы с рекламой."), true),
            new App("Clipchamp.Clipchamp", "Clipchamp", tr("Видеоредактор Microsoft."), true),
            new App("Microsoft.GetHelp", tr("Техническая поддержка"), tr("Чат поддержки Microsoft."), true),
            new App("Microsoft.Getstarted", tr("Советы"), tr("Подсказки по Windows."), true),
            new App("Microsoft.MicrosoftOfficeHub", "Microsoft 365 (Office)", tr("Ярлык-реклама Office. Сам Office, если установлен, не трогается."), true),
            new App("Microsoft.WindowsFeedbackHub", tr("Центр отзывов"), tr("Отзывы для Microsoft."), true),
            new App("Microsoft.People", tr("Люди"), tr("Старая адресная книга."), true),
            new App("Microsoft.ZuneVideo", tr("Кино и ТВ"), tr("Старый видеоплеер. Видео открываются в «Медиаплеере»."), true),
            new App("Microsoft.WindowsMaps", tr("Карты"), tr("Офлайн-карты Microsoft."), true),
            new App("Microsoft.MixedReality.Portal", tr("Портал смешанной реальности"), tr("Для шлемов Windows Mixed Reality."), true),
            new App("Microsoft.549981C3F5F10", "Cortana", tr("Старый голосовой помощник."), true),
            new App("MicrosoftCorporationII.MicrosoftFamily", "Microsoft Family", tr("Родительский контроль в облаке."), true),
            new App("Microsoft.PowerAutomateDesktop", "Power Automate", tr("Автоматизация действий."), true),
            new App("Microsoft.Todos", "Microsoft To Do", tr("Список дел."), false),
            new App("Microsoft.OutlookForWindows", tr("Outlook (новый)"), tr("Почта Microsoft."), false),
            new App("MicrosoftTeams", tr("Teams (личный)"), tr("Чат Teams для дома."), false),
            new App("MSTeams", "Microsoft Teams", tr("Новый Teams. Удаляйте, только если не пользуетесь."), false),
            new App("Microsoft.Copilot", "Copilot", tr("Помощник Microsoft с ИИ."), false),
            new App("Microsoft.YourPhone", tr("Связь с телефоном"), tr("Звонки и SMS с Android на ПК."), false),
            new App("Microsoft.GamingApp", "Xbox", tr("Приложение Xbox и Game Pass. Нужно, если играете через Game Pass."), false),
            new App("Microsoft.SkypeApp", "Skype", tr("Skype закрыт в 2025 году."), true),
            new App("Microsoft.3DBuilder", "3D Builder", tr("Редактор 3D-моделей."), true),
            new App("Microsoft.Microsoft3DViewer", tr("Средство 3D-просмотра"), tr("Просмотр 3D-моделей."), true),
            new App("Microsoft.MSPaint", "Paint 3D", tr("Не путать с обычным Paint."), true),
            new App("Microsoft.Print3D", "Print 3D", tr("Печать на 3D-принтере."), true),
            new App("Microsoft.MicrosoftStickyNotes", tr("Записки"), tr("Стикеры на рабочем столе."), false));

    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9._-]+");

    private Debloat() {}

    /** Names of the Store packages installed for this user; null when Windows did not answer. */
    public static Set<String> installed() {
        String json = Shell.powershell("Get-AppxPackage | Select-Object Name | ConvertTo-Json -Compress", 40);
        Set<String> names = parseNames(json);
        return names.isEmpty() ? null : names; // every Windows has some: empty means the question failed
    }

    static Set<String> parseNames(String json) {
        Set<String> out = new LinkedHashSet<>();
        for (JsonObject o : Json.objects(json)) {
            String n = Json.str(o, "Name");
            if (!n.isEmpty()) out.add(n);
        }
        return out;
    }

    /** The apps of {@link #KNOWN} that are installed. */
    public static List<App> present(Set<String> installed) {
        return KNOWN.stream().filter(a -> installed.contains(a.pkg())).toList();
    }

    /** Removes them for the current user; returns the ones still installed afterwards. */
    public static List<App> remove(List<App> apps) {
        List<String> parts = new ArrayList<>();
        for (App a : apps) {
            if (!SAFE_NAME.matcher(a.pkg()).matches()) continue;
            parts.add("Get-AppxPackage -Name '" + a.pkg() + "' | Remove-AppxPackage -ErrorAction SilentlyContinue");
        }
        if (!parts.isEmpty()) Shell.powershell(String.join("; ", parts), 300);
        Set<String> after = installed();
        if (after == null) return apps; // cannot confirm that anything was removed
        return apps.stream().filter(a -> after.contains(a.pkg())).toList();
    }

    /** Removed with OptiCore and not back yet. */
    public static List<App> removed(UndoStore undo, Set<String> installed) {
        Map<String, String> m = undo.all("app:");
        m.keySet().stream().filter(installed::contains).forEach(p -> undo.forget("app:" + p));
        return KNOWN.stream().filter(a -> m.containsKey(a.pkg()) && !installed.contains(a.pkg())).toList();
    }

    // ------------------------------------------------------------ OneDrive

    /** OneDrive.exe for this user or for all users; null when OneDrive is not installed. */
    public static File oneDrive() {
        for (String p : List.of(System.getenv().getOrDefault("LOCALAPPDATA", "") + "\\Microsoft\\OneDrive\\OneDrive.exe",
                System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files") + "\\Microsoft OneDrive\\OneDrive.exe")) {
            File f = new File(p);
            if (f.isFile()) return f;
        }
        return null;
    }

    /** Its own uninstall command from the registry, e.g. "…\OneDriveSetup.exe /uninstall"; null when not found. */
    public static String oneDriveUninstall(Registry reg) {
        for (Registry.Hive h : Registry.Hive.values()) {
            Object v = reg.get(h, "Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\OneDriveSetup.exe", "UninstallString");
            if (v instanceof String s && !s.isBlank()) return s;
        }
        return null;
    }
}
