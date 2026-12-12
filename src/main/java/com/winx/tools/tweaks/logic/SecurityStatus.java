package com.winx.tools.tweaks.logic;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/** How Windows protection stands. Only read and shown: OptiCore never turns any of it off. */
public final class SecurityStatus {

    /** @param uri what [ ОТКРЫТЬ ] opens: a Windows Security or Settings page */
    public record Check(String title, boolean ok, String detail, String uri) {}

    private SecurityStatus() {}

    public static List<Check> read(Registry reg) {
        List<Check> out = new ArrayList<>();
        String json = Shell.powershell("$r=@{}; try { $s=Get-MpComputerStatus -ErrorAction Stop; $r.av=$s.AntivirusEnabled; "
                + "$r.rt=$s.RealTimeProtectionEnabled; $r.age=$s.AntivirusSignatureAge; $r.tamper=$s.IsTamperProtected } catch {}; "
                + "try { $r.other=@(Get-CimInstance -Namespace root/SecurityCenter2 -ClassName AntiVirusProduct -ErrorAction Stop | "
                + "Where-Object { $_.displayName -notmatch 'Defender' } | ForEach-Object displayName) -join ', ' } catch {}; "
                + "try { $r.fw=@(Get-NetFirewallProfile -ErrorAction Stop | Where-Object { -not $_.Enabled } | ForEach-Object Name) -join ', ' ; $r.fwOk=$true } catch {}; "
                + "$r | ConvertTo-Json -Compress", 60);
        List<JsonObject> objs = Json.objects(json);
        JsonObject o = objs.isEmpty() ? new JsonObject() : objs.get(0);
        return build(o, reg);
    }

    static List<Check> build(JsonObject o, Registry reg) {
        List<Check> out = new ArrayList<>();
        String other = Json.str(o, "other");
        if (!other.isEmpty()) {
            out.add(new Check("Антивирус", true, other + " (сторонний антивирус)", "windowsdefender:"));
        } else if (o.has("av")) {
            boolean av = Json.bool(o, "av") && Json.bool(o, "rt");
            long age = Json.num(o, "age");
            out.add(new Check("Защитник Windows", av, av ? "работает, защита в реальном времени включена"
                    : "защита в реальном времени выключена", "windowsdefender:"));
            out.add(new Check("Базы антивируса", age <= 3, age <= 0 ? "обновлены сегодня" : "обновлены " + age + " дн. назад",
                    "windowsdefender://threat"));
            out.add(new Check("Защита от подделки", Json.bool(o, "tamper"), Json.bool(o, "tamper") ? "включена"
                    : "выключена — вредоносная программа может отключить защиту", "windowsdefender://threatsettings"));
        } else {
            out.add(new Check("Антивирус", false, "не удалось узнать состояние", "windowsdefender:"));
        }
        if (o.has("fwOk")) {
            String off = Json.str(o, "fw");
            out.add(new Check("Брандмауэр", off.isEmpty(), off.isEmpty() ? "включён для всех сетей" : "выключен для: " + off,
                    "windowsdefender://network"));
        }
        Object lua = reg.get(Registry.Hive.HKLM, "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Policies\\System", "EnableLUA");
        boolean uac = !(lua instanceof Integer i) || i != 0;
        out.add(new Check("Контроль учётных записей (UAC)", uac, uac ? "включён" : "выключен — программы получают права администратора без вопроса",
                "ms-settings:"));
        Object ss = reg.get(Registry.Hive.HKLM, "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Explorer", "SmartScreenEnabled");
        Object ssPolicy = reg.get(Registry.Hive.HKLM, "SOFTWARE\\Policies\\Microsoft\\Windows\\System", "EnableSmartScreen");
        boolean smart = !(ss instanceof String s && s.equalsIgnoreCase("Off")) && !(ssPolicy instanceof Integer p && p == 0);
        out.add(new Check("SmartScreen", smart, smart ? "проверяет скачанные программы" : "выключен — скачанные программы не проверяются",
                "windowsdefender://appbrowser"));
        return out;
    }
}
