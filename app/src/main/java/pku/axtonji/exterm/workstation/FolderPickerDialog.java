package pku.axtonji.exterm.workstation;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Environment;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Fluent dark folder picker + terminal profile chooser for "Open Terminal at Location".
 * Supports quick-jump chips (/sdcard, Download, Documents, Pictures, Ubuntu ~, Termux ~),
 * Root-assisted directory browsing, and optional Android system SAF folder picker.
 */
public class FolderPickerDialog {

    public interface Callback {
        void onRequestSystemPicker();
        void onOpenTerminalAt(String path, ShellProfile profile);
    }

    private final Context context;
    private final Typeface fontRegular;
    private final Typeface fontMedium;
    private final Typeface fontBold;
    private final Callback callback;
    private final boolean hasRoot;

    private AlertDialog pickerDialog;
    private EditText pathInput;
    private LinearLayout listContainer;
    private TextView emptyLabel;
    private String currentPath;

    public FolderPickerDialog(
            Context context,
            Typeface fontRegular,
            Typeface fontMedium,
            Typeface fontBold,
            Callback callback
    ) {
        this.context = context;
        this.fontRegular = fontRegular;
        this.fontMedium = fontMedium;
        this.fontBold = fontBold;
        this.callback = callback;
        this.hasRoot = !"/system/bin/sh".equals(ShellProfile.resolveSuBinary());
        File sd = Environment.getExternalStorageDirectory();
        this.currentPath = (sd != null && sd.getAbsolutePath() != null)
                ? sd.getAbsolutePath()
                : "/storage/emulated/0";
    }

    public void show() {
        show(currentPath);
    }

    public void show(String initialPath) {
        if (initialPath != null && !initialPath.trim().isEmpty()) {
            this.currentPath = normalizePath(initialPath.trim());
        }

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(18), dp(20), dp(16));
        card.setBackground(makeCardBg(0xFF1F1F1F, 0xFF363636, 12));

        // Header
        TextView title = new TextView(context);
        title.setText("在指定位置打开终端");
        title.setTextColor(0xFFF5F5F5);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        title.setTypeface(fontBold);
        card.addView(title);

        TextView subtitle = new TextView(context);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        subtitle.setLayoutParams(subLp);
        subtitle.setText("选择目标文件夹后指定终端类型；Ubuntu 与 Termux 均已自动映射 sdcard / Download 目录");
        subtitle.setTextColor(0xFF9EA5B0);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        subtitle.setTypeface(fontRegular);
        card.addView(subtitle);

        // Quick-jump chips
        HorizontalScrollView chipScroll = new HorizontalScrollView(context);
        LinearLayout.LayoutParams chipScrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipScrollLp.topMargin = dp(12);
        chipScroll.setLayoutParams(chipScrollLp);
        chipScroll.setHorizontalScrollBarEnabled(false);

        LinearLayout chipRow = new LinearLayout(context);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        addQuickChip(chipRow, "手机存储", "/storage/emulated/0");
        addQuickChip(chipRow, "Download", "/storage/emulated/0/Download");
        addQuickChip(chipRow, "Documents", "/storage/emulated/0/Documents");
        addQuickChip(chipRow, "Pictures", "/storage/emulated/0/Pictures");
        if (hasRoot) {
            addQuickChip(chipRow, "Ubuntu ~", "/root");
            addQuickChip(chipRow, "Termux ~", "/data/data/com.termux/files/home");
        }
        chipScroll.addView(chipRow);
        card.addView(chipScroll);

        // Path bar + Up button + Go button
        LinearLayout pathRow = new LinearLayout(context);
        LinearLayout.LayoutParams pathRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pathRowLp.topMargin = dp(10);
        pathRow.setLayoutParams(pathRowLp);
        pathRow.setOrientation(LinearLayout.HORIZONTAL);
        pathRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView btnUp = makeSmallBtn("上级");
        btnUp.setOnClickListener(v -> navigateUp());
        pathRow.addView(btnUp);

        pathInput = new EditText(context);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        inputLp.setMarginStart(dp(6));
        inputLp.setMarginEnd(dp(6));
        pathInput.setLayoutParams(inputLp);
        pathInput.setSingleLine(true);
        pathInput.setTextColor(0xFFF0F0F0);
        pathInput.setHintTextColor(0xFF7A828E);
        pathInput.setHint("输入或浏览文件夹路径");
        pathInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        pathInput.setTypeface(fontRegular);
        pathInput.setPadding(dp(10), 0, dp(10), 0);
        pathInput.setBackground(makeCardBg(0xFF141414, 0xFF3A3A3A, 6));
        pathInput.setText(currentPath);
        pathRow.addView(pathInput);

