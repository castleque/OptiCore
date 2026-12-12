package com.winx.tools;

import javafx.scene.Node;

/**
 * One WINX tool: a sidebar entry, a screen and a card on the Overview.
 * Add a new tool by implementing this interface and registering it in {@link ToolRegistry}.
 */
public interface Tool {

    /** Stable id, e.g. {@code "sorter"}. Used in settings and logs. */
    String id();

    /** Sidebar and card title in capitals, e.g. {@code "СОРТИРОВКА"}. */
    String title();

    /** Full screen title, e.g. {@code "СОРТИРОВКА ЗАГРУЗОК"}. */
    default String screenTitle() {
        return title();
    }

    /** One line shown under the screen title and on the card. */
    String description();

    /** Group in the sidebar and on the Overview. */
    default ToolSection section() {
        return ToolSection.TOOLS;
    }

    /**
     * Main tools get a card on the Overview and a Ctrl+N key. The sections of «Оптимизация» other
     * than the first are sidebar entries only, so the Overview stays short.
     */
    default boolean primary() {
        return true;
    }

    /** Title of the Overview card; the sidebar title by default. */
    default String cardTitle() {
        return title();
    }

    /** True if the whole tool needs administrator rights. */
    boolean requiresAdmin();

    /** Builds the tool screen. Called once, the first time the tool is opened. */
    Node createView();

    /** Data for the Overview card. Called each time the Overview is shown, so keep it cheap. */
    OverviewCard overviewCard();
}
