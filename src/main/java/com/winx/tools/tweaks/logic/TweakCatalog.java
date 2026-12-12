package com.winx.tools.tweaks.logic;


import com.winx.tools.tweaks.logic.Tweak.Effect;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.winx.tools.tweaks.logic.Registry.Hive.HKCU;
import static com.winx.tools.tweaks.logic.Registry.Hive.HKLM;

/**
 * Every registry switch of «Оптимизации». Only documented settings that Windows itself offers
 * somewhere (Параметры, групповые политики), none that turns off protection.
 */
public final class TweakCatalog {

    static final String ADV = "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\Advanced";
    static final String CDM = "Software\\Microsoft\\Windows\\CurrentVersion\\ContentDeliveryManager";
    static final String PERSONALIZE = "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize";
    static final String SEARCH = "Software\\Microsoft\\Windows\\CurrentVersion\\Search";
    static final String CLASSIC_MENU = "Software\\Classes\\CLSID\\{86ca1aa0-34aa-4e8b-a509-50c905bae2a2}";

    private static final List<Tweak> ALL = build();

    private TweakCatalog() {}

    public static List<Tweak> all() {
        return ALL;
    }

    public static List<Tweak> of(Section s) {
        return ALL.stream().filter(t -> t.section() == s).toList();
    }

    public static Optional<Tweak> find(String id) {
        return ALL.stream().filter(t -> t.id().equals(id)).findFirst();
    }

