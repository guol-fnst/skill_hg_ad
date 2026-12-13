package local.hongguo.probe;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Build;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** ADB-only diagnostic instrumentation. Does not wait for UI idle or inject input. */
public final class NodeProbe extends Instrumentation {
    private int count;
    private String target;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        count = Math.max(1, Math.min(120, Integer.parseInt(args.getString("count", "1"))));
        target = args.getString("pkg", "com.phoenix.read");
        start();
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            UiAutomation ui = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            AccessibilityServiceInfo info = ui.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                    | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            ui.setServiceInfo(info);
            File file = new File(getTargetContext().getFilesDir(), "nodes.jsonl");
            try (FileOutputStream out = new FileOutputStream(file)) {
                for (int i = 0; i < count; i++) {
                    if (Build.VERSION.SDK_INT >= 33) ui.clearCache();
                    JSONObject snapshot = new JSONObject();
                    snapshot.put("timeMillis", System.currentTimeMillis());
                    AccessibilityNodeInfo active = ui.getRootInActiveWindow();
                    int activeId = active == null ? -1 : active.getWindowId();
                    snapshot.put("activeWindowId", activeId);
                    snapshot.put("activeRoot", active == null || !target.contentEquals(str(active.getPackageName()))
                            ? JSONObject.NULL : tree(active, 0, new int[]{0}, SystemClock.uptimeMillis() + 3000));
                    if (active != null) active.recycle();
                    JSONArray windows = new JSONArray();
                    SparseArray<List<AccessibilityWindowInfo>> displays = ui.getWindowsOnAllDisplays();
                    for (int d = 0; d < displays.size(); d++) {
                        for (AccessibilityWindowInfo window : displays.valueAt(d)) {
                            JSONObject w = new JSONObject();
                            Rect bounds = new Rect();
                            window.getBoundsInScreen(bounds);
                            w.put("displayId", displays.keyAt(d));
                            w.put("id", window.getId());
                            w.put("type", window.getType());
                            w.put("layer", window.getLayer());
                            w.put("active", window.isActive());
                            w.put("focused", window.isFocused());
                            w.put("bounds", bounds.flattenToString());
                            AccessibilityNodeInfo root = window.getRoot();
                            // Only collect the target app's node text; retain all window metadata.
                            if (root != null) {
                                if (window.getId() != activeId && target.contentEquals(str(root.getPackageName()))) {
                                    w.put("root", tree(root, 0, new int[]{0}, SystemClock.uptimeMillis() + 3000));
                                }
                                root.recycle();
                            }
                            windows.put(w);
                            window.recycle();
                        }
                    }
                    snapshot.put("windows", windows);
                    out.write((snapshot.toString() + "\n").getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    if (i + 1 < count) SystemClock.sleep(1000);
                }
            }
            result.putString("file", file.toString());
            finish(-1, result);
        } catch (Exception e) {
            result.putString("error", e.toString());
            finish(0, result);
        }
    }
    private static String str(CharSequence s) { return s == null ? "" : s.toString(); }
    private static JSONObject tree(AccessibilityNodeInfo n, int depth, int[] visited, long deadline) throws Exception {
        JSONObject o = new JSONObject();
        if (++visited[0] > 5000 || depth > 100 || SystemClock.uptimeMillis() >= deadline) return o.put("truncated", true);
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        o.put("windowId", n.getWindowId());
        o.put("package", str(n.getPackageName()));
        o.put("class", str(n.getClassName()));
        o.put("resourceId", n.getViewIdResourceName());
        o.put("text", str(n.getText()));
        o.put("desc", str(n.getContentDescription()));
        o.put("hint", str(n.getHintText()));
        o.put("tooltip", str(n.getTooltipText()));
        o.put("paneTitle", str(n.getPaneTitle()));
        o.put("stateDescription", str(n.getStateDescription()));
        o.put("availableExtraData", new JSONArray(n.getAvailableExtraData()));
        JSONObject extras = new JSONObject();
        for (String key : n.getExtras().keySet()) extras.put(key, String.valueOf(n.getExtras().get(key)));
        o.put("extras", extras);
        o.put("bounds", r.flattenToString());
        o.put("visible", n.isVisibleToUser());
        o.put("enabled", n.isEnabled());
        o.put("clickable", n.isClickable());
        o.put("focusable", n.isFocusable());
        o.put("scrollable", n.isScrollable());
        JSONArray actions = new JSONArray();
        for (AccessibilityNodeInfo.AccessibilityAction action : n.getActionList()) {
            actions.put(new JSONObject().put("id", action.getId()).put("label", str(action.getLabel())));
        }
        o.put("actions", actions);
        JSONArray children = new JSONArray();
        o.put("childCount", n.getChildCount());
        // Hidden offscreen cards can contain thousands of stale nodes. Keep their metadata,
        // but do not descend; production scanning also prunes invisible ancestors.
        for (int i = 0; n.isVisibleToUser() && i < n.getChildCount(); i++) {
            if (SystemClock.uptimeMillis() >= deadline || visited[0] >= 5000) {
                o.put("truncated", true);
                break;
            }
            AccessibilityNodeInfo child = n.getChild(i);
            if (child == null) children.put(JSONObject.NULL);
            else {
                try { children.put(tree(child, depth + 1, visited, deadline)); }
                finally { child.recycle(); }
            }
        }
        o.put("children", children);
        return o;
    }
}
