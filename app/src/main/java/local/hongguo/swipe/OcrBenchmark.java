package local.hongguo.swipe;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Debug;
import android.os.Process;
import android.os.SystemClock;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Only started by the debug-only, shell-permission-protected receiver. No gestures during a run. */
final class OcrBenchmark {
    final long intervalMs;
    private final Context context;
    private final LandscapeOcr source;
    private final String mode, label;
    private final long started = SystemClock.elapsedRealtime();
    private final long cpu = Process.getElapsedCpuTime();
    private final long wall = System.currentTimeMillis();
    private final long[] initial;
    private final JSONObject batteryStart;
    long eligibleChecks, unconfirmedChecks;

    OcrBenchmark(Context context, String mode, String label, long intervalMs, LandscapeOcr source) {
        this.context = context;
        this.mode = mode;
        this.label = label.replaceAll("[^A-Za-z0-9_-]", "_");
        this.intervalMs = intervalMs;
        this.source = source;
        initial = counters(source);
        batteryStart = battery();
    }

    void finish(LandscapeOcr ignored) {
        try {
            long elapsed = SystemClock.elapsedRealtime() - started;
            long[] end = counters(source);
            JSONObject json = new JSONObject();
            json.put("mode", mode).put("label", label).put("intervalMs", intervalMs)
                    .put("startedWallMs", wall).put("elapsedMs", elapsed)
                    .put("processCpuMs", Process.getElapsedCpuTime() - cpu)
                    .put("captures", end[0] - initial[0]).put("completed", end[1] - initial[1])
                    .put("errors", end[2] - initial[2]).put("pipelineElapsedMs", end[3] - initial[3])
                    .put("pipelineProcessCpuMs", end[4] - initial[4]).put("inputPixels", end[5] - initial[5])
                    .put("readyRecognitions", end[6] - initial[6]).put("countdownRecognitions", end[7] - initial[7])
                    .put("modelCalls", end[8] - initial[8])
                    .put("eligibleChecks", eligibleChecks).put("unconfirmedChecks", unconfirmedChecks)
                    .put("nativeHeapBytesAtEnd", Debug.getNativeHeapAllocatedSize())
                    .put("batteryStart", batteryStart).put("batteryEnd", battery())
                    .put("gesturesSuppressed", true);
            File file = new File(context.getFilesDir(), "ocr-benchmark-" + label + ".json");
            try (FileOutputStream stream = new FileOutputStream(file)) {
                stream.write(json.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) { android.util.Log.e("OcrBenchmark", "Could not save result", e); }
    }

    private static long[] counters(LandscapeOcr ocr) {
        return new long[]{ocr.captures, ocr.completed, ocr.errors, ocr.elapsedMs, ocr.cpuMs, ocr.pixels,
                ocr.readyRecognitions, ocr.countdownRecognitions, ocr.modelCalls};
    }
    private JSONObject battery() {
        JSONObject json = new JSONObject();
        try {
            BatteryManager manager = context.getSystemService(BatteryManager.class);
            Intent state = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            json.put("chargeUah", manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER))
                    .put("currentUa", manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW))
                    .put("energyNwh", manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER))
                    .put("capacityPercent", manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY));
            if (state != null) json.put("plugged", state.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1))
                    .put("voltageMv", state.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1))
                    .put("temperatureTenthsC", state.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1));
        } catch (Exception e) { /* Unsupported battery counters are documented in the report. */ }
        return json;
    }
}
