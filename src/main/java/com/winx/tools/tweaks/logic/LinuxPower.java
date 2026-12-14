package com.winx.tools.tweaks.logic;

import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

import static com.winx.core.L.tr;

/**
 * The power mode of Linux: the same switch as in the settings of GNOME and KDE. It belongs to power-profiles-daemon
 * (or tuned, which answers in its place) and needs no administrator rights.
 */
public final class LinuxPower {

    public enum Mode {
        SAVER("power-saver", tr("Экономия"), tr("Батареи хватает дольше, вентилятор тише. Игры и тяжёлые программы работают медленнее.")),
        BALANCED("balanced", tr("Баланс"), tr("Обычный режим: быстро, когда нужно, и экономно в остальное время.")),
        PERFORMANCE("performance", tr("Производительность"), tr("Самая высокая скорость. Компьютер греется и шумит сильнее, батарея садится быстрее."));

        private final String id;
        public final String label;
        public final String about;

        Mode(String id, String label, String about) {
            this.id = id;
            this.label = label;
            this.about = about;
        }
    }

    /** @param modes the ones this computer can do */
    public record State(List<Mode> modes, Mode active) {}

    /** The older name is known to every version; the newer one is for the day it goes away. */
    private static final String[][] ADDRESSES = {
            {"net.hadess.PowerProfiles", "/net/hadess/PowerProfiles", "net.hadess.PowerProfiles"},
            {"org.freedesktop.UPower.PowerProfiles", "/org/freedesktop/UPower/PowerProfiles", "org.freedesktop.UPower.PowerProfiles"}};

    private final Function<String[], String> run;
    private String[] address;

    public LinuxPower(Function<String[], String> run) {
        this.run = run;
    }

    /** Null when this system has no such switch. */
    public synchronized State read() {
        for (String[] a : address == null ? ADDRESSES : new String[][]{address}) {
            Mode active = find(ask(a, "ActiveProfile")).stream().findFirst().orElse(null);
            if (active == null) continue;
            address = a;
            List<Mode> modes = find(ask(a, "Profiles"));
            return new State(modes.isEmpty() ? List.of(active) : modes, active);
        }
        return null;
    }

    /** Switches the mode and returns how things are now. */
    public synchronized State set(Mode m) {
        if (address != null) run.apply(new String[]{"busctl", "--system", "set-property", address[0], address[1], address[2], "ActiveProfile", "s", m.id});
        return read();
    }

    private String ask(String[] a, String property) {
        return run.apply(new String[]{"busctl", "--system", "get-property", a[0], a[1], a[2], property});
    }

    private static List<Mode> find(String text) {
        return text == null ? List.of() : Arrays.stream(Mode.values()).filter(m -> text.contains("\"" + m.id + "\"")).toList();
    }
}
