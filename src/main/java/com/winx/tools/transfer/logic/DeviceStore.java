package com.winx.tools.transfer.logic;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import com.sun.jna.platform.win32.Crypt32Util;
import com.winx.core.AppLog;
import com.winx.tools.transfer.proto.Device;
import com.winx.tools.transfer.proto.Hub;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** Paired phones. The file is locked by Windows: only this account can read the secrets in it. */
public final class DeviceStore implements Hub.Store {

    private static final Gson GSON = new Gson();

    private final Path file;

    public DeviceStore(Path dir) {
        this.file = dir.resolve("phones.dat");
    }

    /** Reads the paired phones. The file is encrypted by Windows for this user, because it holds the secrets. */
    @Override
    public List<Device> load() {
        if (!Files.exists(file)) return List.of();
        try {
            List<Device> d = GSON.fromJson(new String(Crypt32Util.cryptUnprotectData(Files.readAllBytes(file)), StandardCharsets.UTF_8),
                    new TypeToken<List<Device>>() { }.getType());
            return d == null ? List.of() : d;
        } catch (IOException | JsonParseException | com.sun.jna.platform.win32.Win32Exception e) {
            AppLog.warn("Paired phones are not readable: " + e.getMessage());
            return List.of();
        }
    }

    /** Saves the paired phones encrypted. A temporary file keeps the old list safe until the end. */
    @Override
    public void save(List<Device> devices) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("phones.tmp");
            Files.write(tmp, Crypt32Util.cryptProtectData(GSON.toJson(devices).getBytes(StandardCharsets.UTF_8)));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | com.sun.jna.platform.win32.Win32Exception e) {
            AppLog.error("Paired phones are not saved", e);
        }
    }
}
