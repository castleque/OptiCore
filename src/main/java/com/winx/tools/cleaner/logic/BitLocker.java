package com.winx.tools.cleaner.logic;

import com.winx.tools.tweaks.logic.Shell;

import java.util.List;

import static com.winx.core.L.tr;

/**
 * BitLocker on the system drive. Its state is read without administrator rights from what Explorer shows;
 * turning it off decrypts the drive in the background, which goes on after a restart too.
 */
public final class BitLocker {

    public enum State {
        ON(tr("включён")),
        ENCRYPTING(tr("включается — диск шифруется")),
        DECRYPTING(tr("выключается — диск расшифровывается")),
        SUSPENDED(tr("приостановлен, диск зашифрован")),
        WAITING(tr("включён: диск зашифрован, но ключ ещё не сохранён")),
        OFF(tr("выключен")),
        NONE(tr("недоступен на этом компьютере"));

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** The drive is or is being encrypted, so there is something to turn off. */
        public boolean canTurnOff() {
            return this == ON || this == ENCRYPTING || this == SUSPENDED || this == WAITING;
        }
    }

    private BitLocker() {}

    /** The drive Windows is on, e.g. "C:". */
    public static String drive() {
        String d = System.getenv().getOrDefault("SystemDrive", "C:");
        return d.matches("[A-Za-z]:") ? d.toUpperCase() : "C:";
    }

    /** Null when Windows did not say. */
    public static State state() {
        String out = Shell.powershell("(New-Object -ComObject Shell.Application).NameSpace('" + drive() + "').Self.ExtendedProperty('System.Volume.BitLockerProtection')", 20);
        return parse(out);
    }

    /** The number of System.Volume.BitLockerProtection. */
    static State parse(String out) {
        if (out == null) return null;
        return switch (out.strip()) {
            case "1", "6" -> State.ON;
            case "3" -> State.ENCRYPTING;
            case "4" -> State.DECRYPTING;
            case "5" -> State.SUSPENDED;
            case "8" -> State.WAITING;
            case "2" -> State.OFF;
            case "0", "" -> State.NONE;
            default -> null;
        };
    }

    /** Starts the decryption and keeps Windows from turning device encryption on again by itself. */
    public static List<String> offCommands() {
        return List.of("manage-bde -off " + drive(),
                "reg add \"HKLM\\SYSTEM\\CurrentControlSet\\Control\\BitLocker\" /v PreventDeviceEncryption /t REG_DWORD /d 1 /f");
    }
}
