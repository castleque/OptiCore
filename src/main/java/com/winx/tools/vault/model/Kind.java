package com.winx.tools.vault.model;

import static com.winx.core.L.tr;

/** What a record of «Сейф» holds. Each is a row of the table "category"; {@link #code()} links them. */
public enum Kind {
    PASSWORD(tr("Пароль")), CARD(tr("Карта")), NOTE(tr("Заметка")), OTHER(tr("Другое"));

    private final String label;

    Kind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String code() {
        return name();
    }

    public static Kind of(String code) {
        for (Kind k : values()) if (k.name().equals(code)) return k;
        return OTHER;
    }
}
