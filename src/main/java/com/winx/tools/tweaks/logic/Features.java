package com.winx.tools.tweaks.logic;

import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.winx.core.L.tr;

/** Windows optional components («Компоненты Windows»): old and risky ones off, ones old games need on. */
public final class Features {

    public enum Advice { TURN_OFF, TURN_ON }

    public record Feature(String name, String title, String about, Advice advice) {

        /** Key in {@link UndoStore}. */
        public String undoKey() {
            return "feature:" + name;
        }
    }

    /** @param reboot Windows finishes the change after a restart */
    public record Outcome(boolean declined, List<Feature> failed, boolean reboot) {}

    /** Changes components; dism's own exit code says whether each one worked. */
    public static Outcome set(UndoStore undo, AdminScript admin, Map<Feature, Boolean> wanted) throws InterruptedException {
        List<Feature> order = List.copyOf(wanted.keySet());
        order.forEach(f -> undo.before(f.undoKey(), String.valueOf(!wanted.get(f)))); // the list only offers the opposite
        AdminScript.Result r = admin.runEach(order.stream().map(f -> command(f, wanted.get(f))).toList());
        List<Feature> failed = new java.util.ArrayList<>();
        for (int i = 0; i < order.size(); i++) {
            Feature f = order.get(i);
            boolean ok = r.ok(i);
            if (!ok) failed.add(f);
            undo.after(f.undoKey(), String.valueOf(ok == wanted.get(f)));
        }
        return new Outcome(r.declined(), failed, r.codes().contains(AdminScript.REBOOT_REQUIRED));
    }

    /** InstallState from Win32_OptionalFeature. */
    public enum State { ON, OFF, ABSENT }

    public static final List<Feature> KNOWN = List.of(
            new Feature("SMB1Protocol", "SMB 1.0", tr("Старый протокол общих папок, через него распространялся вирус WannaCry. Нужен только очень старым NAS и принтерам."), Advice.TURN_OFF),
            new Feature("MicrosoftWindowsPowerShellV2Root", "Windows PowerShell 2.0", tr("Старая версия PowerShell без защиты от вредоносных скриптов. Современный PowerShell 5.1 остаётся."), Advice.TURN_OFF),
            new Feature("Internet-Explorer-Optional-amd64", "Internet Explorer 11", tr("Устаревший браузер (Windows 10)."), Advice.TURN_OFF),
            new Feature("FaxServicesClientPackage", tr("Факсы и сканирование Windows"), tr("Отправка факсов через модем."), Advice.TURN_OFF),
            new Feature("Printing-XPSServices-Features", tr("Службы XPS"), tr("Печать в формат XPS, замену которому давно занял PDF."), Advice.TURN_OFF),
            new Feature("WorkFolders-Client", tr("Рабочие папки"), tr("Синхронизация с корпоративным сервером."), Advice.TURN_OFF),
            new Feature("DirectPlay", "DirectPlay", tr("Нужен старым играм (примерно до 2008 года) для запуска и сетевой игры."), Advice.TURN_ON),
            new Feature("NetFx3", ".NET Framework 3.5", tr("Нужен старым программам и играм. Windows скачает его — это займёт несколько минут."),
                    Advice.TURN_ON));

    private Features() {}

    /** States of the known components; absent ones are left out. Works without administrator rights. */
    public static Map<String, State> states() {
        String names = String.join("','", KNOWN.stream().map(Feature::name).toList());
        String json = Shell.powershell("Get-CimInstance Win32_OptionalFeature | Where-Object { @('" + names
                + "') -contains $_.Name } | Select-Object Name,InstallState | ConvertTo-Json -Compress", 60);
        return parse(json);
    }

    static Map<String, State> parse(String json) {
        Map<String, State> out = new HashMap<>();
        for (JsonObject o : Json.objects(json)) {
            long s = Json.num(o, "InstallState");
            out.put(Json.str(o, "Name"), s == 1 ? State.ON : s == 2 ? State.OFF : State.ABSENT);
        }
        return out;
    }

    public static String command(Feature f, boolean on) {
        return "dism /online /" + (on ? "enable" : "disable") + "-feature /featurename:" + f.name()
                + (on ? " /all" : "") + " /norestart";
    }
}
