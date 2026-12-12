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

/**
 * One section of Windows optimization (Базовое, Безопасность, … Обслуживание) as its own sidebar entry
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

    /** The 12 sections in sidebar order. */
    public static List<Tool> all(AppContext ctx) {
        TweaksContext[] one = new TweaksContext[1];
        Supplier<TweaksContext> shared = () -> {
            if (one[0] == null) one[0] = new TweaksContext(ctx);
            return one[0];
        };
        List<Tool> out = new ArrayList<>();
        for (Section s : Section.values()) out.add(new TweaksTool(ctx, s, shared));
        return out;
    }

    /** "tweaks" for the first section (so --open=tweaks keeps working), "tweaks-security" and so on. */
    @Override public String id() {
        return section == Section.BASIC ? "tweaks" : "tweaks-" + section.name().toLowerCase(Locale.ROOT);
    }

    @Override public String title() { return section.label().toUpperCase(Locale.ROOT); }
    @Override public String screenTitle() { return section.label(); }
    @Override public String description() { return section.about(); }
    @Override public ToolSection section() { return ToolSection.OPTIMIZATION; }
    @Override public boolean requiresAdmin() { return false; }
    @Override public boolean primary() { return section == Section.BASIC; }
    @Override public String cardTitle() { return "ОПТИМИЗАЦИЯ WINDOWS"; }

    @Override
    public Node createView() {
        return new SectionView(shared.get(), section);
    }

    @Override
    public OverviewCard overviewCard() {
        TweakBackup b = new TweakBackup(ctx.paths().dataDir().resolve("tweaks-backup.json"));
        long n = TweakCatalog.all().stream().filter(t -> b.has(t.id())).count();
        return new OverviewCard(List.of("12 разделов: игры, приватность, питание, автозапуск…",
                n == 0 ? "OptiCore пока ничего не менял" : "Изменено OptiCore: " + n + " — можно вернуть"), "ОТКРЫТЬ");
    }
}
