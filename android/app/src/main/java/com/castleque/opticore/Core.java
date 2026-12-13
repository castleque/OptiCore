package com.castleque.opticore;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;

import com.winx.tools.transfer.proto.Device;
import com.winx.tools.transfer.proto.Hub;
import com.winx.tools.transfer.proto.Transfer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/** The connection of this phone: one for the whole app, shared by the screen and the service. */
final class Core implements Hub.Store, Hub.Events {

    /** What the screen wants to know. Always on the main thread. */
    interface Screen {
        void refresh();

        void ask(String name, String code, CompletableFuture<Boolean> answer);

        void asked();
    }

    private static Core instance;

    private final SharedPreferences memory;
    private final ClipboardManager clipboard;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean telling = new AtomicBoolean();
    final Hub hub;
    /** Visible screen; null when there is none. */
    private volatile Screen screen;
    private volatile Runnable service;
    private volatile int fresh;

    static synchronized Core get(Context c) {
        if (instance == null) instance = new Core(c.getApplicationContext());
        return instance;
    }

    /** One for the whole app, so the connection lives on when the screen is closed. The id is made once. */
    private Core(Context c) {
        clipboard = c.getSystemService(ClipboardManager.class);
        memory = c.getSharedPreferences("transfer", Context.MODE_PRIVATE);
        String id = memory.getString("id", null);
        if (id == null) {
            id = Hub.newId();
            memory.edit().putString("id", id).apply();
        }
        String name = Settings.Global.getString(c.getContentResolver(), Settings.Global.DEVICE_NAME);
        hub = new Hub(id, name == null || name.trim().isEmpty() ? Build.MODEL : name, this, new DownloadsSink(c), this);
    }

    boolean stays() {
        return memory.getBoolean("stays", false);
    }

    void stays(boolean on) {
        memory.edit().putBoolean("stays", on).apply();
    }

    void show(Screen s) {
        screen = s;
        fresh = 0;
    }

    void hide(Screen s) {
        if (screen == s) screen = null;
    }

    void service(Runnable onChange) {
        service = onChange;
    }

    /** Files received while nobody looked. */
    int fresh() {
        return fresh;
    }

    // ---------- paired computers ----------

    /** Reads the paired computers. A damaged list counts as empty: the computers are simply paired again. */
    @Override
    public List<Device> load() {
        List<Device> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(memory.getString("devices", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Device(o.getString("id"), o.getString("name"), Base64.decode(o.getString("secret"), Base64.NO_WRAP), o.getString("address")));
            }
        } catch (JSONException | IllegalArgumentException e) {
            out.clear();
        }
        return out;
    }

    /** Saves the paired computers in the private storage of the app. */
    @Override
    public void save(List<Device> devices) {
        JSONArray a = new JSONArray();
        try {
            for (Device d : devices) {
                a.put(new JSONObject().put("id", d.id()).put("name", d.name()).put("address", d.address())
                        .put("secret", Base64.encodeToString(d.secret(), Base64.NO_WRAP)));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        memory.edit().putString("devices", a.toString()).commit();
    }

    // ---------- news from the network ----------

    /** Gathers changes for a moment and tells about them once: progress comes many times a second. */
    @Override
    public void changed() {
        if (!telling.compareAndSet(false, true)) return;
        main.postDelayed(() -> {
            telling.set(false);
            Screen s = screen;
            if (s != null) s.refresh();
            Runnable r = service;
            if (r != null) r.run();
        }, 150);
    }

    @Override
    public void received(Transfer t) {
        if (screen == null) fresh++;
    }

    /** Copied on the computer. Android lets an app write into the clipboard without its screen, only not read. */
    @Override
    public void text(String text, boolean shared) {
        main.post(() -> {
            try {
                clipboard.setPrimaryClip(ClipData.newPlainText("OptiCore", text));
            } catch (RuntimeException e) {
                Log.w("OptiCore", "The clipboard does not take the text", e);
            }
        });
    }

    /** What is in the clipboard now; empty when there is no text. Works only while our screen is in front. */
    String copied() {
        ClipData d = clipboard.getPrimaryClip();
        if (d == null || d.getItemCount() == 0) return "";
        CharSequence s = d.getItemAt(0).getText();
        return s == null ? "" : s.toString();
    }

    @Override
    public CompletableFuture<Boolean> confirm(String name, String code) {
        Screen s = screen;
        if (s == null) return null; // a computer is met only when the person is looking
        CompletableFuture<Boolean> answer = new CompletableFuture<>();
        main.post(() -> s.ask(name, code, answer));
        return answer;
    }

    @Override
    public void confirmed(boolean paired) {
        main.post(() -> {
            Screen s = screen;
            if (s != null) s.asked();
        });
    }
}
