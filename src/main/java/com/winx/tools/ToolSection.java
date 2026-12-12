package com.winx.tools;

import static com.winx.core.L.tr;

/** Sidebar and Overview groups, in display order. */
public enum ToolSection {
    OPTIMIZATION(tr("ОПТИМИЗАЦИЯ")),
    TOOLS(tr("ИНСТРУМЕНТЫ"));

    private final String title;

    ToolSection(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
