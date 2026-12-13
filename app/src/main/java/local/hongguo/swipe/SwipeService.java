package local.hongguo.swipe;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class SwipeService extends AccessibilityService {
    static boolean connected;
    static SwipeService current;
    private final ScanPolicy scanPolicy = new ScanPolicy();
    private static final int WINDOW_EVENTS = AccessibilityEvent.TYPE_WINDOWS_CHANGED
            | AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
    private static final int PLAYER_EVENTS = WINDOW_EVENTS | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            | AccessibilityEvent.TYPE_VIEW_SCROLLED;
    private static final long DIAGNOSTIC_INTERVAL_MS = 15_000;
    private static final int MAX_NODES = 1800;
    private static final String LIST = "androidx.recyclerview.widget.RecyclerView";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable check = this::evaluate;
    private final Rect gestureArea = new Rect();
    private final Random random = new Random();
    private PowerManager power;
    private KeyguardManager keyguard;
    private SettingsStore settings;
    private Diagnostics diagnostics;
    private SwipeSessions sessions;
    private long scheduledAt = SwipePlan.NO_CHECK;
    private long lastCheck;
    private long lastIdleLog = -DIAGNOSTIC_INTERVAL_MS;
    private String lastIdleDetail = "";
    private int subscribedEvents = -1;
    private boolean dispatching;
    private boolean started;
    private final OcrGate ocrGate = new OcrGate();
    private LandscapeOcr ocr;
    private OcrContext ocrContext;
    private String lastOcrHint = "";
    private OcrBenchmark benchmark;
    private boolean benchmarkHold;
    private long benchmarkCaptureAt;
    private boolean freshReadNeeded;
    private boolean targetEvidence;
    private long lastFreshRead = -1000;
    private int recoveryAttempts;
    private String currentTargetPackage;

    private record OcrContext(Page.OcrAd ad, Rect frame, Rect crop, boolean precise, int windowId) {
        String key() { return ad.identity() + "\n" + ad.card() + ":" + ad.branch() + ":" + frame.flattenToString(); }
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener switchListener = (prefs, key) -> {
        if (SettingsStore.ENABLED.equals(key) || SettingsStore.OCR.equals(key)) {
            if (SettingsStore.OCR.equals(key)) {
                ocrGate.update(null, SystemClock.uptimeMillis());
                if (!settings.ocrEnabled() && ocr != null) { ocr.close(); ocr = null; }
            }
            boolean enabled = settings.enabled();
            diagnostics.add(enabled ? "总开关已开启" : "总开关已关闭");
            updateMonitoring(enabled);
            if (!enabled) halt("总开关关闭");
        }
    };

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        if (started) return;
        started = connected = true;
        current = this;
        power = getSystemService(PowerManager.class);
        keyguard = getSystemService(KeyguardManager.class);
        settings = new SettingsStore(this);
        benchmarkHold = BuildConfig.DEBUG && settings.prefs.getBoolean("benchmark_hold", false);
        diagnostics = new Diagnostics(this, settings);
        sessions = new SwipeSessions(diagnostics::add, () -> random.nextInt(21) - 10);
        settings.prefs.registerOnSharedPreferenceChangeListener(switchListener);
        diagnostics.add("无障碍服务已连接");
        updateMonitoring(settings.enabled());
    }

    private void updateMonitoring(boolean enabled) {
        subscribe(enabled ? PLAYER_EVENTS : 0);
        if (enabled) requestCheck(SystemClock.uptimeMillis());
    }

    private void subscribe(int eventTypes) {
        if (eventTypes == subscribedEvents) return;
        AccessibilityServiceInfo info = getServiceInfo();
        info.eventTypes = eventTypes;
        // System window changes may have no package. Filter content events in the callback.
        info.packageNames = null;
        setServiceInfo(info);
        // Keep node caching during playback; idle window monitoring needs only fresh window lists.
        if (Build.VERSION.SDK_INT >= 33) setCacheEnabled(eventTypes == PLAYER_EVENTS);
        subscribedEvents = eventTypes;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!started || !settings.enabled()) return;
        int type = event.getEventType();
        long now = SystemClock.uptimeMillis();
        if ((type & WINDOW_EVENTS) != 0) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    && Page.isTarget(String.valueOf(event.getPackageName()))) {
                subscribe(PLAYER_EVENTS);
            }
            // Coalesce bursts without postponing any earlier deadline.
            requestCheck(type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ? now + 100 : now);
        } else if (subscribedEvents == PLAYER_EVENTS
                && Page.isTarget(String.valueOf(event.getPackageName()))) {
            requestCheck(scanPolicy.next(String.valueOf(event.getPackageName()),
                    type == AccessibilityEvent.TYPE_VIEW_SCROLLED, lastCheck, now));
        }
    }

    private void requestCheck(long when) {
        if (when >= scheduledAt) return;
        handler.removeCallbacks(check);
        scheduledAt = when;
        handler.postAtTime(check, when);
    }

    private void halt(String reason) {
        handler.removeCallbacks(check);
        scheduledAt = SwipePlan.NO_CHECK;
        ocrGate.update(null, SystemClock.uptimeMillis());
        if (sessions != null) sessions.cancelAll(reason);
    }

    private void evaluate() {
        scheduledAt = SwipePlan.NO_CHECK;
        if (!started || !settings.enabled()) return;
        lastCheck = SystemClock.uptimeMillis();
        Page.Read read = readWithOcrProof();
        if (benchmark != null || benchmarkHold) {
            if (benchmark == null) return;
            if (ocrContext != null) benchmark.eligibleChecks++;
            else benchmark.unconfirmedChecks++;
            pollOcr(lastCheck);
            requestCheck(lastCheck + 1000);
            return;
        }
        SwipePlan.Decision decision = sessions.observe(currentTargetPackage, read,
                settings.enabled(), settings.timing(), lastCheck);
        if (decision.attempt() > 0 && !dispatching) {
            if (Build.VERSION.SDK_INT >= 33) clearCache();
            read = readWithOcrProof();
            long now = SystemClock.uptimeMillis();
            decision = sessions.recheck(currentTargetPackage, read, settings.enabled(), settings.timing(), now);
            if (decision.attempt() > 0) sendSwipe(decision.attempt());
        }
        if (read.kind() == Page.Kind.OUTSIDE) subscribe(WINDOW_EVENTS);
        scanPolicy.update(currentTargetPackage, read, lastCheck);
        logIdle(read);
        requestCheck(decision.nextCheck());
        pollOcr(SystemClock.uptimeMillis());
    }

    private Page.Read readWithOcrProof() {
        boolean hadProof = ocrContext != null && ocrGate.proof(ocrContext.key(), SystemClock.uptimeMillis());
        Page.Read read = readPage();
        long now = SystemClock.uptimeMillis();
        if (read.kind() == Page.Kind.OUTSIDE || read.kind() == Page.Kind.DRAMA) {
            ocrGate.leaveAd(now);
            return read;
        }
        String key = settings.ocrEnabled() && ocrContext != null ? ocrContext.key() : null;
        ocrGate.update(key, now);
        if (read.kind() == Page.Kind.UNKNOWN) {
            if (key != null && ocrGate.proof(key, now)) {
                return new Page.Read(Page.Kind.READY, "", "节点确认横屏广告，局部OCR读到明确上滑提示");
            }
            if (hadProof && key == null) requestCheck(now + OcrGate.INTERVAL_MS);
        }
        return read;
    }

    private void pollOcr(long now) {
        if (!settings.ocrEnabled() || ocrContext == null || !started || !settings.enabled()) return;
        if (benchmark != null && benchmark.intervalMs == 0) return;
        if (ocr == null) ocr = new LandscapeOcr(this);
        if (ocr.busy()) return;
        int token;
        if (benchmark != null) {
            if (now < benchmarkCaptureAt) { requestCheck(benchmarkCaptureAt); return; }
            token = -1;
            benchmarkCaptureAt = now + benchmark.intervalMs;
        } else {
            token = ocrGate.begin(now);
            if (token < 0) { requestCheck(ocrGate.next()); return; }
        }
        OcrContext captured = ocrContext;
        OcrBenchmark capturedBenchmark = benchmark;
        ocr.read(captured.windowId(), captured.crop(), captured.frame().width(), captured.frame().height(), captured.precise(),
                benchmark != null && benchmark.intervalMs == 500, result -> {
            if (!started || !settings.enabled() || !settings.ocrEnabled()) return;
            long received = SystemClock.uptimeMillis();
            if (capturedBenchmark != null) {
                if (capturedBenchmark == benchmark) requestCheck(benchmarkCaptureAt);
                return;
            }
            if (!ocrGate.current(token, captured.key())) { requestCheck(received); return; }
            // A screenshot is only evidence for the same currently visible, unobscured ad.
            if (Build.VERSION.SDK_INT >= 33) clearCache();
            readPage();
            if (ocrContext == null || !captured.key().equals(ocrContext.key())
                    || result.elapsedMs() > 3000) {
                ocrGate.update(null, received);
                requestCheck(received + OcrGate.INTERVAL_MS);
                return;
            }
            ocrGate.finish(token, result.ready(), result.seconds(), result.error() != 0, received);
            if (result.ready() || result.error() != 0 || !result.hint().equals(lastOcrHint) || ocr.completed == 1) {
                lastOcrHint = result.hint();
                diagnostics.add("局部OCR：" + (result.error() != 0 ? "失败，code=" + result.error()
                        : result.ready() ? "已确认上滑提示" : result.hint().isEmpty() ? "未读到明确提示" : result.hint())
                        + "，耗时=" + result.elapsedMs() + " ms，输入=" + result.pixels() + "像素，识别=" + result.passes() + "轮");
            }
            requestCheck(result.ready() ? received : ocrGate.next());
        });
    }

    void startBenchmark(String mode, int durationSeconds, String label) {
        if (!BuildConfig.DEBUG || Build.VERSION.SDK_INT < 34 || benchmark != null
                || !settings.enabled() || mode == null || label == null) return;
        long interval = switch (mode) { case "nodes" -> 0; case "fast" -> 500; case "optimized" -> OcrGate.INTERVAL_MS;
            default -> throw new IllegalArgumentException("Unknown benchmark mode"); };
        if (ocr == null) ocr = new LandscapeOcr(this);
        benchmark = new OcrBenchmark(this, mode, label, interval, ocr);
        benchmarkHold = true;
        settings.prefs.edit().putBoolean("benchmark_hold", true).apply();
        OcrBenchmark session = benchmark;
        benchmarkCaptureAt = 0;
        sessions.cancelAll("正在进行无手势功耗测试");
        ocrGate.update(null, SystemClock.uptimeMillis());
        handler.postDelayed(() -> {
            if (benchmark != session) return;
            session.finish(ocr);
            benchmark = null;
            ocrGate.update(null, SystemClock.uptimeMillis());
            diagnostics.add("功耗测试完成：" + label);
            requestCheck(SystemClock.uptimeMillis());
        }, Math.max(10, Math.min(900, durationSeconds)) * 1000L);
        requestCheck(SystemClock.uptimeMillis());
    }

    void resumeAfterBenchmark() {
        if (!BuildConfig.DEBUG || benchmark != null) return;
        benchmarkHold = false;
        settings.prefs.edit().putBoolean("benchmark_hold", false).apply();
        sessions = new SwipeSessions(diagnostics::add, () -> random.nextInt(21) - 10);
        ocrGate.update(null, SystemClock.uptimeMillis());
        requestCheck(SystemClock.uptimeMillis());
    }

    void pauseForBenchmark() {
        if (!BuildConfig.DEBUG) return;
        benchmarkHold = true;
        settings.prefs.edit().putBoolean("benchmark_hold", true).apply();
        sessions.cancelAll("准备功耗测试");
        ocrGate.update(null, SystemClock.uptimeMillis());
    }

    String benchmarkStatus() {
        if (!BuildConfig.DEBUG) return "unavailable";
        readPage();
        return "ad=" + (ocrContext != null) + ";benchmark=" + (benchmark != null) + ";holding=" + benchmarkHold;
    }

    void abortBenchmark() {
        if (!BuildConfig.DEBUG) return;
        if (benchmark != null) { benchmark.finish(ocr); benchmark = null; }
        pauseForBenchmark();
    }

    private void logIdle(Page.Read read) {
        if (read.ad() || read.kind() == Page.Kind.DRAMA) {
            lastIdleDetail = "";
        } else if (read.kind() == Page.Kind.UNKNOWN && !read.detail().equals(lastIdleDetail)
                && lastCheck - lastIdleLog >= DIAGNOSTIC_INTERVAL_MS) {
            lastIdleDetail = read.detail();
            lastIdleLog = lastCheck;
            diagnostics.add("页面待确认，" + read.detail());
        }
    }

    private record PendingNode(AccessibilityNodeInfo node, int card, int branch,
                               boolean parentIsList, boolean inMedia) {}

    private Page.Read readPage() {
        Page.Read read = readPageOnce();
        long now = SystemClock.uptimeMillis();
        long backoff = Math.min(10_000, 500L << Math.min(recoveryAttempts, 5));
        if (freshReadNeeded && Build.VERSION.SDK_INT >= 33 && now - lastFreshRead >= backoff) {
            lastFreshRead = now;
            recoveryAttempts++;
            clearCache();
            read = readPageOnce();
            if (!freshReadNeeded && read.kind() != Page.Kind.OUTSIDE) diagnostics.add("刷新无障碍缓存后恢复窗口/节点读取");
        }
        if (freshReadNeeded && targetEvidence) {
            requestCheck(Math.max(now + 500, lastFreshRead + Math.min(10_000, 500L << Math.min(recoveryAttempts, 5))));
        } else if (!freshReadNeeded) recoveryAttempts = 0;
        return read;
    }

    private Page.Read readPageOnce() {
        ocrContext = null;
        currentTargetPackage = null;
        freshReadNeeded = targetEvidence = false;
        if (!power.isInteractive() || keyguard.isKeyguardLocked()) {
            return Page.Read.outside("屏幕关闭或已锁定");
        }
        List<AccessibilityWindowInfo> windows = getWindows();
        AccessibilityNodeInfo root = null;
        try {
            AccessibilityWindowInfo focused = null;
            for (AccessibilityWindowInfo window : windows) {
                if (window.isFocused() && (focused == null || window.getLayer() > focused.getLayer())) {
                    focused = window;
                }
            }
            boolean fallback = focused == null;
            if (fallback) {
                root = getRootInActiveWindow();
                if (root == null) {
                    freshReadNeeded = true;
                    return Page.Read.unknown("无焦点窗口，活动窗口根节点也不可读（窗口数=" + windows.size() + "）");
                }
                if (!Page.isTarget(String.valueOf(root.getPackageName()))) return Page.Read.outside("已离开目标应用前台");
                currentTargetPackage = String.valueOf(root.getPackageName());
                targetEvidence = true;
                for (AccessibilityWindowInfo window : windows) {
                    if (window.isActive() && window.getId() == root.getWindowId()) {
                        focused = window;
                        break;
                    }
                }
                if (focused == null) {
                    freshReadNeeded = true;
                    boolean target = Page.isTarget(String.valueOf(root.getPackageName()));
                    if (target) subscribe(PLAYER_EVENTS);
                    return Page.Read.unknown((target ? "红果活动根节点可读" : "活动根节点可读")
                            + "，但默认屏幕无对应活动窗口（rootId=" + root.getWindowId()
                            + "，" + windowSummary(windows) + "）");
                }
            }
            if (focused.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) {
                return Page.Read.outside("系统窗口在前台");
            }
            if (!focused.isActive()) {
                freshReadNeeded = true;
                return Page.Read.unknown("焦点窗口尚未成为活动窗口（" + windowSummary(windows) + "）");
            }
            if (root == null) {
                root = focused.getRoot();
                if (root == null) root = getRootInActiveWindow();
            }
            if (root == null) { freshReadNeeded = true; return Page.Read.unknown("焦点窗口与活动窗口的根节点均不可读"); }
            if (root.getWindowId() != focused.getId()) {
                freshReadNeeded = true;
                targetEvidence = Page.isTarget(String.valueOf(root.getPackageName()));
                if (targetEvidence) currentTargetPackage = String.valueOf(root.getPackageName());
                return Page.Read.unknown("根节点和待核对窗口的 ID 不一致（rootId="
                        + root.getWindowId() + "，windowId=" + focused.getId() + "）");
            }
            if (!Page.isTarget(String.valueOf(root.getPackageName()))) {
                return Page.Read.outside("已离开目标应用前台");
            }
            currentTargetPackage = String.valueOf(root.getPackageName());
            targetEvidence = true;
            Rect frame = new Rect();
            focused.getBoundsInScreen(frame);
            if (frame.isEmpty()) { freshReadNeeded = true; return Page.Read.unknown("红果窗口尺寸暂不可读"); }
            int x = frame.centerX();
            gestureArea.set(x - 1, frame.top + frame.height() * 30 / 100,
                    x + 2, frame.top + frame.height() * 72 / 100 + 1);
            Rect overlap = new Rect();
            for (AccessibilityWindowInfo window : windows) {
                if (window.getLayer() > focused.getLayer()) {
                    window.getBoundsInScreen(overlap);
                    if (Rect.intersects(overlap, gestureArea)) return Page.Read.outside("滑动区域有前台覆盖窗口");
                }
            }
            subscribe(PLAYER_EVENTS);
            Page.Read read = scan(root, frame, focused.getId());
            if (ocrContext != null) {
                Rect roi = new Rect(ocrContext.crop());
                roi.offset(frame.left, frame.top);
                for (AccessibilityWindowInfo window : windows) {
                    if (window.getLayer() <= focused.getLayer()) continue;
                    window.getBoundsInScreen(overlap);
                    if (Rect.intersects(overlap, roi)) { ocrContext = null; break; }
                }
            }
            if (!fallback || read.kind() == Page.Kind.DRAMA) return read;
            return read.withDetail("通过活动窗口核对，" + read.detail());
        } finally {
            if (root != null) root.recycle();
            for (AccessibilityWindowInfo window : windows) window.recycle();
        }
    }

    private static String windowSummary(List<AccessibilityWindowInfo> windows) {
        StringBuilder summary = new StringBuilder("窗口数=").append(windows.size());
        for (AccessibilityWindowInfo window : windows) {
            summary.append(" [id=").append(window.getId())
                    .append(", type=").append(window.getType())
                    .append(", focused=").append(window.isFocused())
                    .append(", active=").append(window.isActive());
            if (Build.VERSION.SDK_INT >= 30) summary.append(", display=").append(window.getDisplayId());
            summary.append(']');
        }
        return summary.toString();
    }

    private Page.Read scan(AccessibilityNodeInfo root, Rect frame, int windowId) {
        List<Page.Node> nodes = new ArrayList<>();
        boolean landscape = frame.width() > frame.height();
        boolean collectOcr = landscape && settings.ocrEnabled();
        List<BlankRegion> blanks = collectOcr ? new ArrayList<>() : java.util.Collections.emptyList();
        ArrayDeque<PendingNode> queue = new ArrayDeque<>();
        queue.add(new PendingNode(root, -1, -1, false, false));
        boolean complete = root.getChildCount() != 0;
        int visited = 0;
        Rect bounds = new Rect();
        try {
            while (!queue.isEmpty() && visited < MAX_NODES) {
                PendingNode pending = queue.removeLast();
                AccessibilityNodeInfo node = pending.node();
                int serial = ++visited;
                try {
                    if (!node.isVisibleToUser() || !Page.isTarget(String.valueOf(node.getPackageName()))) {
                        continue;
                    }
                    node.getBoundsInScreen(bounds);
                    if (!Rect.intersects(bounds, frame)) continue;

                    boolean newCard = pending.parentIsList()
                            && bounds.width() >= frame.width() * .85 && bounds.height() >= frame.height() * .85;
                    int card = newCard ? serial : pending.card();
                    int branch = newCard ? -1 : pending.branch();
                    if (branch == -1 && !newCard && card >= 0) branch = serial;
                    String viewId = node.getViewIdResourceName();
                    boolean inMedia = !newCard && (pending.inMedia() || Page.isMediaContainer(viewId));
                    boolean list = LIST.contentEquals(node.getClassName() == null ? "" : node.getClassName());
                    int children = node.getChildCount();
                    String text = Page.normalize(node.getText());
                    String desc = Page.normalize(node.getContentDescription());
                    if (!text.isEmpty() || !desc.isEmpty()) {
                        double x = (bounds.exactCenterX() - frame.left) / frame.width();
                        double y = (bounds.exactCenterY() - frame.top) / frame.height();
                        nodes.add(new Page.Node(card, branch, x, y, text, desc, children == 0, inMedia, viewId));
                    } else if (collectOcr && children == 0 && inMedia && card >= 0
                            && "android.view.ViewGroup".equals(String.valueOf(node.getClassName()))
                            && bounds.left >= frame.left + frame.width() * .55
                            && bounds.bottom <= frame.top + frame.height() * .30
                            && bounds.width() >= bounds.height() * 3 && bounds.width() <= bounds.height() * 10
                            && bounds.height() >= frame.height() * .04 && bounds.height() <= frame.height() * .15) {
                        blanks.add(new BlankRegion(card, branch, new Rect(bounds)));
                    }
                    for (int i = children - 1; i >= 0; i--) {
                        AccessibilityNodeInfo child = node.getChild(i);
                        if (child == null) complete = false;
                        else queue.add(new PendingNode(child, card, branch, list, inMedia));
                    }
                } finally {
                    if (node != root) node.recycle();
                }
            }
            boolean fullyRead = complete && queue.isEmpty();
            freshReadNeeded = !fullyRead || nodes.stream().anyMatch(node ->
                    ("广告".equals(node.text()) || "广告".equals(node.desc())) && (node.card() < 0 || !node.inMedia()));
            Page.Read read = Page.classify(nodes, fullyRead, windowId, landscape);
            if (collectOcr && read.kind() == Page.Kind.UNKNOWN && Build.VERSION.SDK_INT >= 34) {
                Page.OcrAd ad = Page.ocrAd(nodes, fullyRead, windowId, landscape);
                if (ad != null) {
                    Rect crop = LandscapeOcr.region(frame.width(), frame.height(), ad.x(), ad.y());
                    boolean precise = false;
                    double bestGap = .15;
                    for (BlankRegion blank : blanks) {
                        Rect box = blank.bounds();
                        double right = (box.right - frame.left) / (double) frame.width();
                        double y = (box.exactCenterY() - frame.top) / frame.height();
                        double gap = ad.x() - right;
                        if (blank.card() == ad.card() && blank.branch() == ad.branch()
                                && gap >= .02 && gap < bestGap && Math.abs(y - ad.y()) <= .06) {
                            bestGap = gap;
                            crop.set(box);
                            crop.offset(-frame.left, -frame.top);
                            precise = true;
                        }
                    }
                    ocrContext = new OcrContext(ad, new Rect(frame), crop, precise, windowId);
                }
            }
            return read;
        } finally {
            while (!queue.isEmpty()) {
                AccessibilityNodeInfo node = queue.removeLast().node();
                if (node != root) node.recycle();
            }
        }
    }

    private record BlankRegion(int card, int branch, Rect bounds) {}

    private void sendSwipe(int attempt) {
        if (benchmark != null || benchmarkHold || !settings.enabled()) return;
        SwipePlan sentPlan = sessions.current();
        Path path = new Path();
        path.moveTo(gestureArea.centerX(), gestureArea.bottom - 1);
        path.lineTo(gestureArea.centerX(), gestureArea.top);
        GestureDescription.Builder builder = new GestureDescription.Builder();
        builder.addStroke(new GestureDescription.StrokeDescription(path, 0, 200));
        int token = sentPlan.sent(attempt);
        if (ocrContext != null) ocrGate.markDispatched();
        dispatching = dispatchGesture(builder.build(), new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription gesture) {
                gestureFinished(sentPlan, token, attempt, "系统报告完成");
            }

            @Override public void onCancelled(GestureDescription gesture) {
                gestureFinished(sentPlan, token, attempt, "被系统取消");
            }
        }, handler);
        if (!dispatching) gestureFinished(sentPlan, token, attempt, "未被系统接受");
    }

    private void gestureFinished(SwipePlan sentPlan, int token, int attempt, String result) {
        dispatching = false;
        if (!started) return;
        long now = SystemClock.uptimeMillis();
        diagnostics.add("第 " + attempt + " 次上滑" + result);
        sentPlan.finished(token, now);
        if (settings.enabled() && subscribedEvents == PLAYER_EVENTS) {
            requestCheck(Math.min(sentPlan.nextAfterGesture(), now + SwipePlan.RESULT_CHECK_MS));
        }
    }

    @Override public void onInterrupt() {
        halt("无障碍服务中断");
    }

    @Override public void onDestroy() {
        if (started) {
            started = connected = false;
            current = null;
            if (benchmark != null) { benchmark.finish(ocr); benchmark = null; }
            if (ocr != null) { ocr.close(); ocr = null; }
            halt("无障碍服务断开");
            settings.prefs.unregisterOnSharedPreferenceChangeListener(switchListener);
            diagnostics.add("无障碍服务已断开");
            diagnostics.flush();
        }
        super.onDestroy();
    }
}
