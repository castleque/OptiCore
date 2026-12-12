package com.winx.tools.tweaks.logic;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Scheduled tasks: Microsoft's data collection and other programs' updaters. */
public final class Tasks {

    /** @param known the description OptiCore has for it; null for other programs' tasks */
    public record Task(String path, String name, boolean enabled, String author, Known known) {

        public String full() {
            return path + name;
        }

        /** Key in {@link UndoStore}. */
        public String undoKey() {
            return "task:" + full();
        }

        public boolean microsoft() {
            return path.startsWith("\\Microsoft\\");
        }
    }

    public record Known(String full, String title, String about) {}

    /** Microsoft tasks that only collect and send usage data; Windows works the same without them. */
    public static final List<Known> TELEMETRY = List.of(
            new Known("\\Microsoft\\Windows\\Application Experience\\Microsoft Compatibility Appraiser",
                    "Оценка совместимости", "Собирает сведения о программах для Microsoft. Много читает диск."),
            new Known("\\Microsoft\\Windows\\Application Experience\\ProgramDataUpdater",
                    "Сбор данных о программах", "Данные для программы улучшения качества."),
            new Known("\\Microsoft\\Windows\\Application Experience\\StartupAppTask",
                    "Проверка автозагрузки", "Оценивает, как программы замедляют запуск."),
            new Known("\\Microsoft\\Windows\\Customer Experience Improvement Program\\Consolidator",
                    "Программа улучшения качества", "Собирает и отправляет статистику использования."),
            new Known("\\Microsoft\\Windows\\Customer Experience Improvement Program\\UsbCeip",
                    "Статистика USB", "Данные об USB-устройствах для Microsoft."),
            new Known("\\Microsoft\\Windows\\Autochk\\Proxy", "Данные проверки диска",
                    "Отправляет данные о проверке диска при загрузке."),
            new Known("\\Microsoft\\Windows\\DiskDiagnostic\\Microsoft-Windows-DiskDiagnosticDataCollector",
                    "Сбор данных о дисках", "Отправляет диагностику дисков в Microsoft."),
            new Known("\\Microsoft\\Windows\\Feedback\\Siuf\\DmClient", "Отзывы: опросы",
                    "Опросы «Центра отзывов»."),
            new Known("\\Microsoft\\Windows\\Feedback\\Siuf\\DmClientOnScenarioDownload", "Отзывы: сценарии",
                    "Сценарии опросов «Центра отзывов»."),
            new Known("\\Microsoft\\Windows\\Windows Error Reporting\\QueueReporting", "Отправка отчётов об ошибках",
                    "Отправляет накопленные отчёты о сбоях программ."),
            new Known("\\Microsoft\\Windows\\Maps\\MapsUpdateTask", "Обновление карт", "Скачивает офлайн-карты."),
            new Known("\\Microsoft\\Windows\\Maps\\MapsToastTask", "Уведомления карт", "Уведомления приложения «Карты»."));

    private Tasks() {}

    public static List<Task> list() {
        String json = Shell.powershell("Get-ScheduledTask | Select-Object TaskPath,TaskName,"
                + "@{n='State';e={[string]$_.State}},Author | ConvertTo-Json -Compress", 60);
        return parse(json);
    }

    static List<Task> parse(String json) {
        List<Task> out = new ArrayList<>();
        for (JsonObject o : Json.objects(json)) {
            String path = Json.str(o, "TaskPath");
            String name = Json.str(o, "TaskName");
            if (name.isEmpty()) continue;
            String full = path + name;
            Known k = TELEMETRY.stream().filter(x -> x.full().equalsIgnoreCase(full)).findFirst().orElse(null);
            out.add(new Task(path, name, !Json.str(o, "State").equalsIgnoreCase("Disabled"), Json.str(o, "Author"), k));
        }
        return out;
    }

    /** What «Задачи» shows: Microsoft's data collection, and every task of other programs. */
    public static List<Task> shown(List<Task> all) {
        List<Task> out = new ArrayList<>();
        for (Known k : TELEMETRY) all.stream().filter(t -> t.known() == k).findFirst().ifPresent(out::add);
        all.stream().filter(t -> !t.microsoft() && t.known() == null && !internal(t)).forEach(out::add);
        return out;
    }

    /** OptiCore's own tasks (managed in «Сортировка» and «Очистка») and Windows' own root-level helper. */
    static boolean internal(Task t) {
        return t.name().startsWith("OptiCore ") || t.name().equalsIgnoreCase("CreateExplorerShellUnelevatedTask");
    }

    public static Optional<Known> known(String full) {
        return TELEMETRY.stream().filter(x -> x.full().equalsIgnoreCase(full)).findFirst();
    }

    /** @param declined no administrator rights: nothing changed; @param failed tasks that are not as wanted */
    public record Outcome(boolean declined, List<Task> failed) {}

    /** Changes tasks and reads the scheduler again ({@code list}) to see what really happened. */
    public static Outcome set(UndoStore undo, TweakEngine.AdminRunner runner, java.util.function.Supplier<List<Task>> list,
                              Map<Task, Boolean> wanted) throws InterruptedException {
        wanted.keySet().forEach(t -> undo.before(t.undoKey(), String.valueOf(t.enabled())));
        boolean declined = runner.run(commands(wanted)) == TweakEngine.DECLINED;
        List<Task> after = list.get();
        List<Task> failed = new ArrayList<>();
        wanted.forEach((t, on) -> {
            Boolean now = after.stream().filter(x -> x.full().equalsIgnoreCase(t.full())).map(Task::enabled).findFirst().orElse(null);
            if (now == null || now != on.booleanValue()) failed.add(t);
            if (now != null) undo.after(t.undoKey(), String.valueOf(now));
        });
        return new Outcome(declined, failed);
    }

    /** schtasks lines for the admin script. */
    public static List<String> commands(Map<Task, Boolean> wanted) {
        List<String> out = new ArrayList<>();
        wanted.forEach((t, on) -> out.add("schtasks /change /tn \"" + t.full() + "\" /" + (on ? "enable" : "disable")));
        return out;
    }
}
