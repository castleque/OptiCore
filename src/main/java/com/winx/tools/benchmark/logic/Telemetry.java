package com.winx.tools.benchmark.logic;

import com.winx.core.AppLog;
import oshi.hardware.CentralProcessor;
import oshi.hardware.Sensors;

/** CPU load, clock and temperature, read once a second during the stress test. */
public final class Telemetry {

    /** @param tempC null when Windows does not tell it (common without administrator rights) */
    public record Reading(double loadPct, double freqMhz, Double tempC) {}

    private final CentralProcessor cpu;
    private final Sensors sensors;
    private long[] ticks;

    public Telemetry() {
        oshi.SystemInfo si = new oshi.SystemInfo();
        cpu = si.getHardware().getProcessor();
        sensors = si.getHardware().getSensors();
        ticks = cpu.getSystemCpuLoadTicks();
    }

    /** Load, average frequency and temperature right now. Each of them may be missing on some computers. */
    public Reading read() {
        double load = 0;
        double freq = 0;
        Double temp = null;
        try {
            load = cpu.getSystemCpuLoadBetweenTicks(ticks) * 100;
            ticks = cpu.getSystemCpuLoadTicks();
            long[] f = cpu.getCurrentFreq();
            long sum = 0;
            int n = 0;
            for (long v : f) {
                if (v > 0) {
                    sum += v;
                    n++;
                }
            }
            freq = n == 0 ? 0 : sum / (double) n / 1e6;
            double t = sensors.getCpuTemperature();
            if (t > 1 && t < 130) temp = t;
        } catch (RuntimeException e) {
            AppLog.warn("Telemetry: " + e.getMessage());
        }
        return new Reading(load, freq, temp);
    }
}
