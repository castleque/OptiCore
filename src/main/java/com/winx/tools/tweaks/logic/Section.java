package com.winx.tools.tweaks.logic;

import static com.winx.core.L.tr;

/** The parts of «Оптимизации», in sidebar order. */
public enum Section {
    BASIC(tr("Базовое"), tr("Игры, мышь, клавиатура и проводник: то, что стоит поменять почти всем.")),
    PRIVACY(tr("Конфиденциальность"), tr("Меньше данных уходит в Microsoft и рекламу.")),
    CUSTOM(tr("Кастомизация"), tr("Как выглядят Windows, панель задач и проводник.")),
    DEBLOAT(tr("Выпиливание"), tr("Удаление предустановленных приложений, которые мало кому нужны.")),
    BACKGROUND(tr("Фоновая активность"), tr("Что запускается вместе с Windows и работает в фоне.")),
    LEGACY(tr("Устаревшее"), tr("Старые компоненты Windows: выключить ненужные и опасные, включить нужные старым играм.")),
    MAINTENANCE(tr("Обслуживание"), tr("Починка системных файлов и уборка после обновлений средствами самой Windows."));

    private final String label;
    private final String about;

    Section(String label, String about) {
        this.label = label;
        this.about = about;
    }

    public String label() {
        return label;
    }

    public String about() {
        return about;
    }
}
