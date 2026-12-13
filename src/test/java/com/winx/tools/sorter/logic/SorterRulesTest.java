package com.winx.tools.sorter.logic;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Which category a file belongs to. */
class SorterRulesTest {

    @Test
    void mapsExtensionsCaseInsensitively() {
        SorterRules r = new SorterRules(SorterRules.defaults(), true);
        assertEquals(Optional.of("Изображения"), r.categoryFor("photo.JPG"));
        assertEquals(Optional.of("Документы"), r.categoryFor("Отчёт.final.PDF"));
        assertEquals(Optional.of("Архивы"), r.categoryFor("backup.tar.gz"));
        assertEquals(Optional.of(SorterRules.OTHER), r.categoryFor("data.xyz"));
        assertEquals(Optional.of(SorterRules.OTHER), r.categoryFor("README"));
        assertEquals(Optional.of(SorterRules.OTHER), r.categoryFor(".gitignore"));
    }

    @Test
    void unknownFilesStayWhenOtherIsOff() {
        SorterRules r = new SorterRules(SorterRules.defaults(), false);
        assertTrue(r.categoryFor("data.xyz").isEmpty());
        assertFalse(r.categories().contains(SorterRules.OTHER));
    }

    @Test
    void firstCategoryWinsAndExtensionsAreNormalised() {
        Map<String, List<String>> m = new LinkedHashMap<>();
        m.put("A", List.of(".TXT ", "md"));
        m.put("B", List.of("txt"));
        SorterRules r = new SorterRules(m, true);
        assertEquals(Optional.of("A"), r.categoryFor("x.txt"));
        assertEquals(List.of("A", "B", SorterRules.OTHER), r.categories());
    }

    @Test
    void extension() {
        assertEquals("jpg", SorterRules.extension("a.b.JPG"));
        assertEquals("", SorterRules.extension("noext"));
        assertEquals("", SorterRules.extension("trailingdot."));
        assertEquals("", SorterRules.extension(".hidden"));
    }
}
