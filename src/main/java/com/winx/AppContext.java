package com.winx;

import com.winx.core.ActionLog;
import com.winx.core.AppPaths;
import com.winx.core.Settings;
import com.winx.core.SettingsStore;
import com.winx.core.SystemInfo;
import com.winx.core.TaskRunner;

import java.util.concurrent.CompletableFuture;

/** Shared services handed to every tool and screen. */
public record AppContext(
        AppPaths paths,
        Settings settings,
        SettingsStore settingsStore,
        TaskRunner taskRunner,
        ActionLog actionLog,
        CompletableFuture<SystemInfo> systemInfo,
        CompletableFuture<SystemInfo.Snapshot> systemSnapshot,
        boolean admin) {

    public void saveSettings() {
        settingsStore.save(settings);
    }
}
