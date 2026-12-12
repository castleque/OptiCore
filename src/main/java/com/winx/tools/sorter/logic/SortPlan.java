package com.winx.tools.sorter.logic;

import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.winx.core.L.tr;

/**
 * Result of a scan: what would be moved where, and what is left alone and why.
 * Nothing on disk has changed yet.
 */
public record SortPlan(Path folder, List<Item> items, List<Skipped> skipped) {

    /**
     * A file that can be sorted.
     *
     * @param site site the file was downloaded from (e.g. "github.com"), or null if unknown
     */
    public record Item(Path source, String fileName, long size, Instant modified, String category, String site) {
        public Item(Path source, String fileName, long size, Instant modified, String category) {
            this(source, fileName, size, modified, category, null);
        }
    }

    /** A file that will not be touched. */
    public record Skipped(Path path, Reason reason) {}

    public enum Reason {
        PARTIAL(tr("недокачан")),
        HIDDEN(tr("скрытый или системный")),
        OFFICE_LOCK(tr("временный файл Office")),
        TOO_RECENT(tr("изменён меньше минуты назад")),
        NO_RULE(tr("нет подходящей категории")),
        LINK(tr("ярлык-ссылка (symlink)"));

        private final String label;

        Reason(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Number of files and bytes per category. */
    public record CategoryStats(int files, long bytes) {}

    public Map<String, CategoryStats> byCategory() {
        Map<String, CategoryStats> m = new LinkedHashMap<>();
        for (Item i : items) {
            m.merge(i.category(), new CategoryStats(1, i.size()),
                    (a, b) -> new CategoryStats(a.files() + b.files(), a.bytes() + b.bytes()));
        }
        return m;
    }

    public long totalBytes() {
        return items.stream().mapToLong(Item::size).sum();
    }
}
