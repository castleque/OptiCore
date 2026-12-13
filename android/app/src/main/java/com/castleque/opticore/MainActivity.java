package com.castleque.opticore;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.winx.tools.transfer.proto.Device;
import com.winx.tools.transfer.proto.Transfer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** The only screen: the connection on top, files below. */
public final class MainActivity extends Activity implements Core.Screen {

    private static final int PICK = 1;

    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Files adapter = new Files();
    private Core core;
    private Typeface pixel;
    private TextView state;
    private TextView how;
    private TextView address;
    private LinearLayout computers;
    private Dialog asking;
    private List<String> shownComputers;

    /** Builds the screen and takes what was shared from another app. */
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        core = Core.get(this);
        pixel = Typeface.createFromAsset(getAssets(), "WinxTerminal.ttf");
        setContentView(screen());
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
        }
        if (saved == null) share(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        share(i);
    }

    @Override
    protected void onStart() {
        super.onStart();
        core.show(this);
        TransferService.start(this, null);
        tick();
    }

    @Override
    protected void onStop() {
        super.onStop();
        core.hide(this);
        clock.removeCallbacksAndMessages(null);
    }

    /** The address changes when the phone moves to another network. */
    private void tick() {
        refresh();
        clock.postDelayed(this::tick, 2000);
    }

    // ---------- files to send ----------

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(i, PICK);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK || result != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData many = data.getClipData();
        if (many != null) for (int i = 0; i < many.getItemCount(); i++) uris.add(many.getItemAt(i).getUri());
        else uris.add(data.getData());
        send(uris);
    }

    /** "Share" in another app. */
    @SuppressWarnings("deprecation")
    private void share(Intent i) {
        if (i == null) return;
        List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            Uri file = i.getParcelableExtra(Intent.EXTRA_STREAM);
            CharSequence text = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (file == null && text != null) say(text.toString(), true);
            uris.add(file);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            List<Uri> many = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (many != null) uris.addAll(many);
        }
        send(uris);
    }

    /** Sends a text to the computer and tells what has become of it. */
    private void say(String text, boolean shared) {
        int told;
        if (text.trim().isEmpty()) told = R.string.text_empty;
        else switch (core.hub.say(text, shared, true)) {
            case SENT: told = R.string.text_sent; break;
            case OLD_VERSION: told = R.string.text_old; break;
            case TOO_LONG: told = R.string.text_long; break;
            default: told = R.string.text_waits;
        }
        Toast.makeText(this, told, Toast.LENGTH_LONG).show();
    }

    private void send(List<Uri> uris) {
        ClipData files = null;
        for (Uri u : uris) {
            // only what other apps share: a path could lead into our own files
            if (u == null || !"content".equals(u.getScheme())) continue;
            if (files == null) files = ClipData.newRawUri("files", u);
            else files.addItem(new ClipData.Item(u));
        }
        if (files != null) TransferService.start(this, files);
    }

    private void open(Transfer t) {
        if (!(t.result() instanceof Uri)) return;
        Uri u = (Uri) t.result();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(u, getContentResolver().getType(u)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_LONG).show();
        }
    }

    // ---------- the code ----------

    @Override
    public void ask(String name, String code, CompletableFuture<Boolean> answer) {
        if (isFinishing() || isDestroyed()) {
            answer.complete(false);
            return;
        }
        TextView digits = text(code, 40, R.color.text);
        digits.setGravity(Gravity.CENTER);
        digits.setPadding(0, dp(20), 0, dp(6));
        asking = question(getString(R.string.pair_title), getString(R.string.pair_text, name), digits, R.string.pair_yes, () -> answer.complete(true));
        asking.setOnDismissListener(d -> answer.complete(false)); // closed without "yes" is "no"
        asking.setCancelable(false);
    }

    @Override
    public void asked() {
        if (asking != null && asking.isShowing()) asking.dismiss();
        asking = null;
        refresh();
    }

    // ---------- what is on the screen ----------

    /** Shows the current state. The list of computers is built again only when it has changed. */
    @Override
    public void refresh() {
        Device peer = core.hub.peer();
        state.setText(peer != null ? getString(R.string.connected, peer.name()) : getString(R.string.waiting));
        how.setVisibility(peer == null ? View.VISIBLE : View.GONE);
        address.setVisibility(how.getVisibility());
        String a = Address.local();
        address.setText(a.isEmpty() ? getString(R.string.no_address) : getString(R.string.address, a));
        List<Device> paired = core.hub.devices();
        List<String> ids = new ArrayList<>();
        for (Device d : paired) ids.add(d.id() + d.name());
        if (!ids.equals(shownComputers)) {
            shownComputers = ids;
            computers(paired);
        }
        adapter.files = core.hub.transfers();
        adapter.notifyDataSetChanged();
    }

    /** Builds the screen in code: the logo, the state, the buttons and the list of files. */
    private View screen() {
        LinearLayout top = column();
        top.setPadding(dp(18), dp(22), dp(18), dp(10));

        add(top, new BrandView(this), 0);

        LinearLayout panel = column();
        panel.setBackground(box(R.color.panel));
        panel.setPadding(dp(16), dp(14), dp(16), dp(14));
        state = text("", 18, R.color.text);
        how = text(getString(R.string.how), 14, R.color.muted);
        how.setPadding(0, dp(8), 0, 0);
        address = text("", 14, R.color.text);
        address.setPadding(0, dp(8), 0, 0);
        address.setTextIsSelectable(true);
        panel.addView(state);
        panel.addView(how);
        panel.addView(address);
        add(top, panel, 16);

        add(top, button(R.string.send, true, v -> pick()), 12);
        add(top, button(R.string.copied, false, v -> say(core.copied(), false)), 8);
        add(top, button(R.string.received, false, v -> {
            try {
                startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_LONG).show();
            }
        }), 8);

        CheckBox stay = new CheckBox(this);
        stay.setText(R.string.stay);
        style(stay, 14, R.color.text);
        stay.setButtonDrawable(R.drawable.check);
        stay.setPadding(dp(12), 0, 0, 0);
        stay.setBackground(null);
        stay.setChecked(core.stays());
        stay.setMinHeight(dp(48));
        stay.setOnCheckedChangeListener((b, on) -> core.stays(on));
        add(top, stay, 6);

        computers = column();
        add(top, computers, 0);
        add(top, button(R.string.clear, false, v -> core.hub.clear()), 10);

        ListView list = new ListView(this);
        list.addHeaderView(top, null, false);
        list.setAdapter(adapter);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setOnItemClickListener((p, v, at, id) -> {
            Object o = p.getItemAtPosition(at);
            if (o instanceof Transfer) tapped((Transfer) o);
        });
        return list;
    }

    private void tapped(Transfer t) {
        if (!t.active()) {
            open(t);
            return;
        }
        question(t.name(), getString(R.string.cancel_ask), null, R.string.yes, () -> core.hub.cancel(t));
    }

    /** The paired computers, each with a button to forget it. */
    private void computers(List<Device> paired) {
        computers.removeAllViews();
        if (paired.isEmpty()) return;
        computers.addView(text(getString(R.string.paired), 13, R.color.muted));
        for (Device d : paired) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = text(d.name(), 16, R.color.text);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView forget = text(getString(R.string.forget), 13, R.color.muted);
            forget.setGravity(Gravity.CENTER);
            forget.setPadding(dp(12), 0, dp(4), 0);
            forget.setMinHeight(dp(48));
            forget.setOnClickListener(v -> question(d.name(), getString(R.string.forget_ask, d.name()), null, R.string.yes, () -> core.hub.forget(d)));
            row.addView(forget);
            computers.addView(row);
        }
    }

    /** The list of files; one line of explanation while it is empty. */
    private final class Files extends BaseAdapter {

        List<Transfer> files = new ArrayList<>();

        @Override
        public int getCount() {
            return Math.max(1, files.size());
        }

        @Override
        public Object getItem(int i) {
            return i < files.size() ? files.get(i) : null;
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int i, View old, ViewGroup parent) {
            Row r;
            if (old == null) {
                r = new Row();
                old = r.view;
                old.setTag(r);
            } else {
                r = (Row) old.getTag();
            }
            r.show(i < files.size() ? files.get(i) : null);
            return old;
        }
    }

    private final class Row {
        final LinearLayout view = column();
        final TextView name = text("", 16, R.color.text);
        final TextView status = text("", 13, R.color.muted);
        final SquareBar bar = new SquareBar(MainActivity.this);

        /** A file of the list. The row is used again for other files while scrolling. */
        Row() {
            view.setPadding(dp(18), dp(10), dp(18), dp(10));
            view.setMinimumHeight(dp(56));
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            view.addView(name);
            add(view, bar, 8);
            add(view, status, 6);
        }

        void show(Transfer t) {
            name.setVisibility(t == null ? View.GONE : View.VISIBLE);
            bar.setVisibility(t != null && t.state() == Transfer.State.RUNNING && t.size() > 0 ? View.VISIBLE : View.GONE);
            if (t == null) {
                status.setText(R.string.files_empty);
                return;
            }
            name.setText((t.incoming ? "↓  " : "↑  ") + t.name());
            if (bar.getVisibility() == View.VISIBLE) bar.progress((float) t.done() / t.size());
            status.setText(status(t));
        }
    }

    /** The same way as OptiCore on the computer, so that one file has one size on both screens. */
    static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double v = bytes;
        int unit = 0;
        while (v >= 1024 && unit < 4) {
            v /= 1024;
            unit++;
        }
        return String.format(java.util.Locale.ROOT, "%.1f %s", v, new String[]{"B", "KB", "MB", "GB", "TB"}[unit]);
    }

    /** What is happening to the file, in words: size, speed or the reason of a failure. */
    private String status(Transfer t) {
        String all = t.size() < 0 ? "" : size(t.size()) + " · ";
        switch (t.state()) {
            case WAITING:
                return all + getString(R.string.state_waiting);
            case RUNNING:
                return size(t.done()) + (t.size() < 0 ? "" : " / " + size(t.size()))
                        + (t.bytesPerSecond() > 0 ? " · " + getString(R.string.speed, size(t.bytesPerSecond())) : "");
            case DONE:
                return all + getString(t.incoming ? R.string.state_received : R.string.state_sent);
            case CANCELLED:
                return getString(R.string.state_cancelled);
            default:
                switch (t.problem()) {
                    case NOT_READ:
                        return getString(R.string.state_not_read);
                    case NOT_SAVED:
                        return getString(R.string.state_not_saved);
                    case REFUSED:
                        return getString(R.string.state_refused);
                    default:
                        return getString(R.string.state_lost);
                }
        }
    }

    // ---------- pieces ----------

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private void add(LinearLayout to, View v, int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(gap);
        to.addView(v, p);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        style(t, sp, color);
        return t;
    }

    /** One font for the whole app. Its em is 13 pixels: at a multiple of that every square is sharp. */
    private void style(TextView t, int sp, int color) {
        float wanted = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics());
        t.setTypeface(pixel);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13 * Math.max(1, Math.round(wanted / 13)));
        t.getPaint().setAntiAlias(false);
        t.setLineSpacing(dp(3), 1);
        t.setTextColor(getColor(color));
    }

    /** A question in the style of the program: "no" only closes it. */
    private Dialog question(String title, String text, View more, int yes, Runnable action) {
        Dialog d = new Dialog(this, R.style.Ask);
        LinearLayout box = column();
        box.setBackground(box(R.color.panel));
        box.setPadding(dp(18), dp(18), dp(18), dp(18));
        box.addView(text(title, 17, R.color.text));
        add(box, text(text, 14, R.color.muted), 12);
        if (more != null) add(box, more, 0);
        add(box, button(yes, true, v -> {
            action.run();
            d.dismiss();
        }), 18);
        add(box, button(R.string.no, false, v -> d.dismiss()), 8);
        d.setContentView(box);
        d.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(36), dp(420)), ViewGroup.LayoutParams.WRAP_CONTENT);
        d.show();
        return d;
    }

    private GradientDrawable box(int fill) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(getColor(fill));
        d.setStroke(dp(1), getColor(R.color.line));
        d.setCornerRadius(dp(4));
        return d;
    }

    /** A flat button in the style of the program; the main one is filled. */
    private TextView button(int label, boolean main, View.OnClickListener action) {
        TextView b = text(getString(label), 15, main ? R.color.back : R.color.text);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(50));
        b.setBackground(box(main ? R.color.text : R.color.back));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(action);
        return b;
    }
}
