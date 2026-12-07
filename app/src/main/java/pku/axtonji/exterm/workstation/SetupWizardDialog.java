package pku.axtonji.exterm.workstation;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SetupWizardDialog {

    public interface Callback {
        void onStartAutoProvision(String title, String script, boolean useRoot);
        void onOpenCcSwitch();
    }

    private static final String PREFS_NAME = "exterm_prefs";
    private static final String KEY_MIRROR = "mirror_preset";

    private final Activity activity;
    private final Typeface fontRegular;
    private final Typeface fontMedium;
    private final Typeface fontBold;
    private final Callback callback;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final SharedPreferences prefs;

    private EnvironmentProvisioner.MirrorPreset selectedMirror;
    private EnvironmentProvisioner.EnvStatus currentStatus;

    private AlertDialog dialog;
    private TextView dotRoot, statusRoot;
    private TextView dotTermux, statusTermux;
    private TextView dotUbuntu, statusUbuntu;
    private TextView dotClaude, statusClaude;
    private TextView modeBanner;
    private TextView downloadProgressText;
    private LinearLayout mirrorChipsRow;
    private EditText inputBaseUrl, inputApiKey, inputModel;
    private TextView btnPrimary, btnSecondary, btnTermuxApk;

    public SetupWizardDialog(
            Activity activity,
            Typeface fontRegular,
            Typeface fontMedium,
            Typeface fontBold,
            Callback callback
    ) {
        this.activity = activity;
        this.fontRegular = fontRegular;
        this.fontMedium = fontMedium;
        this.fontBold = fontBold;
        this.callback = callback;
        this.prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.selectedMirror = EnvironmentProvisioner.MirrorPreset.fromId(
                prefs.getString(KEY_MIRROR, EnvironmentProvisioner.MirrorPreset.TUNA.id)
        );
    }

    public void show() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(20), dp(22), dp(16));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(0xFF242424);
        cardBg.setCornerRadius(dp(12));
        cardBg.setStroke(dp(1), 0xFF3A3A3A);
        card.setBackground(cardBg);

        // Header
        TextView title = new TextView(activity);
        title.setText("环境配置");
        title.setTextColor(0xFFF5F5F5);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        title.setTypeface(fontBold);
        card.addView(title);

        TextView subtitle = new TextView(activity);
        subtitle.setText("一键检测并补全 Termux、Ubuntu 24.04 与 Claude Code");
        subtitle.setTextColor(0xFFA8A8A8);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        subtitle.setTypeface(fontRegular);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        subtitle.setLayoutParams(subLp);
        card.addView(subtitle);

        // Scrollable content body
        ScrollView scroll = new ScrollView(activity);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scrollLp.topMargin = dp(14);
        scroll.setLayoutParams(scrollLp);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        card.addView(scroll);

        // 1. Live Environment Probe Card
        LinearLayout statusBox = createSectionBox();
        TextView[] rRoot = addStatusRow(statusBox, "Root 权限", "检测中...");
        dotRoot = rRoot[0];
        statusRoot = rRoot[1];
        TextView[] rTermux = addStatusRow(statusBox, "Termux", "检测中...");
        dotTermux = rTermux[0];
        statusTermux = rTermux[1];
        TextView[] rUbuntu = addStatusRow(statusBox, "Ubuntu 24.04", "检测中...");
        dotUbuntu = rUbuntu[0];
        statusUbuntu = rUbuntu[1];
        TextView[] rClaude = addStatusRow(statusBox, "Claude Code", "检测中...");
        dotClaude = rClaude[0];
        statusClaude = rClaude[1];
        body.addView(statusBox);

        // Mode hint banner
        modeBanner = new TextView(activity);
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bannerLp.topMargin = dp(10);
        modeBanner.setLayoutParams(bannerLp);
        modeBanner.setPadding(dp(12), dp(9), dp(12), dp(9));
        modeBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        modeBanner.setTypeface(fontRegular);
        modeBanner.setLineSpacing(dp(2), 1.0f);
        modeBanner.setVisibility(View.GONE);
        body.addView(modeBanner);

        // 2. Mirror Selection Section
        TextView mirrorLabel = createSectionLabel("镜像源（Ubuntu / APT / PyPI / npm）");
        body.addView(mirrorLabel);

        mirrorChipsRow = new LinearLayout(activity);
        mirrorChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipsLp.topMargin = dp(8);
        mirrorChipsRow.setLayoutParams(chipsLp);
        renderMirrorChips();
        body.addView(mirrorChipsRow);

        // 3. Optional API Config Section
        TextView apiLabel = createSectionLabel("Claude API 配置（可选，留空保留现有配置）");
        body.addView(apiLabel);

        inputBaseUrl = createInput("API 地址（例如 https://api.example.com）", false);
        body.addView(inputBaseUrl);

        inputApiKey = createInput("API Key（可选）", true);
        body.addView(inputApiKey);

        inputModel = createInput("默认模型（可选，例如 claude-opus-5.5）", false);
        body.addView(inputModel);

        // Download progress text (hidden unless downloading Termux APK)
        downloadProgressText = new TextView(activity);
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        progLp.topMargin = dp(10);
        downloadProgressText.setLayoutParams(progLp);
        downloadProgressText.setTextColor(0xFF60CDFF);
        downloadProgressText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        downloadProgressText.setTypeface(fontMedium);
        downloadProgressText.setVisibility(View.GONE);
        body.addView(downloadProgressText);

        // Bottom Action Bar
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actLp.topMargin = dp(16);
        actions.setLayoutParams(actLp);

        TextView btnClose = createActionBtn("关闭", false);
        btnClose.setOnClickListener(v -> dismiss());
        actions.addView(btnClose);

        TextView btnRoutes = createActionBtn("线路管理", false);
        ((LinearLayout.LayoutParams) btnRoutes.getLayoutParams()).setMarginStart(dp(8));
        btnRoutes.setOnClickListener(v -> {
            dismiss();
            if (callback != null) callback.onOpenCcSwitch();
        });
        actions.addView(btnRoutes);

        btnTermuxApk = createActionBtn("安装 Termux", false);
        ((LinearLayout.LayoutParams) btnTermuxApk.getLayoutParams()).setMarginStart(dp(8));
        btnTermuxApk.setVisibility(View.GONE);
        btnTermuxApk.setOnClickListener(v -> downloadAndInstallTermuxApk());
        actions.addView(btnTermuxApk);

        btnSecondary = createActionBtn("请求 Root", false);
        ((LinearLayout.LayoutParams) btnSecondary.getLayoutParams()).setMarginStart(dp(8));
        btnSecondary.setVisibility(View.GONE);
        btnSecondary.setOnClickListener(v -> runProbe(true));
        actions.addView(btnSecondary);

        btnPrimary = createActionBtn("一键全自动配置", true);
        ((LinearLayout.LayoutParams) btnPrimary.getLayoutParams()).setMarginStart(dp(8));
        btnPrimary.setOnClickListener(v -> onPrimaryActionClicked());
        actions.addView(btnPrimary);

        card.addView(actions);

        dialog = new AlertDialog.Builder(activity)
                .setView(card)
                .create();
        dialog.setOnDismissListener(d -> executor.shutdownNow());
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        dialog.show();

        // Trigger initial probe (will request root if su exists, or silently degrade if no root)
        runProbe(true);
    }

    private void dismiss() {
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    private void runProbe(boolean allowSuPrompt) {
        statusRoot.setText("检测中...");
        statusTermux.setText("检测中...");
        statusUbuntu.setText("检测中...");
        statusClaude.setText("检测中...");

        executor.execute(() -> {
            EnvironmentProvisioner.EnvStatus st = EnvironmentProvisioner.probe(activity, allowSuPrompt);
            mainHandler.post(() -> applyStatusToUi(st));
        });
    }

    private void applyStatusToUi(EnvironmentProvisioner.EnvStatus st) {
        this.currentStatus = st;

        // 1. Root
        if (st.rootGranted) {
            setDot(dotRoot, 0xFF34D399);
            statusRoot.setText("已授权（Root chroot 模式）");
            statusRoot.setTextColor(0xFF9EF0C7);
        } else if (st.suBinaryFound) {
            setDot(dotRoot, 0xFFF59E0B);
            statusRoot.setText("未授权（可请求或降级运行）");
            statusRoot.setTextColor(0xFFFCD34D);
        } else {
            setDot(dotRoot, 0xFFF59E0B);
            statusRoot.setText("未检测到 Root（免 Root 降级模式）");
            statusRoot.setTextColor(0xFFFCD34D);
        }

        // 2. Termux
        if (st.termuxInstalled) {
            setDot(dotTermux, 0xFF34D399);
            String ver = st.termuxVersion.isEmpty() ? "" : (" v" + st.termuxVersion);
            statusTermux.setText("已安装" + ver);
            statusTermux.setTextColor(0xFF9EF0C7);
        } else {
            setDot(dotTermux, 0xFFF59E0B);
            statusTermux.setText("未安装（可一键自动下载安装）");
            statusTermux.setTextColor(0xFFFCD34D);
        }

        // 3. Ubuntu
        if (st.ubuntuInstalled) {
            setDot(dotUbuntu, 0xFF34D399);
            statusUbuntu.setText("已就绪");
            statusUbuntu.setTextColor(0xFF9EF0C7);
        } else if (st.rootGranted) {
            setDot(dotUbuntu, 0xFFF59E0B);
            statusUbuntu.setText("未安装（一键从镜像拉取）");
            statusUbuntu.setTextColor(0xFFFCD34D);
        } else {
            setDot(dotUbuntu, 0xFF9CA3AF);
            statusUbuntu.setText("免 Root 模式需通过 Termux proot 安装");
            statusUbuntu.setTextColor(0xFFB8B8B8);
        }

        // 4. Claude Code
        if (st.claudeInstalled) {
            setDot(dotClaude, 0xFF34D399);
            statusClaude.setText(st.claudeConfigured ? "已安装（已配置 API）" : "已安装（待配置或登录）");
            statusClaude.setTextColor(0xFF9EF0C7);
        } else if (st.rootGranted) {
            setDot(dotClaude, 0xFFF59E0B);
            statusClaude.setText("未安装（将自动随 Node.js 安装）");
            statusClaude.setTextColor(0xFFFCD34D);
        } else {
            setDot(dotClaude, 0xFF9CA3AF);
            statusClaude.setText("将随免 Root 脚本自动安装");
            statusClaude.setTextColor(0xFFB8B8B8);
        }

        // Banner & Buttons
        modeBanner.setVisibility(View.VISIBLE);
        GradientDrawable bannerBg = new GradientDrawable();
        bannerBg.setCornerRadius(dp(8));
        if (st.rootGranted) {
            bannerBg.setColor(0xFF172B24);
            bannerBg.setStroke(dp(1), 0xFF285947);
            modeBanner.setBackground(bannerBg);
            modeBanner.setTextColor(0xFFB7F3D8);
            if (st.isFullyReady()) {
                modeBanner.setText("当前环境已完整就绪。如需更新镜像、补装组件或写入新 API 凭据，可直接点击右侧按钮。");
                btnPrimary.setText("应用并更新配置");
            } else {
                modeBanner.setText("已获得 Root 权限，点击“一键全自动配置”将在终端中自动补全全部缺失组件（已装项自动跳过）。");
                btnPrimary.setText("一键全自动配置");
            }
            btnSecondary.setVisibility(View.GONE);
            btnTermuxApk.setVisibility(View.GONE);
        } else {
            bannerBg.setColor(0xFF2E2414);
            bannerBg.setStroke(dp(1), 0xFF5C4520);
            modeBanner.setBackground(bannerBg);
            modeBanner.setTextColor(0xFFFDE68A);
            modeBanner.setText("当前为免 Root 降级模式：可先安装官方 Termux，再点“免 Root 一键配置”自动复制脚本并拉起 Termux，粘贴回车即可自动装好 Ubuntu 与 Claude Code。");
            btnSecondary.setVisibility(st.suBinaryFound ? View.VISIBLE : View.GONE);
            btnTermuxApk.setVisibility(st.termuxInstalled ? View.GONE : View.VISIBLE);
            btnPrimary.setText(st.termuxInstalled ? "免 Root 一键配置" : "复制配置并引导");
        }
    }

    private void onPrimaryActionClicked() {
        String apiUrl = inputBaseUrl.getText().toString().trim();
        String apiKey = inputApiKey.getText().toString().trim();
        String model = inputModel.getText().toString().trim();

        if (currentStatus != null && currentStatus.rootGranted) {
            String script = EnvironmentProvisioner.buildRootAutoSetupScript(
                    selectedMirror,
                    !currentStatus.termuxInstalled,
                    apiUrl,
                    apiKey,
                    model
            );
            dismiss();
            if (callback != null) {
                callback.onStartAutoProvision("环境配置", script, true);
            }
            return;
        }

        // Non-Root degraded flow
        String nonRootScript = EnvironmentProvisioner.buildNonRootTermuxScript(
                selectedMirror, apiUrl, apiKey, model
        );
        ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("ExTerm Setup", nonRootScript));
        }

        if (currentStatus != null && currentStatus.termuxInstalled) {
            Toast.makeText(activity, "已复制免 Root 安装命令，请在 Termux 中长按粘贴并回车", Toast.LENGTH_LONG).show();
            Intent launchTermux = activity.getPackageManager().getLaunchIntentForPackage(EnvironmentProvisioner.TERMUX_PKG);
            if (launchTermux != null) {
                dismiss();
                activity.startActivity(launchTermux);
            }
        } else {
            Toast.makeText(activity, "已复制配置命令，正在为你下载官方 Termux 安装包", Toast.LENGTH_LONG).show();
            downloadAndInstallTermuxApk();
        }
    }

    private void downloadAndInstallTermuxApk() {
        downloadProgressText.setVisibility(View.VISIBLE);
        downloadProgressText.setText("正在下载 Termux 官方 ARM64 安装包...");
        btnTermuxApk.setEnabled(false);

        executor.execute(() -> {
            String[] urls = selectedMirror.useChinaApkMirror
                    ? new String[]{EnvironmentProvisioner.TERMUX_APK_MIRROR, EnvironmentProvisioner.TERMUX_APK_GITHUB}
                    : new String[]{EnvironmentProvisioner.TERMUX_APK_GITHUB, EnvironmentProvisioner.TERMUX_APK_MIRROR};

            File outFile = new File(activity.getCacheDir(), "termux-arm64.apk");
            boolean ok = false;
            for (String urlStr : urls) {
                if (downloadToFile(urlStr, outFile)) {
                    ok = true;
                    break;
                }
            }

            final boolean success = ok;
            mainHandler.post(() -> {
                btnTermuxApk.setEnabled(true);
                if (success) {
                    downloadProgressText.setText("下载完成，正在拉起系统安装器...");
                    launchApkInstaller(outFile);
                } else {
                    downloadProgressText.setText("下载失败，请切换镜像源或检查网络后重试");
                }
            });
        });
    }

    private boolean downloadToFile(String urlStr, File outFile) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return false;

            long total = conn.getContentLengthLong();
            long downloaded = 0;
            byte[] buf = new byte[16384];
            try (InputStream is = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(outFile)) {
                int n;
                long lastUi = 0;
                while ((n = is.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                    downloaded += n;
                    long now = System.currentTimeMillis();
                    if (now - lastUi > 250) {
                        lastUi = now;
                        final long dl = downloaded;
                        final long tot = total;
                        mainHandler.post(() -> {
                            if (tot > 0) {
                                int pct = (int) ((dl * 100L) / tot);
                                downloadProgressText.setText("正在下载 Termux (" + pct + "%)...");
                            } else {
                                downloadProgressText.setText("正在下载 Termux (" + (dl / 1024 / 1024) + " MB)...");
                            }
                        });
                    }
                }
            }
            return outFile.length() > 1024 * 1024;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void launchApkInstaller(File apkFile) {
        try {
            Uri uri = FileProvider.getUriForFile(
                    activity,
                    activity.getPackageName() + ".fileprovider",
                    apkFile
            );
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, "无法打开安装器，请授予“安装未知应用”权限", Toast.LENGTH_LONG).show();
        }
    }

    private void renderMirrorChips() {
        mirrorChipsRow.removeAllViews();
        String[] shortNames = new String[]{"清华 TUNA", "中科大", "阿里云", "官方源"};
        EnvironmentProvisioner.MirrorPreset[] presets = EnvironmentProvisioner.MirrorPreset.values();
        for (int i = 0; i < presets.length; i++) {
            final EnvironmentProvisioner.MirrorPreset preset = presets[i];
            boolean selected = preset == selectedMirror;

            TextView chip = new TextView(activity);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1f);
            if (i > 0) lp.setMarginStart(dp(6));
            chip.setLayoutParams(lp);
            chip.setGravity(Gravity.CENTER);
            chip.setText(shortNames[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            chip.setTypeface(selected ? fontMedium : fontRegular);

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(6));
            if (selected) {
                bg.setColor(0xFF60CDFF);
                chip.setTextColor(0xFF001E2C);
            } else {
                bg.setColor(0xFF1B1B1B);
                bg.setStroke(dp(1), 0xFF3A3A3A);
                chip.setTextColor(0xFFD6D6D6);
            }
            chip.setBackground(bg);
            chip.setOnClickListener(v -> {
                selectedMirror = preset;
                prefs.edit().putString(KEY_MIRROR, preset.id).apply();
                renderMirrorChips();
            });
            mirrorChipsRow.addView(chip);
        }
    }

    private LinearLayout createSectionBox() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1A1A1A);
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(1), 0xFF323232);
        box.setBackground(bg);
        return box;
    }

    private TextView[] addStatusRow(LinearLayout parent, String label, String initialVal) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));

        TextView dot = new TextView(activity);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotLp.setMarginEnd(dp(10));
        dot.setLayoutParams(dotLp);
        setDot(dot, 0xFF6B7280);
        row.addView(dot);

        TextView name = new TextView(activity);
        name.setText(label);
        name.setTextColor(0xFFEAEAEA);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        name.setTypeface(fontMedium);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT);
        name.setLayoutParams(nameLp);
        row.addView(name);

        TextView val = new TextView(activity);
        val.setText(initialVal);
        val.setTextColor(0xFFA0A0A0);
        val.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        val.setTypeface(fontRegular);
        LinearLayout.LayoutParams valLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        val.setLayoutParams(valLp);
        row.addView(val);

        parent.addView(row);
        return new TextView[]{dot, val};
    }

    private void setDot(TextView dot, int color) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(color);
        dot.setBackground(gd);
    }

    private TextView createSectionLabel(String text) {
        TextView tv = new TextView(activity);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        tv.setLayoutParams(lp);
        tv.setText(text);
        tv.setTextColor(0xFFC8C8C8);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(fontMedium);
        return tv;
    }

    private EditText createInput(String hint, boolean password) {
        EditText et = new EditText(activity);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        lp.topMargin = dp(8);
        et.setLayoutParams(lp);
        et.setPadding(dp(12), 0, dp(12), 0);
        et.setHint(hint);
        et.setHintTextColor(0xFF767676);
        et.setTextColor(0xFFF3F3F3);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        et.setTypeface(fontRegular);
        et.setSingleLine(true);
        if (password) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1A1A1A);
        bg.setCornerRadius(dp(6));
        bg.setStroke(dp(1), 0xFF383838);
        et.setBackground(bg);
        return et;
    }

    private TextView createActionBtn(String label, boolean primary) {
        TextView btn = new TextView(activity);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        btn.setLayoutParams(lp);
        btn.setMinWidth(dp(68));
        btn.setPadding(dp(14), 0, dp(14), 0);
        btn.setGravity(Gravity.CENTER);
        btn.setText(label);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        btn.setTypeface(fontMedium);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(6));
        if (primary) {
            bg.setColor(0xFF60CDFF);
            btn.setTextColor(0xFF001E2C);
        } else {
            bg.setColor(0xFF333333);
            bg.setStroke(dp(1), 0xFF474747);
            btn.setTextColor(0xFFF0F0F0);
        }
        btn.setBackground(bg);
        return btn;
    }

    private int dp(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }
}
