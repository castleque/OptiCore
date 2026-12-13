package com.winx.tools.benchmark.logic;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.winx.core.AppLog;
import com.winx.core.DeviceType;
import com.winx.core.Os;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.winx.core.L.tr;

/**
 * What is inside the PC, as Windows reports it without administrator rights: memory modules and
 * slots, physical disks with their type and health, graphics cards, CPU.
 *
 * @param slots            memory slots according to the BIOS; 0 when unknown (often not exact)
 * @param ramTotalBytes    installed memory
 * @param ramUsedPct       in use right now
 * @param systemDiskFreePct free space on the Windows drive; -1 when unknown
 * @param device           laptop, desktop… by the case type in the BIOS, then the platform role, then the battery
 * @param model            maker and model, "" when the BIOS has none
 */
public record HardwareReport(String cpu, int cores, int threads, List<Module> modules, int slots, long ramTotalBytes,
                             double ramUsedPct, List<Disk> disks, List<String> gpus, double systemDiskFreePct,
                             DeviceType device, String model) {

    /** Laptop or tablet. */
    public boolean laptop() {
        return device.portable();
    }

    /**
     * @param speedMhz      the speed the module is rated for
     * @param configuredMhz the speed it runs at now; 0 when unknown
     */
    public record Module(String slot, long bytes, int speedMhz, int configuredMhz, String type, String maker) {}

    /**
     * @param media   "SSD", "HDD" or "" when unknown
     * @param bus     "NVMe", "SATA", "USB", …
     * @param health  "Healthy", "Warning", "Unhealthy" or ""
     * @param system  Windows is on it
     */
    public record Disk(String name, String media, String bus, String health, long bytes, boolean system) {

        /** "NVMe SSD", "SATA SSD", "HDD", "USB". */
        public String kind() {
            if (bus.equals("USB")) return "USB";
            if (media.equals("HDD")) return "HDD";
            if (media.equals("SSD")) return (bus.equals("NVMe") ? "NVMe " : bus.equals("SATA") ? "SATA " : "") + "SSD";
            return bus.isEmpty() ? tr("диск") : bus;
        }
    }

    /** About one PowerShell call (1–2 s) plus OSHI. Parts that fail are left empty. */
    public static HardwareReport read() {
        String json = Os.LINUX ? null : powershell(QUERY);
        oshi.hardware.HardwareAbstractionLayer hw = new oshi.SystemInfo().getHardware();
        var cpu = hw.getProcessor();
        List<String> gpus = new ArrayList<>();
        try {
            for (var g : hw.getGraphicsCards()) gpus.add(g.getName());
        } catch (RuntimeException e) {
            AppLog.warn("Graphics cards unknown: " + e.getMessage());
        }
        long total = hw.getMemory().getTotal();
        double used = total == 0 ? 0 : 100.0 * (total - hw.getMemory().getAvailable()) / total;
        double free = -1;
        try {
            java.nio.file.FileStore fs = java.nio.file.Files.getFileStore(java.nio.file.Path.of(Os.systemRoot()));
            free = 100.0 * fs.getUsableSpace() / fs.getTotalSpace();
        } catch (Exception e) {
            AppLog.warn("System drive space unknown: " + e.getMessage());
        }
        HardwareReport base = parse(json == null ? "{}" : json);
        DeviceType device = base.device();
        if (device == DeviceType.UNKNOWN) device = DeviceType.detectFast();
        String model = base.model();
        if (model.isEmpty()) {
            try {
                model = DeviceType.model(hw.getComputerSystem().getManufacturer(), hw.getComputerSystem().getModel());
            } catch (RuntimeException e) {
                model = "";
            }
        }
        return new HardwareReport(cpu.getProcessorIdentifier().getName().strip(), cpu.getPhysicalProcessorCount(),
                cpu.getLogicalProcessorCount(), base.modules(), base.slots(), total, used, Os.LINUX ? linuxDisks() : base.disks(), List.copyOf(gpus),
                free, device, model);
    }

    private static List<Disk> linuxDisks() {
        String json = Os.output(10, "lsblk", "-J", "-b", "-o", "NAME,MODEL,SIZE,ROTA,TRAN,TYPE,MOUNTPOINT");
        return json == null ? List.of() : parseLsblk(json);
    }

    /** Whole disks from {@code lsblk -J}; the system one has "/" somewhere below it. */
    static List<Disk> parseLsblk(String json) {
        List<Disk> out = new ArrayList<>();
        try {
            for (JsonElement e : array(JsonParser.parseString(json).getAsJsonObject().get("blockdevices"))) {
                JsonObject d = e.getAsJsonObject();
                if (!str(d, "type").equals("disk") || str(d, "name").startsWith("zram") || num(d, "size") == 0) continue;
                String bus = switch (str(d, "tran")) {
                    case "nvme" -> "NVMe";
                    case "sata", "ata" -> "SATA";
                    case "usb" -> "USB";
                    default -> "";
                };
                boolean turns = str(d, "rota").equals("true") || str(d, "rota").equals("1");
                String model = str(d, "model").strip();
                // a virtual disk says it turns, so without a model the kind is not known
                out.add(new Disk(model.isEmpty() ? str(d, "name") : model, model.isEmpty() ? "" : turns ? "HDD" : "SSD", bus, "", num(d, "size"), hasRoot(d)));
            }
        } catch (RuntimeException e) {
            AppLog.warn("Disks unreadable: " + e.getMessage());
        }
        return List.copyOf(out);
    }

    private static boolean hasRoot(JsonObject d) {
        if (str(d, "mountpoint").equals("/")) return true;
        for (JsonElement c : array(d.get("children"))) if (hasRoot(c.getAsJsonObject())) return true;
        return false;
    }

    static final String QUERY = "[Console]::OutputEncoding=[Text.Encoding]::UTF8;"
            + "$sys=$null; try { $sys=(Get-Partition -DriveLetter $env:SystemDrive.Substring(0,1) -ErrorAction Stop | Get-Disk).Number } catch {};"
            + "$m=@(Get-CimInstance Win32_PhysicalMemory | Select-Object BankLabel,DeviceLocator,Capacity,Speed,ConfiguredClockSpeed,SMBIOSMemoryType,Manufacturer);"
            + "$a=@(Get-CimInstance Win32_PhysicalMemoryArray | Select-Object MemoryDevices);"
            + "$d=@(); try { $d=@(Get-PhysicalDisk -ErrorAction Stop | Select-Object DeviceId,FriendlyName,"
            + "@{n='Media';e={[string]$_.MediaType}},@{n='Bus';e={[string]$_.BusType}},@{n='Health';e={[string]$_.HealthStatus}},Size) } catch {};"
            + "$e=@(Get-CimInstance Win32_SystemEnclosure | ForEach-Object { $_.ChassisTypes });"
            + "$c=Get-CimInstance Win32_ComputerSystem | Select-Object Manufacturer,Model,PCSystemType;"
            + "$b=@(Get-CimInstance Win32_Battery).Count;"
            + "@{memory=$m; arrays=$a; disks=$d; system=$sys; chassis=$e; computer=$c; batteries=$b} | ConvertTo-Json -Depth 4 -Compress";

    /** Parses the JSON of {@link #QUERY}; CPU, RAM total and GPUs are filled by {@link #read}. */
    static HardwareReport parse(String json) {
        List<Module> modules = new ArrayList<>();
        List<Disk> disks = new ArrayList<>();
        int slots = 0;
        DeviceType device = DeviceType.UNKNOWN;
        String model = "";
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            for (JsonElement e : array(o.get("memory"))) {
                JsonObject m = e.getAsJsonObject();
                String slot = (str(m, "BankLabel") + " " + str(m, "DeviceLocator")).strip();
                modules.add(new Module(slot, num(m, "Capacity"), (int) num(m, "Speed"), (int) num(m, "ConfiguredClockSpeed"),
                        memoryType((int) num(m, "SMBIOSMemoryType")), str(m, "Manufacturer").strip()));
            }
            for (JsonElement e : array(o.get("arrays"))) slots += (int) num(e.getAsJsonObject(), "MemoryDevices");
            String system = o.has("system") && !o.get("system").isJsonNull() ? o.get("system").getAsString() : null;
            for (JsonElement e : array(o.get("disks"))) {
                JsonObject d = e.getAsJsonObject();
                String id = str(d, "DeviceId");
                disks.add(new Disk(str(d, "FriendlyName").strip(), media(str(d, "Media")), bus(str(d, "Bus")), str(d, "Health"),
                        num(d, "Size"), system != null && system.equals(id)));
            }
            JsonArray ch = array(o.get("chassis"));
            int[] chassis = new int[ch.size()];
            for (int i = 0; i < chassis.length; i++) {
                try {
                    chassis[i] = ch.get(i).getAsInt();
                } catch (RuntimeException ignored) {
                    // not a number
                }
            }
            int role = 0;
            if (o.has("computer") && o.get("computer").isJsonObject()) {
                JsonObject c = o.getAsJsonObject("computer");
                role = (int) num(c, "PCSystemType");
                model = DeviceType.model(str(c, "Manufacturer"), str(c, "Model"));
            }
            long batteries = o.has("batteries") && !o.get("batteries").isJsonNull() ? o.get("batteries").getAsLong() : 0;
            device = DeviceType.decide(chassis, role, batteries > 0);
        } catch (RuntimeException e) {
            AppLog.warn("Hardware info unreadable: " + e.getMessage());
        }
        return new HardwareReport("", 0, 0, List.copyOf(modules), slots, 0, 0, List.copyOf(disks), List.of(), -1, device, model);
    }

    /** Memory installed in exactly one module: the CPU reads it through one channel. */
    public boolean singleChannel() {
        return modules.size() == 1;
    }

    public Disk systemDisk() {
        return disks.stream().filter(Disk::system).findFirst().orElse(null);
    }

    /** Number of the memory type in the SMBIOS tables → its name. */
    static String memoryType(int smbios) {
        return switch (smbios) {
            case 20 -> "DDR";
            case 21 -> "DDR2";
            case 24 -> "DDR3";
            case 26 -> "DDR4";
            case 27 -> "LPDDR";
            case 28 -> "LPDDR2";
            case 29 -> "LPDDR3";
            case 30 -> "LPDDR4";
            case 34 -> "DDR5";
            case 35 -> "LPDDR5";
            default -> "";
        };
    }

    /** MediaType as text ("SSD", "HDD", "Unspecified") or as its number (3 = HDD, 4 = SSD). */
    static String media(String s) {
        return switch (s) {
            case "SSD", "4" -> "SSD";
            case "HDD", "3" -> "HDD";
            default -> "";
        };
    }

    /** PowerShell gives the bus as a name or as a number, depending on the version of Windows. */
    static String bus(String s) {
        return switch (s) {
            case "NVMe", "17" -> "NVMe";
            case "SATA", "11" -> "SATA";
            case "USB", "7" -> "USB";
            case "RAID", "8" -> "RAID";
            case "SAS", "10" -> "SAS";
            case "SD", "12" -> "SD";
            case "", "Unknown", "0" -> "";
            default -> s;
        };
    }

    private static JsonArray array(JsonElement e) {
        if (e == null || e.isJsonNull()) return new JsonArray();
        if (e.isJsonArray()) return e.getAsJsonArray();
        JsonArray a = new JsonArray();
        a.add(e);
        return a;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static long num(JsonObject o, String k) {
        try {
            return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Runs a PowerShell command and returns its text, or null when it did not answer in time. */
    private static String powershell(String command) {
        try {
            Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                    "-Command", command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            byte[] out;
            try (InputStream in = p.getInputStream()) {
                out = in.readAllBytes();
            }
            if (!p.waitFor(20, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            String s = new String(out, StandardCharsets.UTF_8).strip();
            if (s.startsWith("\uFEFF")) s = s.substring(1);
            return s.isEmpty() ? null : s;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            AppLog.warn("Hardware query failed: " + e.getMessage());
            return null;
        }
    }

    static final Gson GSON = new Gson();
}
