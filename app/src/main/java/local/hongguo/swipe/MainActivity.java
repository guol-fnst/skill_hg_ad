package local.hongguo.swipe;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.math.BigDecimal;
import java.util.Locale;

public final class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable statusRefresh = new Runnable() {
        @Override public void run() {
            refreshStatus();
            handler.postDelayed(this, 600);
        }
    };
    private SettingsStore store;
    private TextView status;
    private EditText first;
    private EditText retry;
    private Switch variation;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new SettingsStore(this);

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(22), dp(24), dp(28));
        scroll.addView(content);
        setContentView(scroll);

        TextView title = text(content, getString(R.string.app_name), 30);
        title.setTextColor(0xFFA9273B);
        Switch enabled = new Switch(this);
        enabled.setText("自动上滑");
        enabled.setTextSize(19);
        enabled.setMinHeight(dp(56));
        enabled.setChecked(store.enabled());
        content.addView(enabled, row(12));
        enabled.setOnCheckedChangeListener((button, checked) ->
                store.prefs.edit().putBoolean(SettingsStore.ENABLED, checked).apply());

        status = text(content, "", 15);
        button(content, "打开无障碍设置", view ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        first = seconds(content, "首次等待（秒）");
        retry = seconds(content, "补滑间隔（秒）");
        variation = new Switch(this);
        variation.setText("时间浮动 ±10 毫秒");
        variation.setMinHeight(dp(48));
        content.addView(variation, row(8));
        text(content, "保存后的参数从下一条广告生效。", 14);
        LinearLayout buttons = new LinearLayout(this);
        content.addView(buttons, row(8));
        Button save = newButton("保存参数", view -> save());
        Button defaults = newButton("恢复默认", view -> {
            store.save(SettingsStore.DEFAULTS);
            setInputs(SettingsStore.DEFAULTS);
            Toast.makeText(this, "已恢复默认参数", Toast.LENGTH_SHORT).show();
        });
        buttons.addView(save, new LinearLayout.LayoutParams(0, -2, 1));
        buttons.addView(defaults, new LinearLayout.LayoutParams(0, -2, 1));

        button(content, "复制诊断", view -> copyDiagnostics());
        setInputs(store.timing());
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(statusRefresh);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(statusRefresh);
        super.onPause();
    }

    private void refreshStatus() {
        AccessibilityManager manager = getSystemService(AccessibilityManager.class);
        ComponentName own = new ComponentName(this, SwipeService.class);
        boolean granted = false;
        for (AccessibilityServiceInfo service : manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            var info = service.getResolveInfo().serviceInfo;
            if (own.equals(new ComponentName(info.packageName, info.name))) {
                granted = true;
                break;
            }
        }
        status.setText("无障碍权限 " + (granted ? "已开启" : "未开启")
                + "  ·  服务" + (SwipeService.connected ? "已连接" : "未连接"));
    }

    private EditText seconds(LinearLayout content, String label) {
        TextView caption = text(content, label, 16);
        EditText field = new EditText(this);
        field.setId(View.generateViewId());
        caption.setLabelFor(field.getId());
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        content.addView(field, row(0));
        return field;
    }

    private void save() {
        Long firstMs = milliseconds(first);
        Long retryMs = milliseconds(retry);
        if (firstMs == null || retryMs == null) return;
        store.save(new SwipePlan.Timing(firstMs, retryMs, variation.isChecked()));
        Toast.makeText(this, "参数已保存", Toast.LENGTH_SHORT).show();
    }

    private Long milliseconds(EditText field) {
        try {
            String decimal = field.getText().toString().trim().replace(',', '.');
            long ms = new BigDecimal(decimal).movePointRight(3).longValueExact();
            if (ms >= 0 && ms <= 60_000) return ms;
        } catch (NumberFormatException | ArithmeticException ignored) {
            // The field displays the permitted range and precision.
        }
        field.setError("请输入 0–60 秒，最多三位小数");
        return null;
    }

    private void setInputs(SwipePlan.Timing timing) {
        first.setError(null);
        retry.setError(null);
        first.setText(formatSeconds(timing.first()));
        retry.setText(formatSeconds(timing.retry()));
        variation.setChecked(timing.variation());
    }

    private static String formatSeconds(long ms) {
        return BigDecimal.valueOf(ms, 3).stripTrailingZeros().toPlainString();
    }

    private void copyDiagnostics() {
        String version = "未安装";
        try {
            version = getPackageManager().getPackageInfo(Page.HONGGUO, 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            // The target app need not be installed to open the settings UI.
        }
        SwipePlan.Timing timing = store.timing();
        String header = String.format(Locale.ROOT,
                "红果轻滑 1.0.1 / Android %d / 红果 %s（%s）\n当前设置 首次 %d ms，补滑 %d ms，时间浮动%s\n",
                android.os.Build.VERSION.SDK_INT, version, Page.HONGGUO, timing.first(), timing.retry(),
                timing.variation() ? "开启" : "关闭");
        getSystemService(ClipboardManager.class).setPrimaryClip(
                ClipData.newPlainText("红果轻滑诊断", header + new Diagnostics(this).text()));
        Toast.makeText(this, "诊断已复制", Toast.LENGTH_SHORT).show();
    }

    private TextView text(LinearLayout content, String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        content.addView(view, row(8));
        return view;
    }

    private void button(LinearLayout content, String label, View.OnClickListener action) {
        content.addView(newButton(label, action), row(8));
    }

    private Button newButton(String label, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(action);
        return button;
    }

    private LinearLayout.LayoutParams row(int top) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(top);
        return layout;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
