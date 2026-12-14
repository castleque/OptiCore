package com.winx.tools.tweaks;

import com.winx.AppContext;
import com.winx.tools.OverviewCard;
import com.winx.tools.Tool;
import com.winx.tools.ToolSection;
import com.winx.tools.tweaks.logic.LinuxAutostart;
import javafx.scene.Node;

import java.util.List;

import static com.winx.core.L.tr;

/** «Запуск»: only on Linux. On Windows its place is taken by «Фоновая активность». */
public final class LinuxStartTool implements Tool {

    private final AppContext ctx;

    public LinuxStartTool(AppContext ctx) {
        this.ctx = ctx;
    }

    @Override public String id() { return "linux-start"; }
    @Override public String title() { return tr("ЗАПУСК"); }
    @Override public String screenTitle() { return tr("Запуск системы"); }
    @Override public String description() { return tr("Что открывается само после входа и почему компьютер долго включается."); }
    @Override public ToolSection section() { return ToolSection.OPTIMIZATION; }
    @Override public boolean requiresAdmin() { return false; }

    @Override
    public Node createView() {
        return new LinuxStartView(new TweaksContext(ctx, null), LinuxAutostart.current());
    }

    @Override
    public OverviewCard overviewCard() {
        long on = LinuxAutostart.current().list().entries().stream().filter(LinuxAutostart.Entry::enabled).count();
        return new OverviewCard(List.of(tr("Программ в автозапуске: {0}", on), tr("Покажет, что замедляет включение")), tr("ОТКРЫТЬ"));
    }
}
