package com.winx.tools.network.logic;

import static com.winx.core.L.tr;

/** Turns numbers into plain ratings per use (SRS FR-N06). All thresholds live here. */
public final class QualityRules {

    public enum Rating {
        EXCELLENT(tr("ОТЛИЧНО")), GOOD(tr("ХОРОШО")), BAD(tr("ПЛОХО"));

        private final String label;

        Rating(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum Use {
        GAMES(tr("Игры онлайн")), CALLS(tr("Видеозвонки")), STREAMING_4K(tr("Стриминг 4K")), STREAM_UPLOAD(tr("Стрим (отдача)"));

        private final String label;

        Use(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private QualityRules() {}

    /** The limits from the SRS: whether the numbers are enough for this use. */
    public static Rating rate(Use use, double down, double up, double ping, double jitter, double loss) {
        return switch (use) {
            case GAMES -> ping < 30 && jitter < 5 && loss == 0 ? Rating.EXCELLENT
                    : ping < 70 && jitter < 15 && loss < 1 ? Rating.GOOD : Rating.BAD;
            case CALLS -> down >= 10 && up >= 5 && jitter < 10 ? Rating.EXCELLENT
                    : down >= 3 && up >= 1.5 && jitter < 30 ? Rating.GOOD : Rating.BAD;
            case STREAMING_4K -> down >= 50 ? Rating.EXCELLENT : down >= 25 ? Rating.GOOD : Rating.BAD;
            case STREAM_UPLOAD -> up >= 20 ? Rating.EXCELLENT : up >= 8 ? Rating.GOOD : Rating.BAD;
        };
    }

    /**
     * Bufferbloat grade (FR-N10): how much the ping grows while the line is busy downloading.
     * A: under 30 ms, B: under 60, C: under 200, D: under 400, F: more.
     */
    public static String bufferbloat(double idlePing, double loadedPing) {
        double extra = Math.max(0, loadedPing - idlePing);
        if (extra < 30) return "A";
        if (extra < 60) return "B";
        if (extra < 200) return "C";
        if (extra < 400) return "D";
        return "F";
    }

    /** One line per grade for the result screen. */
    public static String bufferbloatText(String grade) {
        return switch (grade) {
            case "A" -> tr("под нагрузкой пинг почти не растёт");
            case "B" -> tr("под нагрузкой пинг немного растёт");
            case "C" -> tr("загрузки заметно мешают играм и звонкам");
            case "D" -> tr("во время загрузок игры и звонки тормозят");
            default -> tr("загрузки сильно перегружают канал");
        };
    }
}
