package com.winx.core;

import oshi.hardware.CentralProcessor;
import oshi.hardware.GlobalMemory;
import oshi.hardware.HardwareAbstractionLayer;

import java.io.IOException;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.file.FileStore;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * System facts through OSHI. {@link #snapshot()} is read once (it is slow-ish, call it
 * off the UI thread); {@link #live()} is cheap and feeds the status bar.
 */
public final class SystemInfo {

    public record Disk(String root, String label, long totalBytes, long freeBytes) {}

    /**
     * @param device laptop, desktop… from the firmware platform role and the battery
     * @param model  maker and model from the BIOS, "" when it has none
     */
    public record Snapshot(String os, String cpuName, int physicalCores, int logicalThreads,
                           long ramTotalBytes, List<Disk> disks, DeviceType device, String model) {

        public Snapshot(String os, String cpuName, int physicalCores, int logicalThreads, long ramTotalBytes, List<Disk> disks) {
            this(os, cpuName, physicalCores, logicalThreads, ramTotalBytes, disks, DeviceType.UNKNOWN, "");
        }

        /** "Ноутбук · Firebat Huan 16B Air". */
        public String deviceLabel() {
            return DeviceType.describe(device, "", model);
        }


        /** The system drive (usually C:\), or the first one found. */
        public Disk systemDisk() {
            String sysDrive = System.getenv().getOrDefault("SystemDrive", "C:") + "\\";
            return disks.stream().filter(d -> d.root().equalsIgnoreCase(sysDrive)).findFirst()
                    .orElse(disks.isEmpty() ? null : disks.get(0));
        }
    }

    public record Live(double cpuLoad, long ramUsedBytes, long ramTotalBytes, boolean networkUp) {}

    private final HardwareAbstractionLayer hal;
    private final oshi.software.os.OperatingSystem os;
    private long[] prevTicks;

    public SystemInfo() {
        oshi.SystemInfo si = new oshi.SystemInfo();
        this.hal = si.getHardware();
        this.os = si.getOperatingSystem();
        this.prevTicks = hal.getProcessor().getSystemCpuLoadTicks();
    }

    /** Slow facts about the computer, collected once at the start. */
    public Snapshot snapshot() {
        CentralProcessor cpu = hal.getProcessor();
        return new Snapshot(
                os.toString(),
                cpu.getProcessorIdentifier().getName().trim(),
                cpu.getPhysicalProcessorCount(),
                cpu.getLogicalProcessorCount(),
                hal.getMemory().getTotal(),
                disks(),
                DeviceType.detectFast(),
                model());
    }

    private String model() {
        try {
            var cs = hal.getComputerSystem();
            return DeviceType.model(cs.getManufacturer(), cs.getModel());
        } catch (RuntimeException | LinkageError e) {
            return "";
        }
    }

    /** CPU load since the previous call, RAM usage and whether any network adapter is up. */
    public synchronized Live live() {
        CentralProcessor cpu = hal.getProcessor();
        double load = cpu.getSystemCpuLoadBetweenTicks(prevTicks);
        prevTicks = cpu.getSystemCpuLoadTicks();
        GlobalMemory mem = hal.getMemory();
        return new Live(load, mem.getTotal() - mem.getAvailable(), mem.getTotal(), networkUp());
    }

    private static List<Disk> disks() {
        List<Disk> result = new ArrayList<>();
        for (Path root : FileSystems.getDefault().getRootDirectories()) {
            try {
                if (!Files.isReadable(root)) continue;
                FileStore store = Files.getFileStore(root);
                if (store.getTotalSpace() <= 0) continue;
                result.add(new Disk(root.toString(), store.name(), store.getTotalSpace(), store.getUsableSpace()));
            } catch (IOException ignored) {
                // empty card reader, disconnected network drive, etc.
            }
        }
        return result;
    }

    /** Local check only: no traffic is sent. */
    private static boolean networkUp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (ni.isUp() && !ni.isLoopback() && !ni.isVirtual()
                        && ni.getInterfaceAddresses().stream().anyMatch(a -> !a.getAddress().isLinkLocalAddress())) {
                    return true;
                }
            }
        } catch (SocketException ignored) {
            // treat as down
        }
        return false;
    }
}
