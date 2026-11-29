package local.hongguo.swipe;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Process;
import android.os.SystemClock;
import com.google.mlkit.vision.common.InputImage;
import com.google.android.gms.tasks.Tasks;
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
    record Result(boolean ready, int seconds, String hint, int error, long elapsedMs, long cpuMs, int pixels, int passes) {}
    private final AccessibilityService service;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(() -> {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        r.run();
    }, "hongguo-ocr"));
    private TextRecognizer recognizer;
    private boolean busy;
    private boolean closed;
    long captures, completed, errors, elapsedMs, cpuMs, pixels, readyRecognitions, countdownRecognitions, modelCalls;

    LandscapeOcr(AccessibilityService service) { this.service = service; }
    boolean busy() { return busy; }

    void read(int windowId, Rect targetCrop, int frameWidth, int frameHeight, boolean precise, boolean fullFrame, Consumer<Result> callback) {
        if (busy || closed) return;
        busy = true;
        captures++;
        long start = SystemClock.elapsedRealtime();
        long cpuStart = Process.getElapsedCpuTime();
        try {
            service.takeScreenshotOfWindow(windowId, worker, new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onFailure(int code) { deliver(false, 0, "", code, start, cpuStart, 0, callback); }
                @Override public void onSuccess(AccessibilityService.ScreenshotResult screenshot) {
                    Bitmap crop = null, primary = null, fallback = null;
                    int passes = 0, size = 0;
                    try {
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
                      }
                        if (crop == null) throw new IllegalStateException("No crop bitmap");
                        if (!fullFrame && crop.getWidth() > 1000) {
                            Bitmap smaller = Bitmap.createScaledBitmap(crop, 1000,
                                    Math.max(1, crop.getHeight() * 1000 / crop.getWidth()), true);
                            if (smaller != crop) crop.recycle();
                            crop = smaller;
                        }
                        primary = precise && !fullFrame ? OcrImage.text(crop) : crop;
                        // Lazy initialization avoids loading a model during ordinary playback.
                        if (recognizer == null) recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
                        // This is our background worker, not the SDK executor or the main thread.
                        passes++;
                        size += primary.getWidth() * primary.getHeight();
                        Parsed parsed = parse(Tasks.await(recognizer.process(InputImage.fromBitmap(primary, 0))));
                        if (!parsed.ready && parsed.seconds == 0 && precise && !fullFrame) {
                            // The same capture is reused: preserve countdown digits when the icon trim clips them.
                            fallback = parsed.hint.isEmpty() || OcrText.waitingShape(parsed.hint)
                                    ? crop : OcrImage.binary(primary);
                            passes++;
                            size += fallback.getWidth() * fallback.getHeight();
                            Parsed second = parse(Tasks.await(recognizer.process(InputImage.fromBitmap(fallback, 0))));
                            if (second.ready || second.seconds > 0) parsed = second;
                            else parsed = new Parsed(false, 0, parsed.hint + " | 辅助：" + second.hint);
                        }
                        deliver(parsed.ready, parsed.seconds, parsed.hint, 0, start, cpuStart, size, passes, callback);
                    } catch (Exception e) {
                        deliver(false, 0, "", -2, start, cpuStart, size, passes, callback);
                    } finally {
                        if (fallback != null && fallback != crop && fallback != primary) fallback.recycle();
                        if (primary != null && primary != crop) primary.recycle();
                        if (crop != null) crop.recycle();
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
        String combined = Page.normalize(result.getText());
        if (OcrText.waitingShape(combined)) return new Parsed(false, OcrText.seconds(combined), combined);
        String combinedPrompt = combined;
        if (combinedPrompt.startsWith("广告")) combinedPrompt = combinedPrompt.substring(2);
        if (combinedPrompt.endsWith("广告")) combinedPrompt = combinedPrompt.substring(0, combinedPrompt.length() - 2);
        if (OcrText.ready(combinedPrompt) || OcrText.readyLoose(combinedPrompt)) {
            return new Parsed(true, 0, "上滑继续观看剧集");
        }
        for (Text.TextBlock block : result.getTextBlocks()) {
            for (Text.Line line : block.getLines()) {
                String value = Page.normalize(line.getText());
                if (value.endsWith("广告")) value = value.substring(0, value.length() - 2);
                if (OcrText.ready(value) || OcrText.readyLoose(value)) {
                    return new Parsed(true, 0, "上滑继续观看剧集");
                }
            }
        }
        return new Parsed(false, 0, combined.substring(0, Math.min(160, combined.length())));
    }

    private void deliver(boolean ready, int seconds, String hint, int error, long start, long cpuStart,
                         int size, Consumer<Result> callback) {
        deliver(ready, seconds, hint, error, start, cpuStart, size, 0, callback);
    }
    private void deliver(boolean ready, int seconds, String hint, int error, long start, long cpuStart,
                         int size, int passes, Consumer<Result> callback) {
        Result result = new Result(ready, seconds, hint, error, SystemClock.elapsedRealtime() - start,
                Process.getElapsedCpuTime() - cpuStart, size, passes);
        service.getMainExecutor().execute(() -> {
            busy = false;
            completed++;
            modelCalls += result.passes;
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
