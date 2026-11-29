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
    private static final long CONTENT_INTERVAL_MS = 400;
    private static final long SCROLL_INTERVAL_MS = 125;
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
    private SwipePlan plan;
    private long scheduledAt = SwipePlan.NO_CHECK;
    private long lastCheck;
    private long lastIdleLog = -DIAGNOSTIC_INTERVAL_MS;
    private String lastIdleDetail = "";
    private int subscribedEvents = -1;
    private boolean dispatching;
    private boolean started;

    private final SharedPreferences.OnSharedPreferenceChangeListener switchListener = (prefs, key) -> {
        if (SettingsStore.ENABLED.equals(key)) {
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
        power = getSystemService(PowerManager.class);
        keyguard = getSystemService(KeyguardManager.class);
        settings = new SettingsStore(this);
        diagnostics = new Diagnostics(this);
        plan = new SwipePlan(diagnostics::add, () -> random.nextInt(21) - 10);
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
                    && Page.HONGGUO.equals(String.valueOf(event.getPackageName()))) {
                subscribe(PLAYER_EVENTS);
            }
            requestCheck(now);
        } else if (subscribedEvents == PLAYER_EVENTS
                && Page.HONGGUO.equals(String.valueOf(event.getPackageName()))) {
            long interval = type == AccessibilityEvent.TYPE_VIEW_SCROLLED
                    ? SCROLL_INTERVAL_MS : CONTENT_INTERVAL_MS;
            requestCheck(Math.max(lastCheck + interval, now));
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
        if (plan != null) plan.cancel(reason);
    }

    private void evaluate() {
        scheduledAt = SwipePlan.NO_CHECK;
        if (!started || !settings.enabled()) return;
        lastCheck = SystemClock.uptimeMillis();
        Page.Read read = readPage();
        SwipePlan.Decision decision = plan.observe(read, settings.enabled(), settings.timing(), lastCheck);
        if (decision.attempt() > 0 && !dispatching) {
            if (Build.VERSION.SDK_INT >= 33) clearCache();
            read = readPage();
            decision = plan.observe(read, settings.enabled(), settings.timing(), SystemClock.uptimeMillis());
            if (decision.attempt() > 0) sendSwipe(decision.attempt());
        }
        if (read.kind() == Page.Kind.OUTSIDE) subscribe(WINDOW_EVENTS);
        logIdle(read);
        requestCheck(decision.nextCheck());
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
                    return Page.Read.unknown("无焦点窗口，活动窗口根节点也不可读（窗口数=" + windows.size() + "）");
                }
                for (AccessibilityWindowInfo window : windows) {
                    if (window.isActive() && window.getId() == root.getWindowId()) {
                        focused = window;
                        break;
                    }
                }
                if (focused == null) {
                    boolean target = Page.HONGGUO.equals(String.valueOf(root.getPackageName()));
                    if (target) subscribe(PLAYER_EVENTS);
                    return Page.Read.unknown((target ? "红果活动根节点可读" : "活动根节点可读")
                            + "，但默认屏幕无对应活动窗口（窗口数=" + windows.size() + "）");
                }
            }
            if (focused.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) {
                return Page.Read.outside("系统窗口在前台");
            }
            if (!focused.isActive()) return Page.Read.unknown("焦点窗口尚未成为活动窗口");
            if (root == null) {
                root = focused.getRoot();
                if (root == null) root = getRootInActiveWindow();
            }
            if (root == null) return Page.Read.unknown("焦点窗口与活动窗口的根节点均不可读");
            if (root.getWindowId() != focused.getId()) {
                return Page.Read.unknown("根节点和待核对窗口的 ID 不一致");
            }
            if (!Page.HONGGUO.equals(String.valueOf(root.getPackageName()))) {
                return Page.Read.outside("已离开红果前台");
            }
            Rect frame = new Rect();
            focused.getBoundsInScreen(frame);
            if (frame.isEmpty()) return Page.Read.unknown("红果窗口尺寸暂不可读");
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
            if (!fallback || read.kind() == Page.Kind.DRAMA) return read;
            return new Page.Read(read.kind(), read.identity(), "通过活动窗口核对，" + read.detail());
        } finally {
            if (root != null) root.recycle();
            for (AccessibilityWindowInfo window : windows) window.recycle();
        }
    }

    private Page.Read scan(AccessibilityNodeInfo root, Rect frame, int windowId) {
        List<Page.Node> nodes = new ArrayList<>();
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
                    if (!node.isVisibleToUser() || !Page.HONGGUO.equals(String.valueOf(node.getPackageName()))) {
                        continue;
                    }
                    node.getBoundsInScreen(bounds);
                    if (!Rect.intersects(bounds, frame)) continue;

                    boolean newCard = pending.parentIsList()
                            && bounds.width() >= frame.width() * .85 && bounds.height() >= frame.height() * .85;
                    int card = newCard ? serial : pending.card();
                    int branch = newCard ? -1 : pending.branch();
                    if (branch == -1 && !newCard && card >= 0) branch = serial;
                    boolean inMedia = !newCard && (pending.inMedia()
                            || Page.MEDIA_CONTAINER.equals(node.getViewIdResourceName()));
                    boolean list = LIST.contentEquals(node.getClassName() == null ? "" : node.getClassName());
                    int children = node.getChildCount();
                    String text = Page.normalize(node.getText());
                    String desc = Page.normalize(node.getContentDescription());
                    if (!text.isEmpty() || !desc.isEmpty()) {
                        double x = (bounds.exactCenterX() - frame.left) / frame.width();
                        double y = (bounds.exactCenterY() - frame.top) / frame.height();
                        nodes.add(new Page.Node(card, branch, x, y, text, desc, children == 0, inMedia));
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
            return Page.classify(nodes, complete && queue.isEmpty(), windowId, frame.width() > frame.height());
        } finally {
            while (!queue.isEmpty()) {
                AccessibilityNodeInfo node = queue.removeLast().node();
                if (node != root) node.recycle();
            }
        }
    }

    private void sendSwipe(int attempt) {
        Path path = new Path();
        path.moveTo(gestureArea.centerX(), gestureArea.bottom - 1);
        path.lineTo(gestureArea.centerX(), gestureArea.top);
        GestureDescription.Builder builder = new GestureDescription.Builder();
        builder.addStroke(new GestureDescription.StrokeDescription(path, 0, 200));
        int token = plan.sent(attempt);
        dispatching = dispatchGesture(builder.build(), new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription gesture) {
                gestureFinished(token, attempt, "系统报告完成");
            }

            @Override public void onCancelled(GestureDescription gesture) {
                gestureFinished(token, attempt, "被系统取消");
            }
        }, handler);
        if (!dispatching) gestureFinished(token, attempt, "未被系统接受");
    }

    private void gestureFinished(int token, int attempt, String result) {
        dispatching = false;
        if (!started) return;
        long now = SystemClock.uptimeMillis();
        diagnostics.add("第 " + attempt + " 次上滑" + result);
        plan.finished(token, now);
        if (settings.enabled() && subscribedEvents == PLAYER_EVENTS) {
            requestCheck(Math.min(plan.nextAfterGesture(), now + SwipePlan.RESULT_CHECK_MS));
        }
    }

    @Override public void onInterrupt() {
        halt("无障碍服务中断");
    }

    @Override public void onDestroy() {
        if (started) {
            started = connected = false;
            halt("无障碍服务断开");
            settings.prefs.unregisterOnSharedPreferenceChangeListener(switchListener);
            diagnostics.add("无障碍服务已断开");
        }
        super.onDestroy();
    }
}
