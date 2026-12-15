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

    // ------------------------------------------------------------ everything else installed

    /** An app from the Store or a package installed by the user, with the name Windows shows and its size on the disk. */
    public record Installed(String pkg, String title, long bytes) {}

    /**
     * Never offered: Windows, the Store, the language of Windows and the parts games and programs need.
     * Edge has its own button; Microsoft.Windows.Photos and the calculator are ordinary apps and stay offered.
     */
    static final List<String> PROTECTED = List.of("Microsoft.WindowsStore", "Microsoft.StorePurchaseApp", "Microsoft.DesktopAppInstaller",
            "Microsoft.Winget.Source", "Microsoft.LanguageExperiencePack", "MicrosoftCorporationII.WinAppRuntime", "Microsoft.WindowsAppRuntime",
            "Microsoft.VCLibs", "Microsoft.UI.Xaml", "Microsoft.NET.Native", "Microsoft.SecHealthUI", "Microsoft.MicrosoftEdge",
            "Microsoft.WebView", "Microsoft.WidgetsPlatformRuntime", "Microsoft.ApplicationCompatibilityEnhancements",
            "Microsoft.Xbox.TCUI", "Microsoft.XboxIdentityProvider", "Microsoft.Services.Store", "MicrosoftWindows.", "Windows.");

    private static final String LIST_SCRIPT = String.join(" ",
            "Add-Type -Namespace OptiCore -Name Res -MemberDefinition '[DllImport(\"shlwapi.dll\", CharSet=CharSet.Unicode)] public static extern int SHLoadIndirectString(string s, System.Text.StringBuilder o, int n, IntPtr r);';",
            "$r = foreach ($p in Get-AppxPackage | Where-Object { -not $_.IsFramework -and -not $_.NonRemovable -and $_.SignatureKind -ne 'System' }) {",
            "$n = ''; try { $n = [string]($p | Get-AppxPackageManifest).Package.Properties.DisplayName } catch {}",
            "if ($n -like 'ms-resource:*') { $b = New-Object Text.StringBuilder 512; $x = $n.Substring(12);",
            "$u = if ($x -like '//*') { 'ms-resource:' + $x } elseif ($x -like '*/*') { 'ms-resource://' + $p.Name + '/' + $x } else { 'ms-resource://' + $p.Name + '/Resources/' + $x };",
            "if ([OptiCore.Res]::SHLoadIndirectString('@{' + $p.PackageFullName + '?' + $u + '}', $b, 512, [IntPtr]::Zero) -eq 0) { $n = $b.ToString() } else { $n = '' } }",
            "$s = 0; if ($p.InstallLocation) { $s = (Get-ChildItem -LiteralPath $p.InstallLocation -Recurse -File -Force -ErrorAction SilentlyContinue | Measure-Object Length -Sum).Sum }",
            "[pscustomobject]@{Name=$p.Name; Title=$n; Bytes=[long]$s} };",
            "ConvertTo-Json -InputObject @($r) -Compress");

    /** The removable apps installed for this user that are not in {@link #KNOWN}, biggest first; null when Windows did not answer. */
    public static List<Installed> others() {
        String json = Shell.powershellEncoded(LIST_SCRIPT, 120);
        if (json == null || json.isBlank()) return null;
        return others(json);
    }

    static List<Installed> others(String json) {
        Set<String> known = new java.util.HashSet<>();
        KNOWN.forEach(a -> known.add(a.pkg()));
        List<Installed> out = new ArrayList<>();
        for (JsonObject o : Json.objects(json)) {
            String pkg = Json.str(o, "Name");
            if (pkg.isEmpty() || !SAFE_NAME.matcher(pkg).matches() || known.contains(pkg) || isProtected(pkg)) continue;
            String title = Json.str(o, "Title").strip();
            out.add(new Installed(pkg, title.isEmpty() ? pkg : title, Math.max(0, Json.num(o, "Bytes"))));
        }
        out.sort(java.util.Comparator.comparingLong(Installed::bytes).reversed().thenComparing(Installed::title));
        return out;
    }

    static boolean isProtected(String pkg) {
        return PROTECTED.stream().anyMatch(pkg::startsWith);
    }

    /** Removes one app for the current user; true when it is gone. */
    public static boolean removeOne(String pkg) {
        if (!SAFE_NAME.matcher(pkg).matches() || isProtected(pkg)) return false;
        Shell.powershell("Get-AppxPackage -Name '" + pkg + "' | Remove-AppxPackage -ErrorAction SilentlyContinue", 300);
        Set<String> after = installed();
        return after != null && !after.contains(pkg);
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
        List<App> out = new ArrayList<>(KNOWN.stream().filter(a -> m.containsKey(a.pkg()) && !installed.contains(a.pkg())).toList());
        // removed from «Все приложения»: the name Windows showed was kept instead of "removed"
        m.forEach((pkg, title) -> {
            if (!"removed".equals(title) && !installed.contains(pkg) && KNOWN.stream().noneMatch(a -> a.pkg().equals(pkg))) {
                out.add(new App(pkg, title, "", false));
            }
        });
        return out;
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
