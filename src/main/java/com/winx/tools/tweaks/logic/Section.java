package com.winx.tools.tweaks.logic;

/** The parts of «Оптимизации», in sidebar order. */
public enum Section {
    BASIC("Базовое", "Игры, мышь, клавиатура и проводник: то, что стоит поменять почти всем."),
    SECURITY("Безопасность", "Состояние защиты Windows и приватность: меньше данных уходит в Microsoft и рекламу. Защиту OptiCore не отключает."),
    CUSTOM("Кастомизация", "Как выглядят Windows, панель задач и проводник."),
    NVIDIA("Панель NVIDIA", "Драйвер NVIDIA и выбор видеокарты для игр и программ."),
    POWER("Электропитание", "Схема и режим питания, гибернация, быстрый запуск, сон USB."),
    DEBLOAT("Выпиливание", "Удаление предустановленных приложений, которые мало кому нужны."),
    BACKGROUND("Фоновая активность", "Что запускается вместе с Windows и работает в фоне."),
    DEVICES("Устройства", "Устройства с ошибками и драйверы."),
    AUDIO("Аудио", "Устройства звука и то, как Windows им управляет."),
    TASKS("Задачи", "Задачи планировщика: сбор данных Microsoft и чужие обновлялки."),
    LEGACY("Устаревшее", "Старые компоненты Windows: выключить ненужные и опасные, включить нужные старым играм."),
    MAINTENANCE("Обслуживание", "Починка системных файлов и уборка после обновлений средствами самой Windows.");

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
