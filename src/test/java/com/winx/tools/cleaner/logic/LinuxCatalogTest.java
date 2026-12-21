package com.winx.tools.cleaner.logic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Only caches are in the Linux list. */
class LinuxCatalogTest {

    @Test
    void neverPersonalData() {
        Set<String> ids = new HashSet<>();
        for (CleanCategory c : LinuxCatalog.build()) {
            assertTrue(ids.add(c.id()), "twice: " + c.id());
            if (c.kind().byCommand()) continue; // its folder only tells that there is something to ask about
            for (String r : c.roots()) {
                assertTrue(r.startsWith("/var/") == c.admin(), c.id() + ": " + r);
                assertTrue(r.startsWith("/var/") || r.matches("%(HOME|CACHE|CONFIG|DATA)%/.+/.+|%CACHE%/(thumbnails|pip|yarn|mesa_shader_cache|mesa_shader_cache_db|radv_builtin_shaders)"
                        + "|%OPTICORE_PROGRAM%/\\.update|%OPTICORE_DATA%/update"), c.id() + ": " + r); // OptiCore's own update files
                String low = r.toLowerCase(Locale.ROOT);
                for (String bad : List.of("cookies", "login data", "history", "keyring", ".ssh", ".gnupg", "/documents", "/downloads", "..")) {
                    assertFalse(low.contains(bad), c.id() + ": " + r);
                }
                if (low.startsWith("%config%") || low.startsWith("%data%")) {
                    assertTrue(low.contains("cache") || low.endsWith("/logs") || low.endsWith("cachedextensionvsixs") || low.endsWith("/user_data"), c.id() + ": " + r);
                }
            }
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void findsFoldersByPattern(@TempDir Path dir) throws Exception {
        Path home = dir.toRealPath();
        Path a = Files.createDirectories(home.resolve(".cache/google-chrome/Default/Cache"));
        Path b = Files.createDirectories(home.resolve(".cache/google-chrome/Profile 1/Cache"));
        Files.createSymbolicLink(home.resolve(".cache/google-chrome/Link"), a.getParent());
        assertEquals(Set.of(a, b), new HashSet<>(Roots.expand("%CACHE%/google-chrome/*/Cache", Map.of("CACHE", home + "/.cache"))));
        assertEquals(List.of(), Roots.expand("%NOPE%/x", Map.of()));
        assertEquals(List.of(Path.of("/var")), Roots.expand("/var", Map.of()));
    }
}
