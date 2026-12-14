package com.winx.tools.tweaks;

import com.winx.AppContext;
import com.winx.core.Os;
import com.winx.tools.OverviewCard;
import com.winx.tools.Tool;
import com.winx.tools.ToolSection;
import com.winx.tools.tweaks.logic.LinuxPower;
import com.winx.tools.tweaks.logic.LinuxServices;
import javafx.scene.Node;

import java.util.List;

import static com.winx.core.L.tr;

/** «Службы и питание»: only on Linux; on Windows the same is spread over the sections of the optimization. */
public final class LinuxServicesTool implements Tool {

    private final AppContext ctx;

    public LinuxServicesTool(AppContext ctx) {
        this.ctx = ctx;
    }

    @Override public String id() { return "linux-services"; }
    @Override public String title() { return tr("СЛУЖБЫ И ПИТАНИЕ"); }
    @Override public String screenTitle() { return tr("Службы и питание"); }
    @Override public String description() { return tr("Режим питания и службы, которые работают в фоне, даже если вам не нужны."); }
    @Override public ToolSection section() { return ToolSection.OPTIMIZATION; }
    @Override public boolean requiresAdmin() { return false; }
    /** Only in the menu: no card on the Overview. */
    @Override public boolean primary() { return false; }

    @Override
    public Node createView() {
        return new LinuxServicesView(new TweaksContext(ctx, null), LinuxServices.current(ctx.admin()), new LinuxPower(cmd -> Os.output(15, cmd)));
    }

    @Override
    public OverviewCard overviewCard() {
        return new OverviewCard(List.of(), tr("ОТКРЫТЬ"));
    }
}
