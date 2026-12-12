package com.winx.tools.tweaks.logic;

import com.winx.core.Elevated;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Never touches the real boot store: the administrator launcher is replaced. */
class BootTest {

    private final List<String> seen = new ArrayList<>();

    private AdminScript fake(String... codes) {
        return new AdminScript(1000, (line, ms) -> {
            try {
                Path script = Path.of(line.replace("\"", ""));
                seen.addAll(Files.readAllLines(script).stream().filter(l -> l.startsWith("bcdedit") || l.startsWith("reg ")).toList());
                Files.write(script.resolveSibling(script.getFileName().toString().replace(".cmd", ".out")), List.of(codes));
                return 0;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Test
    void setsAndReadsBack() throws Exception {
        Boot.Outcome r = Boot.apply(fake("0", "0", "0", "1"), Map.of(Boot.Item.LOGO, true));
        assertEquals(Map.of(Boot.Item.LOGO, true, Boot.Item.ANIMATION, false), r.states());
        assertEquals("bcdedit /set {globalsettings} custom:16000067 true >nul 2>&1", seen.get(0));
        assertEquals(4, seen.size());
    }

    @Test
    void turningOffDeletesTheSetting() throws Exception {
        Boot.Outcome r = Boot.apply(fake("0", "0", "1", "1"), Map.of(Boot.Item.ANIMATION, false));
        assertTrue(seen.get(0).startsWith("bcdedit /deletevalue {globalsettings} custom:16000069"));
        assertEquals(Map.of(Boot.Item.LOGO, false, Boot.Item.ANIMATION, false), r.states());
    }

    @Test
    void unreadableStoreIsUnknownNotOff() throws Exception {
        assertTrue(Boot.apply(fake("1", "1", "1"), Map.of()).states().isEmpty());
        Boot.Outcome declined = Boot.apply(new AdminScript(1000, (l, ms) -> Elevated.DECLINED), Map.of());
        assertTrue(declined.declined());
        assertTrue(declined.states().isEmpty());
    }
}
