package com.winx.tools.vault.ui;

import com.winx.tools.vault.model.Kind;
import com.winx.tools.vault.model.VaultCheck;
import com.winx.tools.vault.model.VaultItem;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.winx.core.L.tr;

/** The summary of «Сейф»: how many records of each kind, cards that run out, the latest changes. */
public final class VaultReport {

    private VaultReport() {}

    /** @param all newest change first, as {@code ItemDao.find} gives them */
    public static String text(Map<Kind, Integer> counts, List<VaultItem> all, YearMonth now) {
        List<String> out = new ArrayList<>();
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        out.add(tr("Всего записей: {0}", total));
        for (Map.Entry<Kind, Integer> e : counts.entrySet()) out.add("  " + e.getKey().label() + " — " + e.getValue());

        List<String> expired = new ArrayList<>();
        List<String> soon = new ArrayList<>();
        for (VaultItem i : all) {
            if (i.kind() != Kind.CARD) continue;
            YearMonth until = VaultCheck.expiry(i.expiry());
            if (until == null) continue;
            if (until.isBefore(now)) expired.add(i.title() + " (" + i.expiry() + ")");
            else if (!until.isAfter(now.plusMonths(3))) soon.add(i.title() + " (" + i.expiry() + ")");
        }
        out.add("");
        out.add(expired.isEmpty() ? tr("Просроченных карт нет.") : tr("Срок уже прошёл: {0}", String.join(", ", expired)));
        out.add(soon.isEmpty() ? tr("В ближайшие 3 месяца ни одна карта не истекает.") : tr("Истекают в ближайшие 3 месяца: {0}", String.join(", ", soon)));

        if (!all.isEmpty()) {
            out.add("");
            out.add(tr("Последние изменения:"));
            all.stream().limit(5).forEach(i -> out.add("  " + i.updated() + "  " + i.title() + " · " + i.kind().label()));
        }
        return String.join("\n", out);
    }
}
