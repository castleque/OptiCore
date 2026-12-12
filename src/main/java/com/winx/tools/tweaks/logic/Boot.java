package com.winx.tools.tweaks.logic;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static com.winx.core.L.tr;

/**
 * What the Windows boot screen shows. Kept in the boot store (BCD), which only an administrator may even read,
 * so every change reads the result back in the same elevated script.
 * These settings are not in BitLocker's default validation profile, so it does not ask for the recovery key.
 */
public final class Boot {

    public enum Item {
        LOGO(tr("Выключить логотип Windows при загрузке"), tr("Экран загрузки остаётся без логотипа Windows или производителя компьютера."), "16000067"),
        ANIMATION(tr("Выключить анимацию при загрузке"), tr("Без крутящихся точек на экране загрузки."), "16000069");

        private final String title;
        private final String about;
        private final String element;

        Item(String title, String about, String element) {
            this.title = title;
            this.about = about;
            this.element = element;
        }

        public String title() {
            return title;
        }

        public String about() {
            return about;
        }
    }

    /** @param states what is really set now; empty when it could not be read */
    public record Outcome(boolean declined, Map<Item, Boolean> states) {}

    /** {globalsettings} in the registry view of the boot store. */
    private static final String STORE = "BCD00000000\\Objects\\{7ea2e1ac-2e61-4728-aaa3-896d9d0a9f0e}";

    private Boot() {}

    /** For OptiCore running as administrator: no prompt needed. */
    public static Map<Item, Boolean> read(Registry reg) {
        Map<Item, Boolean> m = new EnumMap<>(Item.class);
        if (!reg.keyExists(Registry.Hive.HKLM, STORE)) return m;
        for (Item i : Item.values()) {
            m.put(i, reg.get(Registry.Hive.HKLM, STORE + "\\Elements\\" + i.element, "Element") instanceof byte[] b && b.length > 0 && b[0] != 0);
        }
        return m;
    }

    /** @param wanted item → true to hide it on the boot screen; empty = only read */
    public static Outcome apply(AdminScript admin, Map<Item, Boolean> wanted) throws InterruptedException {
        List<String> lines = new ArrayList<>();
        wanted.forEach((i, hide) -> lines.add(hide ? "bcdedit /set {globalsettings} custom:" + i.element + " true"
                : "bcdedit /deletevalue {globalsettings} custom:" + i.element));
        int check = lines.size();
        lines.add("reg query \"HKLM\\" + STORE + "\"");
        for (Item i : Item.values()) lines.add("reg query \"HKLM\\" + STORE + "\\Elements\\" + i.element + "\" /v Element | findstr /e 01");
        AdminScript.Result r = admin.runEach(lines);
        Map<Item, Boolean> m = new EnumMap<>(Item.class);
        if (r.declined() || !r.ok(check)) return new Outcome(r.declined(), m);
        for (Item i : Item.values()) {
            int code = r.codes().get(check + 1 + i.ordinal());
            if (code == 0 || code == 1) m.put(i, code == 0);
        }
        return new Outcome(false, m);
    }
}