    private static List<Tweak> build() {
        List<Tweak> l = new ArrayList<>();

        // ---------------------------------------------------------------- basic
        l.add(Tweak.of("game-mode", Section.BASIC, "Игровой режим",
                        "Windows отдаёт игре приоритет и не ставит обновления, пока вы играете.")
                .dword(HKCU, "Software\\Microsoft\\GameBar", "AutoGameModeEnabled", 1, 0, 1).group("Игры").build());
        l.add(Tweak.of("game-dvr-off", Section.BASIC, "Без фоновой записи игр",
                        "Xbox Game Bar перестаёт всё время записывать последние минуты игры — это отнимает несколько FPS. "
                                + "Снимки экрана Win+Alt+PrtScn продолжат работать.")
                .dword(HKCU, "System\\GameConfigStore", "GameDVR_Enabled", 0, 1, 1)
                .dword(HKCU, "Software\\Microsoft\\Windows\\CurrentVersion\\GameDVR", "AppCaptureEnabled", 0, 1, 1).group("Игры").build());
        l.add(Tweak.of("hags", Section.BASIC, "Аппаратное планирование GPU",
                        "Видеокарта сама распределяет свою память — чуть меньше задержка в играх. Нужна видеокарта "
                                + "не старше NVIDIA GTX 10xx или AMD RX 5000 и свежий драйвер.")
                .dword(HKLM, "SYSTEM\\CurrentControlSet\\Control\\GraphicsDrivers", "HwSchMode", 2, 1, 1)
                .after(Effect.REBOOT).group("Игры").build());
        l.add(Tweak.of("mouse-accel-off", Section.BASIC, "Без ускорения мыши",
                        "Выключает «Повышенную точность указателя»: курсор двигается ровно на столько, на сколько мышь. "
                                + "Привычнее в играх-шутерах.")
                .string(HKCU, "Control Panel\\Mouse", "MouseSpeed", "0", "1", "1")
                .string(HKCU, "Control Panel\\Mouse", "MouseThreshold1", "0", "6", "6")
                .string(HKCU, "Control Panel\\Mouse", "MouseThreshold2", "0", "10", "10")
                .after(Effect.RELOGIN).group("Мышь и клавиатура").build());
        l.add(Tweak.of("sticky-keys-off", Section.BASIC, "Не предлагать залипание клавиш",
                        "Окно «Залипание клавиш» больше не выскакивает от пяти нажатий Shift посреди игры. "
                                + "То же для фильтрации и озвучивания переключения клавиш.")
                .string(HKCU, "Control Panel\\Accessibility\\StickyKeys", "Flags", "506", "510", "510")
                .string(HKCU, "Control Panel\\Accessibility\\Keyboard Response", "Flags", "122", "126", "126")
                .string(HKCU, "Control Panel\\Accessibility\\ToggleKeys", "Flags", "58", "62", "62")
                .after(Effect.RELOGIN).group("Мышь и клавиатура").build());
        l.add(Tweak.of("show-ext", Section.BASIC, "Показывать расширения файлов",
                        "Видно «фото.jpg.exe», а не «фото.jpg» — так проще заметить подозрительный файл.")
                .dword(HKCU, ADV, "HideFileExt", 0, 1, 1).after(Effect.EXPLORER).group("Проводник и файлы").build());
        l.add(Tweak.of("show-hidden", Section.BASIC, "Показывать скрытые файлы",
                        "Проводник показывает скрытые папки, например AppData. Системные файлы остаются скрытыми.")
                .dword(HKCU, ADV, "Hidden", 1, 2, 2).after(Effect.EXPLORER).group("Проводник и файлы").build());
        l.add(Tweak.of("explorer-this-pc", Section.BASIC, "Проводник открывается на «Этот компьютер»",
                        "Сразу видно диски, а не «Главная» с недавними файлами.")
                .dword(HKCU, ADV, "LaunchTo", 1, 2, 2).group("Проводник и файлы").build());
        l.add(Tweak.of("taskbar-end-task", Section.BASIC, "Кнопка «Завершить задачу» у программ",
                        "Появляется по правому клику на значке программы в панели задач и сразу закрывает её, даже если она зависла. "
                                + "Несохранённое в ней пропадёт.")
                .dword(HKCU, ADV + "\\TaskbarDeveloperSettings", "TaskbarEndTask", 1, 0, 0).since(22631).group("Панель задач").build());
        l.add(Tweak.of("classic-menu", Section.BASIC, "Старое контекстное меню (Windows 10)",
                        "Правый клик сразу показывает полное меню, как в Windows 10, без пункта «Показать дополнительные параметры».")
                .value(new RegValue(HKCU, CLASSIC_MENU + "\\InprocServer32", "", "", null, null, CLASSIC_MENU))
                .after(Effect.EXPLORER).win11().group("Меню и буфер обмена").build());
        l.add(Tweak.of("menu-delay", Section.BASIC, "Быстрее открывать контекстное меню",
                        "Меню по правому клику: вложенные списки, например «Создать», раскрываются через 0,1 с вместо 0,4 с.")
                .string(HKCU, "Control Panel\\Desktop", "MenuShowDelay", "100", "400", "400")
                .after(Effect.RELOGIN).group("Меню и буфер обмена").build());
        l.add(Tweak.of("clipboard-history", Section.BASIC, "Журнал буфера обмена (Win+V)",
                        "Win+V показывает последние скопированные тексты и картинки, а не только самое последнее. Скопированные "
                                + "пароли тоже могут там остаться; после перезагрузки журнал очищается, кроме закреплённого.")
                .dword(HKCU, "Software\\Microsoft\\Clipboard", "EnableClipboardHistory", 1, 0, 0).group("Меню и буфер обмена").build());

        // ---------------------------------------------------------------- security: privacy only
        l.add(Tweak.of("telemetry-min", Section.SECURITY, "Телеметрия — только обязательная",
                        "Windows отправляет в Microsoft только обязательные сведения (уровень «Обязательные диагностические данные»).")
                .dword(HKLM, "SOFTWARE\\Policies\\Microsoft\\Windows\\DataCollection", "AllowTelemetry", 1, null, 3).build());
        l.add(Tweak.of("ad-id-off", Section.SECURITY, "Без рекламного идентификатора",
                        "Приложения не получают номер, по которому вам показывают персональную рекламу.")
                .dword(HKCU, "Software\\Microsoft\\Windows\\CurrentVersion\\AdvertisingInfo", "Enabled", 0, 1, 1).build());
        l.add(Tweak.of("tailored-off", Section.SECURITY, "Без персональных советов по диагностике",
                        "Microsoft не подбирает советы и рекламу по вашим диагностическим данным.")
                .dword(HKCU, "Software\\Microsoft\\Windows\\CurrentVersion\\Privacy", "TailoredExperiencesWithDiagnosticDataEnabled", 0, 1, 1)
                .build());
        l.add(Tweak.of("track-progs-off", Section.SECURITY, "Не следить за запуском программ",
                        "Windows не запоминает, что вы запускаете, для подсказок в меню Пуск.")
                .dword(HKCU, ADV, "Start_TrackProgs", 0, 1, 1).build());
        l.add(Tweak.of("suggestions-off", Section.SECURITY, "Без советов и рекламы в Параметрах и Пуске",
                        "Убирает «рекомендуемое содержимое» в Параметрах, предложения в меню Пуск и советы на экране блокировки.")
                .dword(HKCU, CDM, "SubscribedContent-338393Enabled", 0, 1, 1)
                .dword(HKCU, CDM, "SubscribedContent-353694Enabled", 0, 1, 1)
                .dword(HKCU, CDM, "SubscribedContent-353696Enabled", 0, 1, 1)
                .dword(HKCU, CDM, "SubscribedContent-338388Enabled", 0, 1, 1)
                .dword(HKCU, CDM, "SubscribedContent-338387Enabled", 0, 1, 1)
                .dword(HKCU, CDM, "SystemPaneSuggestionsEnabled", 0, 1, 1)
                .dword(HKCU, CDM, "RotatingLockScreenOverlayEnabled", 0, 1, 1).build());
        l.add(Tweak.of("silent-apps-off", Section.SECURITY, "Не ставить рекламные приложения без спроса",
                        "Windows перестаёт сама устанавливать «рекомендуемые» игры и программы из Store.")
                .dword(HKCU, CDM, "SilentInstalledAppsEnabled", 0, 1, 1)
                .dword(HKCU, CDM, "PreInstalledAppsEnabled", 0, 1, 1)
                .dword(HKCU, CDM, "OemPreInstalledAppsEnabled", 0, 1, 1).build());
        l.add(Tweak.of("activity-off", Section.SECURITY, "Без журнала действий",
                        "Windows не собирает и не отправляет историю открытых файлов и сайтов («Журнал действий»).")
                .dword(HKLM, "SOFTWARE\\Policies\\Microsoft\\Windows\\System", "PublishUserActivities", 0, null, 1)
                .dword(HKLM, "SOFTWARE\\Policies\\Microsoft\\Windows\\System", "UploadUserActivities", 0, null, 1).build());
        l.add(Tweak.of("bing-off", Section.SECURITY, "Поиск в Пуске без интернета",
                        "Поиск в меню Пуск ищет только на компьютере и не отправляет запросы в Bing.")
                .dword(HKCU, SEARCH, "BingSearchEnabled", 0, 1, 1)
                .dword(HKCU, "Software\\Policies\\Microsoft\\Windows\\Explorer", "DisableSearchBoxSuggestions", 1, null, 0)
                .after(Effect.EXPLORER).build());

        // ---------------------------------------------------------------- customization
        l.add(Tweak.of("dark-theme", Section.CUSTOM, "Тёмная тема",
                        "Тёмные окна, меню и панель задач.")
                .dword(HKCU, PERSONALIZE, "AppsUseLightTheme", 0, 1, 1)
                .dword(HKCU, PERSONALIZE, "SystemUsesLightTheme", 0, 1, 1).group("Оформление").build());
        l.add(Tweak.of("transparency-off", Section.CUSTOM, "Без прозрачности",
                        "Панель задач и меню без эффекта стекла — немного легче для слабых видеокарт.")
                .dword(HKCU, PERSONALIZE, "EnableTransparency", 0, 1, 1).group("Оформление").build());
        l.add(Tweak.of("lock-blur-off", Section.CUSTOM, "Выключить размытие на экране блокировки",
                        "Фон остаётся чётким, когда вы вводите PIN или пароль.")
                .dword(HKLM, "SOFTWARE\\Policies\\Microsoft\\Windows\\System", "DisableAcrylicBackgroundOnLogon", 1, null, 0).group("Оформление").build());
        l.add(Tweak.of("selection-gray", Section.CUSTOM, "Другой цвет выделения: тёмно-серый",
                        "Рамка, которой вы обводите файлы на рабочем столе и в Проводнике, и выделенный текст в старых программах становятся серыми вместо обычных синих.")
                .string(HKCU, "Control Panel\\Colors", "Hilight", "90 88 85", "0 120 215", "0 120 215")
                .string(HKCU, "Control Panel\\Colors", "HotTrackingColor", "90 88 85", "0 102 204", "0 102 204")
                .after(Effect.RELOGIN).group("Оформление").build());
        l.add(Tweak.of("small-caption", Section.CUSTOM, "Маленькие кнопки окон",
                        "Заголовок окна и кнопки «Свернуть», «Развернуть», «Закрыть» становятся ниже. Программы, которые рисуют заголовок сами "
                                + "(браузеры, Проводник Windows 11), не меняются.")
                .string(HKCU, "Control Panel\\Desktop\\WindowMetrics", "CaptionHeight", "-270", "-330", "-330")
                .string(HKCU, "Control Panel\\Desktop\\WindowMetrics", "CaptionWidth", "-270", "-330", "-330")
                .after(Effect.RELOGIN).group("Окна программ").build());
        l.add(Tweak.of("window-shadow-off", Section.CUSTOM, "Убрать тени у окон программ",
                        "Окна больше не отбрасывают тень. То же, что «Отображение теней, отбрасываемых окнами» в параметрах быстродействия.")
                .value(RegValue.bit(HKCU, "Control Panel\\Desktop", "UserPreferencesMask", 2, 0x04, false,
                        new byte[]{(byte) 0x9E, 0x1E, 0x07, (byte) 0x80, 0x12, 0, 0, 0}))
                .after(Effect.RELOGIN).group("Окна программ").build());
        l.add(Tweak.of("taskbar-left", Section.CUSTOM, "Кнопка Пуск слева",
                        "Значки панели задач по левому краю, как в Windows 10.")
                .dword(HKCU, ADV, "TaskbarAl", 0, 1, 1).win11().group("Панель задач").build());
        l.add(Tweak.of("search-hide", Section.CUSTOM, "Убрать поиск с панели задач",
                        "Поиск остаётся в меню Пуск: нажмите Win и начните печатать.")
                .dword(HKCU, SEARCH, "SearchboxTaskbarMode", 0, 1, 1).group("Панель задач").build());
        l.add(Tweak.of("taskview-hide", Section.CUSTOM, "Убрать «Представление задач»",
                        "Кнопка рабочих столов с панели задач. Win+Tab продолжает работать.")
                .dword(HKCU, ADV, "ShowTaskViewButton", 0, 1, 1).group("Панель задач").build());
        l.add(Tweak.of("widgets-off", Section.CUSTOM, "Без виджетов",
                        "Убирает кнопку виджетов с новостями и погодой с панели задач.")
                .dword(HKLM, "SOFTWARE\\Policies\\Microsoft\\Dsh", "AllowNewsAndInterests", 0, null, 1)
                .after(Effect.EXPLORER).win11().group("Панель задач").build());
        l.add(Tweak.of("clock-seconds", Section.CUSTOM, "Секунды на часах",
                        "Часы на панели задач показывают секунды.")
                .dword(HKCU, ADV, "ShowSecondsInSystemClock", 1, 0, 0).after(Effect.EXPLORER).win11().group("Панель задач").build());
        l.add(Tweak.of("this-pc-icon", Section.CUSTOM, "«Этот компьютер» на рабочем столе",
                        "Значок с дисками на рабочем столе.")
                .dword(HKCU, "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\HideDesktopIcons\\NewStartPanel",
                        "{20D04FE0-3AEA-1069-A2D8-08002B30309D}", 0, 1, 1)
                .after(Effect.EXPLORER).group("Рабочий стол").build());

        // ---------------------------------------------------------------- NVIDIA
        l.add(Tweak.of("nvidia-telemetry-off", Section.NVIDIA, "Не отправлять NVIDIA данные об использовании",
                        "Панель управления NVIDIA перестаёт отправлять статистику использования.")
                .dword(HKLM, "SOFTWARE\\NVIDIA Corporation\\NvControlPanel2\\Client", "OptInOrOutPreference", 0, 1, 1).build());

        // ---------------------------------------------------------------- power
        l.add(Tweak.of("fast-startup-off", Section.POWER, "Выключить «Быстрый запуск»",
                        "Windows при выключении действительно выключается, а не засыпает наполовину. Помогает, когда после "
                                + "обновлений или драйверов что-то работает странно и с двумя системами на одном ПК. Включение — на пару секунд дольше.")
                .dword(HKLM, "SYSTEM\\CurrentControlSet\\Control\\Session Manager\\Power", "HiberbootEnabled", 0, 1, 1).build());
        l.add(Tweak.of("throttling-off", Section.POWER, "Без «Регулирования мощности» фоновых программ",
                        "Windows не притормаживает программы в фоне (запись видео, рендер, загрузки). На ноутбуке "
                                + "от батареи он проработает чуть меньше.")
                .dword(HKLM, "SYSTEM\\CurrentControlSet\\Control\\Power\\PowerThrottling", "PowerThrottlingOff", 1, null, 0)
                .after(Effect.REBOOT).build());

        // ---------------------------------------------------------------- background
        l.add(Tweak.of("bg-apps-off", Section.BACKGROUND, "Запретить приложениям из Store работать в фоне",
                        "Почта, Погода, Xbox и другие приложения из Store не работают, когда закрыты. Их уведомления "
                                + "тоже перестанут приходить, пока приложение не открыто.")
                .dword(HKCU, "Software\\Microsoft\\Windows\\CurrentVersion\\BackgroundAccessApplications", "GlobalUserDisabled", 1, 0, 0)
                .build());
        l.add(Tweak.of("edge-bg-off", Section.BACKGROUND, "Edge не работает после закрытия",
                        "Microsoft Edge не остаётся в фоне и не запускается заранее вместе с Windows.")
                .dword(HKLM, "SOFTWARE\\Policies\\Microsoft\\Edge", "BackgroundModeEnabled", 0, null, 1)
                .dword(HKLM, "SOFTWARE\\Policies\\Microsoft\\Edge", "StartupBoostEnabled", 0, null, 1).build());
        l.add(Tweak.of("do-p2p-off", Section.BACKGROUND, "Не раздавать обновления другим компьютерам",
                        "Windows скачивает обновления только с серверов Microsoft и не отдаёт их чужим ПК через ваш интернет.")
                .dword(HKLM, "SOFTWARE\\Policies\\Microsoft\\Windows\\DeliveryOptimization", "DODownloadMode", 0, null, 1).build());

        // ---------------------------------------------------------------- devices
        l.add(Tweak.of("wu-drivers-off", Section.DEVICES, "Не ставить драйверы через Windows Update",
                        "Помогает, когда Windows сама меняет ваш драйвер видеокарты или звука на старый. Тогда обновляйте "
                                + "драйверы с сайта производителя сами.")
                .dword(HKLM, "SOFTWARE\\Policies\\Microsoft\\Windows\\WindowsUpdate", "ExcludeWUDriversInQualityUpdate", 1, null, 0)
                .build());
        l.add(Tweak.of("device-meta-off", Section.DEVICES, "Не скачивать приложения производителей устройств",
                        "Windows не ставит сама фирменные программы и значки к подключённым устройствам.")
                .dword(HKLM, "SOFTWARE\\Policies\\Microsoft\\Windows\\Device Metadata", "PreventDeviceMetadataFromNetwork", 1, null, 0)
                .build());

        // ---------------------------------------------------------------- audio
        l.add(Tweak.of("ducking-off", Section.AUDIO, "Не приглушать звук при звонках",
                        "Windows больше не убавляет музыку и игру на 80%, когда кто-то звонит в Discord, Teams или Skype.")
                .dword(HKCU, "Software\\Microsoft\\Multimedia\\Audio", "UserDuckingPreference", 3, null, 1).build());
        return List.copyOf(l);
    }

}
