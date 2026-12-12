package com.winx.tools.tweaks.logic;

import com.winx.core.AppLog;
import oshi.SystemInfo;
import oshi.hardware.PowerSource;

/**
 * Wear of the laptop battery: what it holds now against what it held new.
 *
 * @param design   capacity when new
 * @param full     capacity when charged to 100% today, same unit
 * @param wattHour true when the numbers are mWh
 * @param cycles   charge cycles; 0 = the laptop does not say
 */
public record Battery(long design, long full, boolean wattHour, int cycles) {

    /** Below this a replacement is worth a thought. */
    public static final int WORN_PCT = 70;

    public int percent() {
        return (int) Math.min(100, Math.round(100.0 * full / design));
    }

    public boolean worn() {
        return percent() < WORN_PCT;
    }

    /** "новая держала 80 Wh, сейчас 63 Wh"; empty when the laptop does not give watt-hours. */
    public String capacity() {
        return wattHour ? "новая держала " + Math.round(design / 1000.0) + " Wh, сейчас " + Math.round(full / 1000.0) + " Wh" : "";
    }

    /** null when there is no battery or it does not tell its capacity. */
    public static Battery read() {
        try {
            long design = 0;
            long full = 0;
            int cycles = 0;
            boolean wh = true;
            for (PowerSource p : new SystemInfo().getHardware().getPowerSources()) {
                if (p.getCapacityUnits() == PowerSource.CapacityUnits.RELATIVE) continue;
                if (p.getDesignCapacity() <= 1 || p.getMaxCapacity() <= 1) continue;
                design += p.getDesignCapacity();
                full += p.getMaxCapacity();
                cycles = Math.max(cycles, p.getCycleCount());
                wh &= p.getCapacityUnits() == PowerSource.CapacityUnits.MWH;
            }
            return design > 0 ? new Battery(design, full, wh, cycles) : null;
        } catch (RuntimeException | LinkageError e) {
            AppLog.warn("Battery unknown: " + e.getMessage());
            return null;
        }
    }
}
