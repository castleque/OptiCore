package com.castleque.opticore;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.PowerManager;

import com.winx.tools.transfer.proto.Device;
import com.winx.tools.transfer.proto.Hub;
import com.winx.tools.transfer.proto.PhoneServer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Keeps the connection while the screen is off or another app is open. */
public final class TransferService extends Service {

    static final String STOP = "com.castleque.opticore.STOP";
    private static final String CHANNEL = "connection";
    private static final String CHANNEL_FILES = "files";
    private static final int NOTE = 1;
    private static final int NOTE_FILES = 2;

    private static boolean running;

    private Core core;
    private PhoneServer server;
    private WifiManager.MulticastLock found;
    private WifiManager.WifiLock wifi;
    private PowerManager.WakeLock awake;
    private String shown = "";
    private int told;

    /** @param files files to send; null = only be connected */
    static void start(Context c, ClipData files) {
        Intent i = new Intent(c, TransferService.class);
        if (files != null) {
            i.setClipData(files);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); // lives as long as the service
        }
        c.startForegroundService(i);
    }

    static boolean running() {
        return running;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    @SuppressWarnings("deprecation") // the newer mode works only with the screen on
    public void onCreate() {
        core = Core.get(this);
        NotificationManager n = getSystemService(NotificationManager.class);
        NotificationChannel quiet = new NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW);
        quiet.setShowBadge(false);
        n.createNotificationChannel(quiet);
        n.createNotificationChannel(new NotificationChannel(CHANNEL_FILES, getString(R.string.channel_files), NotificationManager.IMPORTANCE_DEFAULT));
        startForeground(NOTE, note(state()), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);

        WifiManager w = getApplicationContext().getSystemService(WifiManager.class);
        found = w.createMulticastLock("opticore:find");
        found.acquire(); // without it the phone does not hear the computer looking for it
        wifi = w.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "opticore:files");
        wifi.setReferenceCounted(false);
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "opticore:files");
        awake.setReferenceCounted(false);
        listen();
        running = true;
        core.service(this::refresh);
    }

    private void listen() {
        if (server != null) return;
        try {
            server = new PhoneServer(core.hub, Hub.PORT);
        } catch (IOException e) {
            server = null; // the port is still closing: the next start tries again
        }
    }

    /** Starts listening, and sends the files if they came from "Share". The notification keeps the service alive. */
    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && STOP.equals(i.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTE, note(state()), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        listen();
        ClipData files = i == null ? null : i.getClipData();
        if (files != null) {
            new Thread(() -> {
                List<UriSource> list = new ArrayList<>();
                for (int k = 0; k < files.getItemCount(); k++) {
                    Uri u = files.getItemAt(k).getUri();
                    if (u != null) list.add(UriSource.of(getContentResolver(), u));
                }
                core.hub.send(list);
            }, "opticore-files").start();
        }
        return core.stays() ? START_STICKY : START_NOT_STICKY;
    }

    private String state() {
        Device d = core.hub.peer();
        return d == null ? getString(R.string.waiting) : getString(R.string.connected, d.name());
    }

    /** The notification shows the state and has a button to stop. */
    private Notification note(String text) {
        shown = text;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, TransferService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(text)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build())
                .build();
    }

    /** Keeps the phone awake only while files are moving, and updates the notification. */
    private void refresh() {
        if (!running) return;
        boolean busy = core.hub.busy();
        if (busy && !awake.isHeld()) {
            awake.acquire(6 * 60 * 60 * 1000L);
            wifi.acquire();
        } else if (!busy && awake.isHeld()) {
            awake.release();
            wifi.release();
        }
        NotificationManager n = getSystemService(NotificationManager.class);
        String now = state();
        if (!now.equals(shown)) n.notify(NOTE, note(now));
        int fresh = core.fresh();
        if (fresh == 0) told = 0;
        if (!busy && fresh > told) {
            told = fresh;
            n.notify(NOTE_FILES, new Notification.Builder(this, CHANNEL_FILES)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(getResources().getQuantityString(R.plurals.got, fresh, fresh))
                    .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                    .setAutoCancel(true)
                    .build());
        }
    }

    /** The app was swiped away. */
    @Override
    public void onTaskRemoved(Intent root) {
        if (!core.stays() && !core.hub.busy()) stopSelf();
    }

    /** Closes the connection and lets go of everything that keeps the phone awake. */
    @Override
    public void onDestroy() {
        running = false;
        core.service(null);
        if (server != null) server.close();
        core.hub.disconnect();
        if (found.isHeld()) found.release();
        if (awake.isHeld()) awake.release();
        if (wifi.isHeld()) wifi.release();
        core.changed();
    }
}
