package local.hongguo.swipe;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

final class Diagnostics {
    private static final int MAX_LINES = 160;
    private static final int FLUSH_EVERY = 8;
    private static final ArrayDeque<String> buffer = new ArrayDeque<>();
    private static boolean loaded;
    private static int pendingWrites;
    private final SharedPreferences prefs;
    private final SettingsStore settings;
    private final SimpleDateFormat date = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT);

    Diagnostics(Context context, SettingsStore settings) {
        prefs = context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE);
        this.settings = settings;
    }

    String text() {
        synchronized (buffer) {
            loadLocked();
            flushLocked();
            StringBuilder out = new StringBuilder();
            for (String line : buffer) out.append(line).append('\n');
            return out.toString();
        }
    }

    void add(String message) {
        if (!settings.diagnosticsEnabled()) return;
        synchronized (buffer) {
            loadLocked();
            buffer.addLast(date.format(new Date()) + " " + message);
            trimLocked();
            if (++pendingWrites >= FLUSH_EVERY) flushLocked();
        }
    }

    void flush() {
        synchronized (buffer) {
            loadLocked();
            flushLocked();
        }
    }

    private void loadLocked() {
        if (loaded) return;
        loaded = true;
        String stored = prefs.getString("lines", "");
        if (!stored.isEmpty()) {
            for (String line : stored.split("\n")) {
                if (!line.isEmpty()) buffer.addLast(line);
            }
        }
        trimLocked();
    }

    private void trimLocked() {
        while (buffer.size() > MAX_LINES) buffer.removeFirst();
    }

    private void flushLocked() {
        if (pendingWrites == 0) return;
        StringBuilder out = new StringBuilder();
        for (String line : buffer) out.append(line).append('\n');
        prefs.edit().putString("lines", out.toString()).apply();
        pendingWrites = 0;
    }
}
