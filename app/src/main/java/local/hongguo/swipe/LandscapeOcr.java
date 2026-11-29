package local.hongguo.swipe;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Process;
import android.os.SystemClock;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Window-scoped screenshot -> small in-memory crop -> bundled on-device model. */
@android.annotation.TargetApi(34)
final class LandscapeOcr implements AutoCloseable {
    record Result(boolean ready, int seconds, String hint, int error, long elapsedMs, long cpuMs, int pixels) {}
    private static final Pattern SECONDS = Pattern.compile("([0-9]{1,3})秒");
    private final AccessibilityService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(() -> {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        r.run();
    }, "hongguo-ocr"));
    private TextRecognizer recognizer;
    private boolean busy;
    private boolean closed;
    long captures, completed, errors, elapsedMs, cpuMs, pixels, readyRecognitions, countdownRecognitions;

    LandscapeOcr(AccessibilityService service) { this.service = service; }
    boolean busy() { return busy; }

    void read(int windowId, Rect targetCrop, int frameWidth, int frameHeight, boolean fullFrame, Consumer<Result> callback) {
        if (busy || closed) return;
        busy = true;
        captures++;
        long start = SystemClock.elapsedRealtime();
        long cpuStart = Process.getElapsedCpuTime();
        try {
            service.takeScreenshotOfWindow(windowId, worker, new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onFailure(int code) { deliver(false, 0, "", code, start, cpuStart, 0, callback); }
                @Override public void onSuccess(AccessibilityService.ScreenshotResult screenshot) {
                    Bitmap crop = null;
                    try (HardwareBuffer buffer = screenshot.getHardwareBuffer()) {
                        Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.getColorSpace());
                        if (hardware == null) throw new IllegalStateException("No screenshot bitmap");
                        try {
                            Rect roi = fullFrame ? new Rect(0, 0, hardware.getWidth(), hardware.getHeight())
                                    : new Rect(targetCrop.left * hardware.getWidth() / frameWidth,
                                    targetCrop.top * hardware.getHeight() / frameHeight,
                                    targetCrop.right * hardware.getWidth() / frameWidth,
                                    targetCrop.bottom * hardware.getHeight() / frameHeight);
                            Bitmap region = Bitmap.createBitmap(hardware, roi.left, roi.top, roi.width(), roi.height());
                            try { crop = region.copy(Bitmap.Config.ARGB_8888, false); }
                            finally { if (region != hardware) region.recycle(); }
                        } finally { hardware.recycle(); }
                        if (crop == null) throw new IllegalStateException("No crop bitmap");
                        if (!fullFrame && crop.getWidth() > 1000) {
                            Bitmap smaller = Bitmap.createScaledBitmap(crop, 1000,
                                    Math.max(1, crop.getHeight() * 1000 / crop.getWidth()), true);
                            if (smaller != crop) crop.recycle();
                            crop = smaller;
                        }
                        Bitmap input = crop;
                        int size = input.getWidth() * input.getHeight();
                        // Lazy initialization avoids loading a model during ordinary playback.
                        if (recognizer == null) recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
                        recognizer.process(InputImage.fromBitmap(input, 0)).addOnCompleteListener(worker, task -> {
                            try {
                                if (task.isSuccessful()) {
                                    Parsed parsed = parse(task.getResult());
                                    deliver(parsed.ready, parsed.seconds, parsed.hint, 0, start, cpuStart, size, callback);
                                } else deliver(false, 0, "", -1, start, cpuStart, size, callback);
                            } finally { input.recycle(); }
                        });
                        crop = null; // Completion owns the crop until the native task finishes.
                    } catch (Exception e) {
                        if (crop != null) crop.recycle();
                        deliver(false, 0, "", -2, start, cpuStart, 0, callback);
                    }
                }
            });
        } catch (RuntimeException e) { deliver(false, 0, "", -3, start, cpuStart, 0, callback); }
    }

    static Rect region(int width, int height, double markerX, double markerY) {
        int left = Math.max(0, (int) Math.floor((markerX - .36) * width));
        int right = Math.min(width, (int) Math.ceil((markerX + .07) * width));
        int top = Math.max(0, (int) Math.floor((markerY - .075) * height));
        int bottom = Math.min(height, (int) Math.ceil((markerY + .075) * height));
        return new Rect(left, top, right, bottom);
    }

    private record Parsed(boolean ready, int seconds, String hint) {}
    private static Parsed parse(Text result) {
        String countdown = "";
        int seconds = 0;
        String combined = Page.normalize(result.getText());
        String combinedPrompt = combined;
        if (combinedPrompt.startsWith("广告")) combinedPrompt = combinedPrompt.substring(2);
        if (combinedPrompt.endsWith("广告")) combinedPrompt = combinedPrompt.substring(0, combinedPrompt.length() - 2);
        if (OcrText.ready(combinedPrompt)) return new Parsed(true, 0, "上滑继续观看剧集");
        for (Text.TextBlock block : result.getTextBlocks()) {
            for (Text.Line line : block.getLines()) {
                String value = Page.normalize(line.getText());
                if (value.endsWith("广告")) value = value.substring(0, value.length() - 2);
                if (OcrText.ready(value)) return new Parsed(true, 0, "上滑继续观看剧集");
                Matcher matcher = SECONDS.matcher(value);
                if (matcher.find() && (value.contains("上滑") || value.contains("观看"))) {
                    seconds = Integer.parseInt(matcher.group(1));
                    countdown = value;
                }
            }
        }
        return new Parsed(false, seconds, countdown.isEmpty()
                ? combined.substring(0, Math.min(160, combined.length())) : countdown);
    }

    private void deliver(boolean ready, int seconds, String hint, int error, long start, long cpuStart,
                         int size, Consumer<Result> callback) {
        Result result = new Result(ready, seconds, hint, error, SystemClock.elapsedRealtime() - start,
                Process.getElapsedCpuTime() - cpuStart, size);
        service.getMainExecutor().execute(() -> {
            busy = false;
            completed++;
            if (result.ready) readyRecognitions++;
            if (result.seconds > 0) countdownRecognitions++;
            if (error != 0) errors++;
            elapsedMs += result.elapsedMs;
            cpuMs += result.cpuMs;
            pixels += size;
            if (closed) { release(); return; }
            callback.accept(result);
        });
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (!busy) release();
    }
    private void release() {
        worker.execute(() -> { if (recognizer != null) recognizer.close(); worker.shutdown(); });
    }
}
