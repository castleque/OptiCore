package com.winx.tools.tweaks;

import com.winx.AppContext;
import com.winx.tools.OverviewCard;
import com.winx.tools.Tool;
import com.winx.tools.ToolSection;
import com.winx.tools.tweaks.logic.Section;
import com.winx.tools.tweaks.logic.TweakBackup;
import com.winx.tools.tweaks.logic.TweakCatalog;
import javafx.scene.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import static com.winx.core.L.tr;

/**
 * One section of Windows optimization (Базовое, Конфиденциальность, … Обслуживание) as its own sidebar entry
 * under «ОПТИМИЗАЦИЯ». All of them share one {@link TweaksContext}, made when the first one opens.
 * Only «Базовое» has an Overview card, which stands for all of them.
 */
public final class TweaksTool implements Tool {

    private final AppContext ctx;
    private final Section section;
    private final Supplier<TweaksContext> shared;

    private TweaksTool(AppContext ctx, Section section, Supplier<TweaksContext> shared) {
        this.ctx = ctx;
        this.section = section;
        this.shared = shared;
    }

    /** The sections in sidebar order. */
    public static List<Tool> all(AppContext ctx) {
        TweaksContext[] one = new TweaksContext[1];
        Supplier<TweaksContext> shared = () -> {
            if (one[0] == null) one[0] = new TweaksContext(ctx);
            return one[0];
        };
        List<Tool> out = new ArrayList<>();
        for (Section s : Section.values()) {
            if (s == Section.LEGACY) continue; // the user took it out of the menu for now; it comes back with the choice of tabs
            out.add(new TweaksTool(ctx, s, shared));
        }
        return out;
    }

    /** "tweaks" for the first section (so --open=tweaks keeps working), "tweaks-privacy" and so on. */
    @Override public String id() {
        return section == Section.BASIC ? "tweaks" : "tweaks-" + section.name().toLowerCase(Locale.ROOT);
    }

    @Override public String title() { return section.label().toUpperCase(Locale.ROOT); }
    @Override public String screenTitle() { return section.label(); }
    @Override public String description() { return section.about(); }
    @Override public ToolSection section() { return ToolSection.OPTIMIZATION; }
    @Override public boolean requiresAdmin() { return false; }
    @Override public boolean primary() { return section == Section.BASIC; }
    @Override public String cardTitle() { return tr("ОПТИМИЗАЦИЯ WINDOWS"); }

    @Override
    public Node createView() {
        return new SectionView(shared.get(), section);
    }

    @Override
    public OverviewCard overviewCard() {
        TweakBackup b = new TweakBackup(ctx.paths().dataDir().resolve("tweaks-backup.json"));
        long n = java.util.stream.Stream.concat(TweakCatalog.all().stream(), TweakCatalog.retired().stream()).filter(t -> b.has(t.id())).count();
        return new OverviewCard(List.of(tr("7 разделов: игры, приватность, вид Windows, автозапуск…"),
                n == 0 ? tr("OptiCore пока ничего не менял") : tr("Изменено OptiCore: {0} — можно вернуть", n)), tr("ОТКРЫТЬ"));
    }
}
