package com.winx.tools.tweaks.logic;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/** Devices Windows reports a problem with, and sound devices. */
public final class Devices {

    public record Problem(String name, String kind, int code, String text) {}

    public record Sound(String name, String maker, String status) {}

    private Devices() {}

    /** null when Windows did not answer: that is not the same as "no problems". */
    public static List<Problem> problems() {
        String json = Shell.powershell("$x=@(Get-CimInstance Win32_PnPEntity -ErrorAction Stop | Where-Object { $_.ConfigManagerErrorCode -ne 0 } | "
                + "Select-Object Name,PNPClass,ConfigManagerErrorCode); if ($x.Count) { ConvertTo-Json -Compress -InputObject $x } else { '[]' }", 60);
        return json == null || !json.startsWith("[") ? null : parseProblems(json);
    }

    static List<Problem> parseProblems(String json) {
        List<Problem> out = new ArrayList<>();
        for (JsonObject o : Json.objects(json)) {
            int code = (int) Json.num(o, "ConfigManagerErrorCode");
            String name = Json.str(o, "Name");
            out.add(new Problem(name.isEmpty() ? "Неизвестное устройство" : name, Json.str(o, "PNPClass"), code, explain(code)));
        }
        return out;
    }

    /** Device Manager error codes, in plain words. */
    static String explain(int code) {
        return switch (code) {
            case 1 -> "не настроено — нужен драйвер";
            case 3 -> "драйвер повреждён или не хватает памяти";
            case 10 -> "не запускается — обычно помогает новый драйвер с сайта производителя";
            case 12 -> "не хватает ресурсов (конфликт с другим устройством)";
            case 14 -> "заработает после перезагрузки";
            case 18 -> "драйвер нужно переустановить";
            case 19 -> "в реестре повреждены сведения об устройстве";
            case 21, 47 -> "Windows удаляет это устройство или оно подготовлено к извлечению";
            case 22 -> "отключено вручную в диспетчере устройств";
            case 24 -> "устройство отсутствует или работает неправильно";
            case 28 -> "драйвер не установлен";
            case 29 -> "отключено в BIOS";
            case 31 -> "Windows не смогла загрузить драйвер";
            case 32 -> "служба драйвера отключена";
            case 37, 39, 41 -> "драйвер не загрузился — переустановите его";
            case 43 -> "устройство сообщило о сбое — переподключите его или обновите драйвер";
            case 45 -> "сейчас не подключено";
            case 48 -> "драйвер заблокирован как несовместимый";
            case 52 -> "у драйвера нет действительной цифровой подписи";
            default -> "ошибка " + code;
        };
    }

    public static List<Sound> sound() {
        String json = Shell.powershell("Get-CimInstance Win32_SoundDevice | Select-Object Name,Manufacturer,Status | ConvertTo-Json -Compress", 30);
        List<Sound> out = new ArrayList<>();
        for (JsonObject o : Json.objects(json)) {
            out.add(new Sound(Json.str(o, "Name"), Json.str(o, "Manufacturer"), Json.str(o, "Status")));
        }
        return out;
    }
}
