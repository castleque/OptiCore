package com.winx.tools;

/** Sidebar and Overview groups, in display order. */
public enum ToolSection {
    OPTIMIZATION("ОПТИМИЗАЦИЯ"),
    TOOLS("ИНСТРУМЕНТЫ");

    private final String title;

    ToolSection(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