        TextView btnGo = makeSmallBtn("前往");
        btnGo.setOnClickListener(v -> {
            String typed = pathInput.getText().toString().trim();
            if (!typed.isEmpty()) {
                loadDirectory(normalizePath(typed));
            }
        });
        pathRow.addView(btnGo);
        card.addView(pathRow);

        // Folder list container
        ScrollView listScroll = new ScrollView(context);
        LinearLayout.LayoutParams listScrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(250));
        listScrollLp.topMargin = dp(10);
        listScroll.setLayoutParams(listScrollLp);
        listScroll.setBackground(makeCardBg(0xFF161616, 0xFF2D2D2D, 8));
        listScroll.setPadding(dp(6), dp(6), dp(6), dp(6));

        listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listScroll.addView(listContainer);
        card.addView(listScroll);

        emptyLabel = new TextView(context);
        emptyLabel.setTextColor(0xFF8C94A0);
        emptyLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        emptyLabel.setTypeface(fontRegular);
        emptyLabel.setPadding(dp(10), dp(14), dp(10), dp(14));
        emptyLabel.setGravity(Gravity.CENTER);

        // Bottom actions: System Picker | Cancel | Next: Choose Terminal
        LinearLayout btnRow = new LinearLayout(context);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(14);
        btnRow.setLayoutParams(btnRowLp);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView btnSys = makeActionBtn("系统选择器", false);
        btnSys.setOnClickListener(v -> {
            if (pickerDialog != null) pickerDialog.dismiss();
            if (callback != null) callback.onRequestSystemPicker();
        });
        btnRow.addView(btnSys);

        View spacer = new View(context);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        btnRow.addView(spacer);

        TextView btnCancel = makeActionBtn("取消", false);
        btnCancel.setOnClickListener(v -> {
            if (pickerDialog != null) pickerDialog.dismiss();
        });
        btnRow.addView(btnCancel);

        TextView btnNext = makeActionBtn("选择此目录", true);
        LinearLayout.LayoutParams nextLp = (LinearLayout.LayoutParams) btnNext.getLayoutParams();
        nextLp.setMarginStart(dp(8));
        btnNext.setOnClickListener(v -> {
            String selected = pathInput.getText().toString().trim();
            if (selected.isEmpty()) selected = currentPath;
            selected = normalizePath(selected);
            if (pickerDialog != null) pickerDialog.dismiss();
            showProfileChooser(selected);
        });
        btnRow.addView(btnNext);
        card.addView(btnRow);

        pickerDialog = new AlertDialog.Builder(context)
                .setView(card)
                .create();
        if (pickerDialog.getWindow() != null) {
            pickerDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        pickerDialog.show();

        loadDirectory(currentPath);
    }

    /**
     * Step 2: After selecting a folder (from in-app browser or system SAF picker),
     * let the user pick which terminal profile to launch there.
     */
    public void showProfileChooser(String selectedPath) {
        String cleanPath = normalizePath(selectedPath);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(18), dp(20), dp(16));
        card.setBackground(makeCardBg(0xFF1F1F1F, 0xFF363636, 12));

        TextView title = new TextView(context);
        title.setText("选择要启动的终端类型");
        title.setTextColor(0xFFF5F5F5);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        title.setTypeface(fontBold);
        card.addView(title);

        TextView pathBadge = new TextView(context);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = dp(8);
        pathBadge.setLayoutParams(pbLp);
        pathBadge.setPadding(dp(10), dp(8), dp(10), dp(8));
        pathBadge.setBackground(makeCardBg(0xFF141414, 0xFF303842, 8));
        pathBadge.setText("已选位置：" + cleanPath);
        pathBadge.setTextColor(0xFF8DD8FF);
        pathBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        pathBadge.setTypeface(fontMedium);
        card.addView(pathBadge);

        AlertDialog profileDialog = new AlertDialog.Builder(context)
                .setView(card)
                .create();
        if (profileDialog.getWindow() != null) {
            profileDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        addProfileOption(card, profileDialog, cleanPath, ShellProfile.UBUNTU_CHROOT,
                "Ubuntu 24.04",
                "映射目录：" + ShellProfile.mapPathForUbuntu(cleanPath));
        addProfileOption(card, profileDialog, cleanPath, ShellProfile.CLAUDE_DIRECT,
                "Claude Code",
                "在该目录直接启动 claude（" + ShellProfile.mapPathForUbuntu(cleanPath) + "）");
        addProfileOption(card, profileDialog, cleanPath, ShellProfile.TERMUX_NATIVE,
                "Termux",
                "映射目录：" + ShellProfile.mapPathForHost(cleanPath));
        addProfileOption(card, profileDialog, cleanPath, ShellProfile.ANDROID_ROOT,
                "Android Shell",
                "映射目录：" + ShellProfile.mapPathForHost(cleanPath));

        LinearLayout footer = new LinearLayout(context);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(14);
        footer.setLayoutParams(fLp);
        footer.setGravity(Gravity.END);

        TextView btnBack = makeActionBtn("重选目录", false);
        btnBack.setOnClickListener(v -> {
            profileDialog.dismiss();
            show(cleanPath);
        });
        footer.addView(btnBack);

        TextView btnClose = makeActionBtn("取消", false);
        LinearLayout.LayoutParams cLp = (LinearLayout.LayoutParams) btnClose.getLayoutParams();
        cLp.setMarginStart(dp(8));
        btnClose.setOnClickListener(v -> profileDialog.dismiss());
        footer.addView(btnClose);
        card.addView(footer);

        profileDialog.show();
    }

    private void addProfileOption(
            LinearLayout parent,
            AlertDialog dialog,
            String selectedPath,
            ShellProfile profile,
            String name,
            String detail
    ) {
        LinearLayout item = new LinearLayout(context);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        item.setLayoutParams(lp);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(dp(14), dp(11), dp(14), dp(11));
        item.setBackground(makeCardBg(0xFF282A2F, 0xFF3C4048, 8));

        TextView tvName = new TextView(context);
        tvName.setText(name);
        tvName.setTextColor(0xFFF5F5F5);
        tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tvName.setTypeface(fontMedium);
        item.addView(tvName);

        TextView tvDetail = new TextView(context);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(2);
        tvDetail.setLayoutParams(dLp);
        tvDetail.setText(detail);
        tvDetail.setTextColor(0xFF9EA5B0);
        tvDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvDetail.setTypeface(fontRegular);
        tvDetail.setSingleLine(true);
        tvDetail.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        item.addView(tvDetail);

        item.setOnClickListener(v -> {
            dialog.dismiss();
            if (callback != null) {
                callback.onOpenTerminalAt(selectedPath, profile);
            }
        });
        parent.addView(item);
    }

    private void addQuickChip(LinearLayout parent, String label, String targetPath) {
        TextView chip = new TextView(context);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        lp.setMarginEnd(dp(6));
        chip.setLayoutParams(lp);
        chip.setPadding(dp(12), 0, dp(12), 0);
        chip.setGravity(Gravity.CENTER);
        chip.setText(label);
        chip.setTextColor(0xFFE6ECF5);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        chip.setTypeface(fontMedium);
        chip.setBackground(makeCardBg(0xFF2B313B, 0xFF414C5C, 15));
        chip.setOnClickListener(v -> loadDirectory(targetPath));
        parent.addView(chip);
    }

    private void navigateUp() {
        if (currentPath == null || "/".equals(currentPath)) return;
        File f = new File(currentPath);
        String parent = f.getParent();
        if (parent == null || parent.isEmpty()) parent = "/";
        loadDirectory(parent);
    }

    private void loadDirectory(String path) {
        currentPath = normalizePath(path);
        if (pathInput != null) {
            pathInput.setText(currentPath);
            pathInput.setSelection(currentPath.length());
        }
        listContainer.removeAllViews();
        emptyLabel.setText("正在读取目录...");
        listContainer.addView(emptyLabel);

        new Thread(() -> {
            List<String> subdirs = listSubdirectories(currentPath);
            listContainer.post(() -> renderSubdirectories(subdirs));
        }).start();
    }

    private void renderSubdirectories(List<String> subdirs) {
        listContainer.removeAllViews();
        if (subdirs.isEmpty()) {
            emptyLabel.setText("此目录没有子文件夹（或无权限列出），仍可直接点击「选择此目录」或使用「系统选择器」");
            listContainer.addView(emptyLabel);
            return;
        }
        for (String name : subdirs) {
            LinearLayout row = new LinearLayout(context);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
            lp.bottomMargin = dp(3);
            row.setLayoutParams(lp);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), 0, dp(10), 0);
            row.setBackground(makeCardBg(0xFF222428, 0xFF2D3036, 6));

            TextView icon = new TextView(context);
            icon.setText("📁");
            icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            icon.setPadding(0, 0, dp(8), 0);
            row.addView(icon);

            TextView tv = new TextView(context);
            tv.setText(name);
            tv.setTextColor(0xFFECEFF4);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            tv.setTypeface(fontRegular);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(tv);

            final String nextPath = "/".equals(currentPath)
                    ? "/" + name
                    : currentPath + "/" + name;
            row.setOnClickListener(v -> loadDirectory(nextPath));
            listContainer.addView(row);
        }
    }

    private List<String> listSubdirectories(String dirPath) {
        List<String> result = new ArrayList<>();

        // 1. Try direct Java File listing first (fast for accessible /sdcard dirs)
        String hostBrowsePath = resolveHostBrowsePath(dirPath);
        File dir = new File(hostBrowsePath);
        File[] files = dir.listFiles();
        if (files != null && files.length > 0) {
            for (File f : files) {
                if (f.isDirectory() && !f.getName().startsWith(".")) {
                    result.add(f.getName());
                }
            }
            if (!result.isEmpty()) {
                Collections.sort(result, String::compareToIgnoreCase);
                return result;
            }
        }

        // 2. Fall back to Root listing (works for /sdcard, /root inside Ubuntu, /data/data/com.termux, etc.)
        if (hasRoot) {
            String su = ShellProfile.resolveSuBinary();
            String escaped = hostBrowsePath.replace("'", "'\\''");
            String cmd = "cd '" + escaped + "' 2>/dev/null && ls -1Ap 2>/dev/null | grep '/$' | sed 's:/$::'";
            Process proc = null;
            try {
                proc = new ProcessBuilder(su, "-mm", "-c", cmd).redirectErrorStream(false).start();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        String trimmed = line.trim();
                        if (!trimmed.isEmpty() && !trimmed.startsWith(".")) {
                            result.add(trimmed);
                        }
                    }
                }
                proc.waitFor();
            } catch (Exception ignored) {
            } finally {
                if (proc != null) proc.destroy();
            }
        }

        Collections.sort(result, String::compareToIgnoreCase);
        return result;
    }

    /**
     * If user clicks the "Ubuntu ~" quick chip (/root), browse the real Ubuntu rootfs /root on host.
     */
    private String resolveHostBrowsePath(String logicalPath) {
        if ("/root".equals(logicalPath) || logicalPath.startsWith("/root/")) {
            String rootfs = ShellProfile.UBUNTU_ROOTFS;
            if (!new File(rootfs + "/bin/bash").exists()
                    && new File(ShellProfile.UBUNTU_ROOTFS_FALLBACK + "/bin/bash").exists()) {
                rootfs = ShellProfile.UBUNTU_ROOTFS_FALLBACK;
            }
            return rootfs + logicalPath;
        }
        if ("/sdcard".equals(logicalPath)) {
            return "/storage/emulated/0";
        }
        if (logicalPath.startsWith("/sdcard/")) {
            return "/storage/emulated/0" + logicalPath.substring("/sdcard".length());
        }
        return logicalPath;
    }

    public static String normalizePath(String p) {
        if (p == null || p.isEmpty()) return "/storage/emulated/0";
        String out = p.trim();
        while (out.length() > 1 && out.endsWith("/")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    private TextView makeSmallBtn(String label) {
        TextView btn = new TextView(context);
        btn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        btn.setPadding(dp(12), 0, dp(12), 0);
        btn.setGravity(Gravity.CENTER);
        btn.setText(label);
        btn.setTextColor(0xFFF0F0F0);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        btn.setTypeface(fontMedium);
        btn.setBackground(makeCardBg(0xFF303238, 0xFF454850, 6));
        return btn;
    }

    private TextView makeActionBtn(String label, boolean primary) {
        TextView btn = new TextView(context);
        btn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        btn.setMinWidth(dp(74));
        btn.setPadding(dp(14), 0, dp(14), 0);
        btn.setGravity(Gravity.CENTER);
        btn.setText(label);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        btn.setTypeface(fontMedium);
        if (primary) {
            btn.setTextColor(0xFF001E2C);
            btn.setBackground(makeCardBg(0xFF60CDFF, 0xFF60CDFF, 6));
        } else {
            btn.setTextColor(0xFFF0F0F0);
            btn.setBackground(makeCardBg(0xFF333333, 0xFF474747, 6));
        }
        return btn;
    }

    private GradientDrawable makeCardBg(int fill, int stroke, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radiusDp));
        gd.setStroke(dp(1), stroke);
        return gd;
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
