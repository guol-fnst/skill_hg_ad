package local.hongguo.swipe;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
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
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int INK = 0xFF2D1C22;
    private static final int MUTED = 0xFF705C63;
    private static final int WINE = 0xFF4C2030;
    private static final int BLUSH = 0xFFF8EAF0;
    private static final int ACCENT = 0xFF942C4A;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int BORDER = 0xFFF0E0E6;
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
    private String currentVersion;
    private String updateToken;
    private TextView updateStatus;
    private Button checkUpdate;
    private Button installUpdate;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new SettingsStore(this);

        currentVersion = UpdateClient.installed(this, 0).versionName;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(20), dp(18), dp(20), dp(28));

        LinearLayout content = column();
        FrameLayout frame = new FrameLayout(this);
        int screenWidth = getResources().getConfiguration().screenWidthDp;
        frame.addView(content, new FrameLayout.LayoutParams(dp(Math.max(1, Math.min(520, screenWidth - 40))),
                -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        scroll.addView(frame);
        setContentView(scroll);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(header, row(0));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_app);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));
        TextView title = label(getString(R.string.app_name), 27, INK, true);
        LinearLayout.LayoutParams titleLayout = new LinearLayout.LayoutParams(-2, -2);
        titleLayout.setMarginStart(dp(12));
        header.addView(title, titleLayout);

        LinearLayout hero = card(content, WINE, 0);
        LinearLayout toggleRow = new LinearLayout(this);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        hero.addView(toggleRow, row(0));
        toggleRow.addView(label("自动上滑", 25, WHITE, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        Switch enabled = new Switch(this);
        enabled.setContentDescription("自动上滑");
        enabled.setMinHeight(dp(48));
        enabled.setChecked(store.enabled());
        enabled.setThumbTintList(switchTint(0xFFFFAFC7, 0xFFF5DCE5));
        enabled.setTrackTintList(switchTint(0xFFA5516B, 0xFF896778));
        toggleRow.addView(enabled);
        enabled.setOnCheckedChangeListener((button, checked) ->
                store.prefs.edit().putBoolean(SettingsStore.ENABLED, checked).apply());

        status = label("", 15, WHITE, true);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        hero.addView(status, row(8));
        hero.addView(label("重启后首次解锁，系统会恢复已启用的服务。", 14, 0xFFF1D8E2, false), row(6));
        hero.addView(action("打开无障碍设置", false, view ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))), row(16));

        LinearLayout timing = card(content, WHITE, BORDER);
        timing.addView(label("滑动节奏", 20, INK, true), row(0));
        LinearLayout fields = new LinearLayout(this);
        timing.addView(fields, row(14));
        first = seconds(fields, "首次等待", 0);
        retry = seconds(fields, "补滑间隔", 12);

        variation = new Switch(this);
        variation.setText("时间浮动 ±10 毫秒");
        variation.setTextColor(INK);
        variation.setTextSize(15);
        variation.setMinHeight(dp(48));
        timing.addView(variation, row(10));

        LinearLayout timingActions = new LinearLayout(this);
        timing.addView(timingActions, row(6));
        timingActions.addView(action("保存参数", true, view -> save()), half(0));
        timingActions.addView(action("恢复默认", false, view -> {
            store.save(SettingsStore.DEFAULTS);
            setInputs(SettingsStore.DEFAULTS);
            Toast.makeText(this, "已恢复默认参数", Toast.LENGTH_SHORT).show();
        }), half(10));
        timing.addView(label("保存后的参数从下一条广告生效。", 13, MUTED, false), row(10));
        setInputs(store.timing());

        LinearLayout tools = card(content, WHITE, BORDER);
        tools.addView(label("更新与诊断", 20, INK, true), row(0));
        updateStatus = label("当前版本 " + currentVersion, 14, MUTED, false);
        updateStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        tools.addView(updateStatus, row(6));
        LinearLayout toolsActions = new LinearLayout(this);
        tools.addView(toolsActions, row(12));
        checkUpdate = action("检查更新", false, view -> {
            if (updateToken == null) askForToken();
            else checkForUpdate();
        });
        toolsActions.addView(checkUpdate, half(0));
        toolsActions.addView(action("复制诊断", false, view -> copyDiagnostics()), half(10));
        installUpdate = action("安装已下载的更新", true, view -> installUpdate());
        tools.addView(installUpdate, row(10));
        refreshInstallButton();
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(statusRefresh);
        refreshInstallButton();
    }

    private void askForToken() {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (Build.VERSION.SDK_INT >= 26) input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setHint("github_pat_…");
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("授权读取 GitHub 更新")
                .setMessage("发布仓库为私有。请输入仅对 skill_hg_ad 开通 Contents: Read-only 的细粒度令牌。令牌仅在当前页面会话使用。")
                .setView(input)
                .setPositiveButton("检查", null)
                .setNeutralButton("浏览器下载", (d, which) -> openBrowser(UpdateClient.RELEASE_PAGE))
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = input.getText().toString().trim();
            if (!value.matches("github_pat_[A-Za-z0-9_]+")) {
                input.setError("请输入 GitHub 细粒度令牌");
                return;
            }
            updateToken = value;
            dialog.dismiss();
            checkForUpdate();
        });
    }

    private void checkForUpdate() {
        String token = updateToken;
        checkUpdate.setEnabled(false);
        updateStatus.setText("正在检查更新…");
        new Thread(() -> {
            try {
                UpdateClient.Release release = UpdateClient.latest(token, currentVersion);
                showUpdateResult(() -> {
                    if (release == null) {
                        updateStatus.setText("当前已是最新版 " + currentVersion);
                        return;
                    }
                    updateStatus.setText("发现新版 " + release.version());
                    new AlertDialog.Builder(this)
                            .setTitle("下载 " + release.version())
                            .setMessage("下载并校验 APK 后，可在首页启动系统安装。")
                            .setPositiveButton("下载 APK", (d, which) -> downloadUpdate(release, token))
                            .setNegativeButton("取消", null)
                            .show();
                });
            } catch (UpdateClient.UpdateException e) {
                showUpdateResult(() -> {
                    updateToken = null;
                    updateStatus.setText(e.getMessage());
                });
            } catch (IOException e) {
                showUpdateResult(() -> updateStatus.setText("连接 GitHub 失败，请稍后重试"));
            }
        }, "hongguo-update-check").start();
    }

    private void downloadUpdate(UpdateClient.Release release, String token) {
        checkUpdate.setEnabled(false);
        installUpdate.setEnabled(false);
        updateStatus.setText("正在下载并校验 " + release.version() + "…");
        var context = getApplicationContext();
        new Thread(() -> {
            try {
                UpdateClient.download(context, release, token);
                showUpdateResult(() -> updateStatus.setText("已下载 " + release.version() + "，可以安装"));
            } catch (UpdateClient.UpdateException e) {
                showUpdateResult(() -> {
                    updateToken = null;
                    updateStatus.setText(e.getMessage());
                });
            } catch (IOException e) {
                showUpdateResult(() -> updateStatus.setText("APK 下载或保存失败，请稍后重试"));
            }
        }, "hongguo-update-download").start();
    }

    private void showUpdateResult(Runnable result) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            checkUpdate.setEnabled(true);
            refreshInstallButton();
            result.run();
        });
    }

    private void refreshInstallButton() {
        installUpdate.setVisibility(UpdateClient.pending(this).isFile() ? View.VISIBLE : View.GONE);
        installUpdate.setEnabled(checkUpdate.isEnabled());
    }

    private void installUpdate() {
        if (!UpdateClient.pending(this).isFile()) {
            refreshInstallButton();
            updateStatus.setText("下载文件已清理，请重新下载");
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                updateStatus.setText("允许安装后，返回并再次点「安装已下载的更新」");
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
                return;
            }
            Uri apk = UpdateApkProvider.uri(this);
            startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(apk, UpdateApkProvider.MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException | SecurityException e) {
            updateStatus.setText("系统安装入口不可用，请通过浏览器下载 APK 安装");
        }
    }

    private void openBrowser(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            updateStatus.setText("系统没有可用的浏览器");
        }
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
        String currentStatus = !granted ? "无障碍服务未开启"
                : SwipeService.connected ? "无障碍服务已连接" : "无障碍服务等待连接";
        if (!currentStatus.contentEquals(status.getText())) status.setText(currentStatus);
    }

    private EditText seconds(LinearLayout fields, String title, int startMargin) {
        LinearLayout group = column();
        fields.addView(group, half(startMargin));
        TextView caption = label(title + "（秒）", 14, MUTED, true);
        group.addView(caption, row(0));
        EditText field = new EditText(this);
        field.setId(View.generateViewId());
        caption.setLabelFor(field.getId());
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        field.setTextColor(INK);
        field.setTextSize(22);
        field.setMinHeight(dp(54));
        field.setPadding(dp(12), dp(5), dp(12), dp(5));
        field.setBackground(rounded(0xFFFFF8FA, 13, BORDER));
        group.addView(field, row(7));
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
                "红果轻滑 %s / Android %d / 红果 %s（%s）\n当前设置 首次 %d ms，补滑 %d ms，时间浮动%s\n",
                currentVersion, Build.VERSION.SDK_INT, version, Page.HONGGUO, timing.first(), timing.retry(),
                timing.variation() ? "开启" : "关闭");
        getSystemService(ClipboardManager.class).setPrimaryClip(
                ClipData.newPlainText("红果轻滑诊断", header + new Diagnostics(this).text()));
        Toast.makeText(this, "诊断已复制", Toast.LENGTH_SHORT).show();
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private LinearLayout card(LinearLayout parent, int color, int stroke) {
        LinearLayout card = column();
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(rounded(color, 24, stroke));
        parent.addView(card, row(14));
        return card;
    }

    private TextView label(String value, int size, int color, boolean emphasized) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (emphasized) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private Button action(String label, boolean primary, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(9), dp(6), dp(9), dp(6));
        button.setStateListAnimator(null);
        button.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled}, new int[0]},
                new int[]{MUTED, primary ? WHITE : ACCENT}));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x30FFFFFF : 0x24942C4A),
                rounded(primary ? ACCENT : BLUSH, 14, 0), null));
        button.setOnClickListener(listener);
        return button;
    }

    private GradientDrawable rounded(int color, int radius, int stroke) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        if (stroke != 0) background.setStroke(dp(1), stroke);
        return background;
    }

    private static ColorStateList switchTint(int checked, int unchecked) {
        return new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked}, new int[0]},
                new int[]{checked, unchecked});
    }

    private LinearLayout.LayoutParams half(int startMargin) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, -2, 1);
        layout.setMarginStart(dp(startMargin));
        return layout;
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
