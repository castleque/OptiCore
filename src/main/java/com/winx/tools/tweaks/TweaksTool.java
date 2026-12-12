package com.winx.tools.tweaks;

import com.winx.AppContext;
import com.winx.tools.OverviewCard;
import com.winx.tools.Tool;
import com.winx.tools.ToolSection;
import com.winx.tools.tweaks.logic.TweakBackup;
import com.winx.tools.tweaks.logic.TweakCatalog;
import javafx.scene.Node;

import java.util.List;

/** Tool 5: Windows settings in 11 sections — games, privacy, look, power, preinstalled apps, startup, tasks… */
public final class TweaksTool implements Tool {

    private final AppContext ctx;

    public TweaksTool(AppContext ctx) {
        this.ctx = ctx;
    }

    @Override public String id() { return "tweaks"; }
    @Override public String title() { return "ОПТИМИЗАЦИИ"; }
    @Override public String screenTitle() { return "Оптимизации Windows"; }
    @Override public String description() { return "Настройки Windows для игр, приватности и скорости — с возвратом как было."; }
    @Override public ToolSection section() { return ToolSection.OPTIMIZATION; }
    @Override public boolean requiresAdmin() { return false; }

    @Override
    public Node createView() {
        return new TweaksView(ctx);
    }

    @Override
    public OverviewCard overviewCard() {
        TweakBackup b = new TweakBackup(ctx.paths().dataDir().resolve("tweaks-backup.json"));
        long n = TweakCatalog.all().stream().filter(t -> b.has(t.id())).count();
        return new OverviewCard(List.of("11 разделов: игры, приватность, питание, автозапуск…",
                n == 0 ? "OptiCore пока ничего не менял" : "Изменено OptiCore: " + n + " — можно вернуть"), "ОТКРЫТЬ");
    }
}
