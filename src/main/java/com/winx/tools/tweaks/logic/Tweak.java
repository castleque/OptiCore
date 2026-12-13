package com.winx.tools.tweaks.logic;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static com.winx.core.L.tr;

/**
 * One switch in «Оптимизации» that changes registry values. "On" means the change OptiCore offers
 * (e.g. "показывать расширения файлов"), "off" the way it was.
 *
 * @param minBuild Windows build it needs (22000 = Windows 11), 0 = any
 * @param group    caption it stands under in its section; null = none
 */
public record Tweak(String id, Section section, String title, String about, List<RegValue> values,
                    Set<Effect> effects, int minBuild, String group) {

    /** What it takes for the change to show. */
    public enum Effect {
        REBOOT(tr("после перезагрузки")),
        RELOGIN(tr("после выхода из Windows и входа")),
        EXPLORER(tr("после перезапуска Проводника"));

        private final String label;

        Effect(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum State { ON, OFF, PARTIAL }

    public boolean admin() {
        return values.stream().anyMatch(RegValue::admin);
    }

    public boolean supported(int build) {
        return build == 0 || build >= minBuild;
    }

    public static Builder of(String id, Section s, String title, String about) {
        return new Builder(id, s, title, about);
    }

    public static final class Builder {
        private final String id;
        private final Section section;
        private final String title;
        private final String about;
        private final List<RegValue> values = new java.util.ArrayList<>();
        private final Set<Effect> effects = EnumSet.noneOf(Effect.class);
        private int minBuild;
        private String group;

        /** Builds a switch step by step, so that the catalog reads like a list. */
        Builder(String id, Section section, String title, String about) {
            this.id = id;
            this.section = section;
            this.title = title;
            this.about = about;
        }

        public Builder dword(Registry.Hive h, String key, String name, int on, Integer off, Integer whenMissing) {
            values.add(RegValue.dword(h, key, name, on, off, whenMissing));
            return this;
        }

        public Builder string(Registry.Hive h, String key, String name, String on, String off, String whenMissing) {
            values.add(RegValue.string(h, key, name, on, off, whenMissing));
            return this;
        }

        public Builder value(RegValue v) {
            values.add(v);
            return this;
        }

        public Builder after(Effect e) {
            effects.add(e);
            return this;
        }

        public Builder win11() {
            minBuild = 22000;
            return this;
        }

        /** Needs this Windows build or later. */
        public Builder since(int build) {
            minBuild = build;
            return this;
        }

        public Builder group(String caption) {
            group = caption;
            return this;
        }

        public Tweak build() {
            return new Tweak(id, section, title, about, List.copyOf(values), Set.copyOf(effects), minBuild, group);
        }
    }
}
