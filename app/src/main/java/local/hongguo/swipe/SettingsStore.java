package local.hongguo.swipe;

import android.content.Context;
import android.content.SharedPreferences;

final class SettingsStore {
    static final String ENABLED = "enabled";
    static final String OCR = "landscape_ocr";
    static final String DIAGNOSTICS = "diagnostics";
    static final SwipePlan.Timing DEFAULTS = new SwipePlan.Timing(4500, 5500, false);
    final SharedPreferences prefs;

    SettingsStore(Context context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    boolean enabled() { return prefs.getBoolean(ENABLED, false); }
    boolean ocrEnabled() { return android.os.Build.VERSION.SDK_INT >= 34 && prefs.getBoolean(OCR, true); }
    boolean diagnosticsEnabled() { return prefs.getBoolean(DIAGNOSTICS, false); }

    SwipePlan.Timing timing() {
        return new SwipePlan.Timing(prefs.getLong("first", DEFAULTS.first()),
                prefs.getLong("retry", DEFAULTS.retry()), prefs.getBoolean("variation", DEFAULTS.variation()));
    }

    void save(SwipePlan.Timing timing) {
        prefs.edit().putLong("first", timing.first()).putLong("retry", timing.retry())
                .putBoolean("variation", timing.variation()).apply();
    }
}
