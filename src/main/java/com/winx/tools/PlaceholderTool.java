package com.winx.tools;

import com.winx.ui.components.EmptyState;
import javafx.scene.Node;

import java.util.List;

import static com.winx.core.L.tr;

/**
 * Stand-in for a tool that is not built yet (stage 1 of the plan). Replaced by the
 * real implementation in its own stage.
 */
public final class PlaceholderTool implements Tool {

    private final String id;
    private final String title;
    private final String screenTitle;
    private final String description;
    private final int stage;

    public PlaceholderTool(String id, String title, String screenTitle, String description, int stage) {
        this.id = id;
        this.title = title;
        this.screenTitle = screenTitle;
        this.description = description;
        this.stage = stage;
    }

    @Override public String id() { return id; }
    @Override public String title() { return title; }
    @Override public String screenTitle() { return screenTitle; }
    @Override public String description() { return description; }
    @Override public boolean requiresAdmin() { return false; }

    @Override
    public Node createView() {
        return new EmptyState("module", tr("МОДУЛЬ В РАЗРАБОТКЕ  ·  ЭТАП {0}", stage));
    }

    @Override
    public OverviewCard overviewCard() {
        return new OverviewCard(List.of(description, tr("[ -- ] модуль не подключён")), tr("ОТКРЫТЬ"));
    }
}
