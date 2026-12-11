package com.winx.tools;

import java.util.List;

/**
 * Content of a tool card on the Overview screen.
 *
 * @param lines       2–3 short status lines
 * @param actionLabel button text, e.g. {@code "ЗАПУСТИТЬ"}
 */
public record OverviewCard(List<String> lines, String actionLabel) {}
