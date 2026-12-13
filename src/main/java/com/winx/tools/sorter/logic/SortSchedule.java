package com.winx.tools.sorter.logic;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Locale;

import static com.winx.core.L.tr;

/**
 * Schedule for automatic jobs (sorting, cleaning): every day, or one day a week, at a fixed
 * time. Builds the Windows Task Scheduler definition that starts {@code OptiCore.exe --auto-…}.
 * Pure logic, no processes: the task itself is registered by the UI layer.
 */
public record SortSchedule(DayOfWeek day, LocalTime time) {

    /** Name of the task in the Windows Task Scheduler (root folder: needs no admin rights). */
    public static final String TASK_NAME = "OptiCore AutoSort";
    /** Command-line flag that runs one sort without a window and exits. */
    public static final String AUTO_SORT_FLAG = "--auto-sort";

    private static final DateTimeFormatter BOUNDARY = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    /**
     * Short Russian day names, Monday first. Written out because the packaged OptiCore.exe
     * ships a trimmed Java without locale data, where Russian names come out as "SAT".
     */
    private static final String[] DAYS = {tr("пн"), tr("вт"), tr("ср"), tr("чт"), tr("пт"), tr("сб"), tr("вс")};

    /** @param day null means every day */
    public SortSchedule {
        if (time == null) throw new IllegalArgumentException("time");
    }

    public static SortSchedule of(String day, String time) {
        return new SortSchedule(day == null ? null : DayOfWeek.valueOf(day), LocalTime.parse(time, HM));
    }

    /** Times offered in the UI: every half hour. */
    public static List<String> timeChoices() {
        return java.util.stream.IntStream.range(0, 48)
                .mapToObj(i -> LocalTime.of(i / 2, (i % 2) * 30).format(HM))
                .toList();
    }

    /** The first run strictly after {@code now}. */
    public LocalDateTime nextRun(LocalDateTime now) {
        LocalDateTime candidate = now.toLocalDate().atTime(time);
        if (day == null) {
            return candidate.isAfter(now) ? candidate : candidate.plusDays(1);
        }
        LocalDate date = now.toLocalDate().with(TemporalAdjusters.nextOrSame(day));
        candidate = date.atTime(time);
        return candidate.isAfter(now) ? candidate : candidate.plusWeeks(1);
    }

    /** "пт 11.12 в 18:00". */
    public static String describeRun(LocalDateTime when) {
        return tr("{0} {1} в {2}", DAYS[when.getDayOfWeek().getValue() - 1], when.format(DateTimeFormatter.ofPattern("dd.MM")), when.format(HM));
    }

    /**
     * Task Scheduler XML. Runs with the user's normal rights, at low priority, even on
     * battery; a run missed while the computer was off happens as soon as it is on again.
     */
    public String taskXml(String exePath, LocalDate startDate) {
        return taskXml(exePath, startDate, AUTO_SORT_FLAG, "OptiCore: automatic sorting of the Downloads folder");
    }

    /** Same schedule for another job, e.g. {@code --auto-clean}. */
    public String taskXml(String exePath, LocalDate startDate, String arguments, String description) {
        String trigger = day == null
                ? "      <ScheduleByDay>\n        <DaysInterval>1</DaysInterval>\n      </ScheduleByDay>\n"
                : "      <ScheduleByWeek>\n        <DaysOfWeek>\n          <" + dayElement(day) + " />\n"
                + "        </DaysOfWeek>\n        <WeeksInterval>1</WeeksInterval>\n      </ScheduleByWeek>\n";
        return "<?xml version=\"1.0\" encoding=\"UTF-16\"?>\n"
                + "<Task version=\"1.2\" xmlns=\"http://schemas.microsoft.com/windows/2004/02/mit/task\">\n"
                + "  <RegistrationInfo>\n"
                + "    <Description>" + xml(description) + "</Description>\n"
                + "  </RegistrationInfo>\n"
                + "  <Triggers>\n"
                + "    <CalendarTrigger>\n"
                + "      <StartBoundary>" + startDate.atTime(time).format(BOUNDARY) + "</StartBoundary>\n"
                + "      <Enabled>true</Enabled>\n"
                + trigger
                + "    </CalendarTrigger>\n"
                + "  </Triggers>\n"
                + "  <Principals>\n"
                + "    <Principal id=\"Author\">\n"
                + "      <LogonType>InteractiveToken</LogonType>\n"
                + "      <RunLevel>LeastPrivilege</RunLevel>\n"
                + "    </Principal>\n"
                + "  </Principals>\n"
                + "  <Settings>\n"
                + "    <MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy>\n"
                + "    <DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>\n"
                + "    <StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>\n"
                + "    <StartWhenAvailable>true</StartWhenAvailable>\n"
                + "    <IdleSettings>\n"
                + "      <StopOnIdleEnd>false</StopOnIdleEnd>\n"
                + "      <RestartOnIdle>false</RestartOnIdle>\n"
                + "    </IdleSettings>\n"
                + "    <ExecutionTimeLimit>PT30M</ExecutionTimeLimit>\n"
                + "    <Priority>7</Priority>\n"
                + "  </Settings>\n"
                + "  <Actions Context=\"Author\">\n"
                + "    <Exec>\n"
                + "      <Command>" + xml(exePath) + "</Command>\n"
                + "      <Arguments>" + xml(arguments) + "</Arguments>\n"
                + "    </Exec>\n"
                + "  </Actions>\n"
                + "</Task>\n";
    }

    /** The same schedule for a systemd timer: "Fri *-*-* 18:00:00". */
    public String systemdCalendar() {
        String at = "*-*-* " + time.format(HM) + ":00";
        return day == null ? at : dayElement(day).substring(0, 3) + " " + at;
    }

    private static String dayElement(DayOfWeek d) {
        String name = d.name();
        return name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    private static String xml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
