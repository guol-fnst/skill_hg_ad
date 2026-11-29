package local.hongguo.ocrlab;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Offline samples only. Does not connect UiAutomation, capture screens, or inject gestures. */
public final class OcrLab extends Instrumentation {
    private int count;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        count = Math.min(10, Math.max(1, Integer.parseInt(args.getString("count", "1"))));
        start();
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try (var recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build())) {
            JSONArray rows = new JSONArray();
            String[] variants = {"raw", "text", "raw2x", "text2x", "invert", "binary160", "binary185", "binary220", "binaryWhole185", "binary2x"};
            for (int sample = 0; sample < count; sample++) {
                Bitmap full = BitmapFactory.decodeFile(new File(getTargetContext().getFilesDir(), "input" + sample + ".png").toString());
                if (full == null) throw new IllegalStateException("Missing sample " + sample);
                Bitmap roi = Bitmap.createBitmap(full, 1522 * full.getWidth() / 2400, 72 * full.getHeight() / 1080,
                        472 * full.getWidth() / 2400, 96 * full.getHeight() / 1080);
                Tasks.await(recognizer.process(InputImage.fromBitmap(roi, 0)), 20, TimeUnit.SECONDS);
                for (String variant : variants) {
                    long cpu = Process.getElapsedCpuTime(), start = SystemClock.elapsedRealtime();
                    Bitmap input = prepare(roi, variant);
                    var text = Tasks.await(recognizer.process(InputImage.fromBitmap(input, 0)), 20, TimeUnit.SECONDS);
                    rows.put(new JSONObject().put("sample", sample).put("variant", variant)
                            .put("text", text.getText()).put("elapsedMs", SystemClock.elapsedRealtime() - start)
                            .put("cpuMs", Process.getElapsedCpuTime() - cpu).put("pixels", input.getWidth() * input.getHeight()));
                    if (sample == 0) {
                        try (var out = new FileOutputStream(new File(getTargetContext().getFilesDir(), variant + ".png"))) {
                            input.compress(Bitmap.CompressFormat.PNG, 100, out);
                        }
                    }
                    input.recycle();
                }
                roi.recycle();
                full.recycle();
            }
            try (var out = new FileOutputStream(new File(getTargetContext().getFilesDir(), "lab.json"))) {
                out.write(rows.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            result.putString("result", "files/lab.json");
            finish(-1, result);
        } catch (Exception e) { result.putString("error", e.toString()); finish(0, result); }
    }
    private static Bitmap prepare(Bitmap roi, String variant) {
        boolean whole = variant.equals("raw") || variant.equals("raw2x") || variant.equals("binaryWhole185");
        Bitmap part = whole ? roi : Bitmap.createBitmap(roi, (int)(roi.getHeight() * .9), (int)(roi.getHeight() * .18),
                roi.getWidth() - (int)(roi.getHeight() * 1.1), roi.getHeight() - (int)(roi.getHeight() * .36));
        Bitmap result = part.copy(Bitmap.Config.ARGB_8888, true);
        if (part != roi) part.recycle();
        if (variant.startsWith("binary") || variant.equals("invert")) {
            int[] pixels = new int[result.getWidth() * result.getHeight()];
            result.getPixels(pixels, 0, result.getWidth(), 0, 0, result.getWidth(), result.getHeight());
            int threshold = variant.equals("binary160") ? 160 : variant.equals("binary220") ? 220 : 185;
            for (int i = 0; i < pixels.length; i++) {
                int p = pixels[i], r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
                int value = variant.equals("invert") ? 255 - (r + g + b) / 3
                        : Math.min(r, Math.min(g, b)) >= threshold ? 0 : 255;
                pixels[i] = 0xff000000 | (value << 16) | (value << 8) | value;
            }
            result.setPixels(pixels, 0, result.getWidth(), 0, 0, result.getWidth(), result.getHeight());
        }
        if (variant.endsWith("2x")) {
            Bitmap bigger = Bitmap.createScaledBitmap(result, result.getWidth() * 2, result.getHeight() * 2, true);
            result.recycle();
            result = bigger;
        }
        return result;
    }
}
