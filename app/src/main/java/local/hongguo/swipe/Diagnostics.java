package local.hongguo.swipe;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Diagnostics {
    private static final int MAX_LINES = 160;
    private final SharedPreferences prefs;
    private final SettingsStore settings;
    private final SimpleDateFormat date = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT);

    Diagnostics(Context context, SettingsStore settings) {
        prefs = context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE);
        this.settings = settings;
    }

    String text() { return prefs.getString("lines", ""); }

    void add(String message) {
        if (!settings.diagnosticsEnabled()) return;
        String[] lines = (text() + date.format(new Date()) + " " + message + "\n").split("\n");
        StringBuilder bounded = new StringBuilder();
        for (int i = Math.max(0, lines.length - MAX_LINES); i < lines.length; i++) {
            bounded.append(lines[i]).append('\n');
        }
        prefs.edit().putString("lines", bounded.toString()).apply();
    }
}
