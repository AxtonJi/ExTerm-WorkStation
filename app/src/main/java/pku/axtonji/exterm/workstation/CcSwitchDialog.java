package pku.axtonji.exterm.workstation;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CcSwitchDialog {

    private final Activity activity;
    private final Typeface fontRegular;
    private final Typeface fontMedium;
    private final Typeface fontBold;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newCachedThreadPool();

    private AlertDialog dialog;
    private CcSwitchStore.RouterConfig config = new CcSwitchStore.RouterConfig();

    private TextView routerDot;
    private TextView routerStatusText;
    private TextView btnRestartRouter;
    private TextView modeHybridBtn;
    private TextView modeDirectBtn;
    private LinearLayout hybridSlotsCard;
    private TextView slotOpusVal;
    private TextView slotSonnetVal;
    private TextView slotHaikuVal;
    private LinearLayout providersContainer;
    private TextView btnApply;

    public CcSwitchDialog(
            Activity activity,
            Typeface fontRegular,
            Typeface fontMedium,
            Typeface fontBold
    ) {
        this.activity = activity;
        this.fontRegular = fontRegular;
        this.fontMedium = fontMedium;
        this.fontBold = fontBold;
    }

    public void show() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(18), dp(20), dp(14));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(0xFF242424);
        cardBg.setCornerRadius(dp(12));
        cardBg.setStroke(dp(1), 0xFF3A3A3A);
        card.setBackground(cardBg);

        // Header row
        LinearLayout headerRow = new LinearLayout(activity);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(activity);
        title.setText("Claude 线路管理");
        title.setTextColor(0xFFF5F5F5);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        title.setTypeface(fontBold);
        titleCol.addView(title);

        TextView sub = new TextView(activity);
        sub.setText("内置 CC Switch 引擎：多厂商切换、混合路由与延迟测试");
        sub.setTextColor(0xFFA8A8A8);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        sub.setTypeface(fontRegular);
        titleCol.addView(sub);
        headerRow.addView(titleCol);

        TextView btnAdd = createChipBtn("+ 添加", true);
        btnAdd.setOnClickListener(v -> showEditProviderDialog(null));
        headerRow.addView(btnAdd);
        card.addView(headerRow);

        // Router status strip
        LinearLayout statusBar = createBox();
        statusBar.setOrientation(LinearLayout.HORIZONTAL);
        statusBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = dp(12);
        statusBar.setLayoutParams(sbLp);

        routerDot = new TextView(activity);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotLp.setMarginEnd(dp(8));
        routerDot.setLayoutParams(dotLp);
        setDot(routerDot, 0xFF6B7280);
        statusBar.addView(routerDot);

        routerStatusText = new TextView(activity);
        routerStatusText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        routerStatusText.setText("正在检测本地混合路由...");
        routerStatusText.setTextColor(0xFFD6D6D6);
        routerStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        routerStatusText.setTypeface(fontRegular);
        statusBar.addView(routerStatusText);

        btnRestartRouter = createMiniBtn("重启路由");
        btnRestartRouter.setOnClickListener(v -> restartRouterAsync());
        statusBar.addView(btnRestartRouter);
        card.addView(statusBar);

        // Scrollable content
        ScrollView scroll = new ScrollView(activity);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(370));
        scrollLp.topMargin = dp(10);
        scroll.setLayoutParams(scrollLp);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        card.addView(scroll);

        // Mode toggle (Hybrid vs Direct)
        LinearLayout modeRow = new LinearLayout(activity);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeHybridBtn = createModeTabBtn("混合模式（多厂商混用）");
        modeDirectBtn = createModeTabBtn("单线路模式");
        ((LinearLayout.LayoutParams) modeDirectBtn.getLayoutParams()).setMarginStart(dp(6));
        modeHybridBtn.setOnClickListener(v -> {
            config.mode = "hybrid";
            refreshUi();
        });
        modeDirectBtn.setOnClickListener(v -> {
            config.mode = "direct";
            refreshUi();
        });
        modeRow.addView(modeHybridBtn);
        modeRow.addView(modeDirectBtn);
        body.addView(modeRow);

        // Hybrid Slots Card
        hybridSlotsCard = createBox();
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = dp(10);
        hybridSlotsCard.setLayoutParams(hLp);

        TextView slotHeader = new TextView(activity);
        slotHeader.setText("混合路由模型槽位（点击切换）");
        slotHeader.setTextColor(0xFFC8C8C8);
        slotHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        slotHeader.setTypeface(fontMedium);
        hybridSlotsCard.addView(slotHeader);

        slotOpusVal = addSlotRow(hybridSlotsCard, "Opus 主模型", () -> pickModelForSlot("opus"));
        slotSonnetVal = addSlotRow(hybridSlotsCard, "Sonnet 模型", () -> pickModelForSlot("sonnet"));
        slotHaikuVal = addSlotRow(hybridSlotsCard, "Haiku / 子代理", () -> pickModelForSlot("haiku"));
        body.addView(hybridSlotsCard);

        // Providers list label
        TextView listLabel = new TextView(activity);
        LinearLayout.LayoutParams llLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llLp.topMargin = dp(12);
        listLabel.setLayoutParams(llLp);
        listLabel.setText("供应商列表");
        listLabel.setTextColor(0xFFC8C8C8);
        listLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        listLabel.setTypeface(fontMedium);
        body.addView(listLabel);

        providersContainer = new LinearLayout(activity);
        providersContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcLp.topMargin = dp(6);
        providersContainer.setLayoutParams(pcLp);
        body.addView(providersContainer);

        // Bottom actions
        LinearLayout bottomRow = new LinearLayout(activity);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(12);
        bottomRow.setLayoutParams(brLp);

        TextView btnClose = createActionBtn("关闭", false);
        btnClose.setOnClickListener(v -> dismiss());
        bottomRow.addView(btnClose);

        btnApply = createActionBtn("应用并生效", true);
        ((LinearLayout.LayoutParams) btnApply.getLayoutParams()).setMarginStart(dp(8));
        btnApply.setOnClickListener(v -> saveAndApplyAsync());
        bottomRow.addView(btnApply);

        card.addView(bottomRow);

        dialog = new AlertDialog.Builder(activity)
                .setView(card)
                .create();
        dialog.setOnDismissListener(d -> executor.shutdownNow());
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        dialog.show();

        loadDataAsync();
    }

    private void dismiss() {
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
    }

    private void loadDataAsync() {
        executor.execute(() -> {
            CcSwitchStore.RouterConfig loaded = CcSwitchStore.loadConfig();
            CcSwitchStore.HealthStatus health = CcSwitchStore.checkRouterHealth();
            mainHandler.post(() -> {
                this.config = loaded;
                applyHealthUi(health);
                refreshUi();
            });
        });
    }

    private void restartRouterAsync() {
        btnRestartRouter.setEnabled(false);
        routerStatusText.setText("正在部署并重启本地混合路由...");
        executor.execute(() -> {
            boolean ok = CcSwitchStore.deployAndRestartRouter(activity);
            CcSwitchStore.HealthStatus health = CcSwitchStore.checkRouterHealth();
            mainHandler.post(() -> {
                btnRestartRouter.setEnabled(true);
                applyHealthUi(health);
                Toast.makeText(activity, ok ? "本地路由已重启生效" : "路由启动失败，请确认 Ubuntu 与 Node.js 已安装", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void saveAndApplyAsync() {
        btnApply.setEnabled(false);
        btnApply.setText("保存中...");
        final CcSwitchStore.RouterConfig snapshot = config;
        executor.execute(() -> {
            boolean ok = CcSwitchStore.saveAndApply(activity, snapshot);
            CcSwitchStore.HealthStatus health = CcSwitchStore.checkRouterHealth();
            mainHandler.post(() -> {
                btnApply.setEnabled(true);
                btnApply.setText("应用并生效");
                applyHealthUi(health);
                Toast.makeText(
                        activity,
                        ok ? "配置已写入并实时生效（无需重启终端）" : "写入失败，请确认已授权 Root",
                        Toast.LENGTH_LONG
                ).show();
                if (ok) dismiss();
            });
        });
    }

    private void applyHealthUi(CcSwitchStore.HealthStatus hs) {
        if (hs.running) {
            setDot(routerDot, 0xFF34D399);
            routerStatusText.setText("本地路由运行中 127.0.0.1:15723 (PID " + hs.pid + ")");
            routerStatusText.setTextColor(0xFF9EF0C7);
        } else {
            setDot(routerDot, 0xFFF59E0B);
            routerStatusText.setText("本地路由未运行（点击右侧启动）");
            routerStatusText.setTextColor(0xFFFCD34D);
        }
    }

    private void refreshUi() {
        boolean isHybrid = !"direct".equals(config.mode);
        styleModeTab(modeHybridBtn, isHybrid);
        styleModeTab(modeDirectBtn, !isHybrid);
        hybridSlotsCard.setVisibility(isHybrid ? View.VISIBLE : View.GONE);

        slotOpusVal.setText(formatSlotDisplay(config.opusModel));
        slotSonnetVal.setText(formatSlotDisplay(config.sonnetModel));
        slotHaikuVal.setText(formatSlotDisplay(config.haikuModel));

        providersContainer.removeAllViews();
        if (config.routes.isEmpty()) {
            TextView empty = new TextView(activity);
            empty.setText("尚未配置任何供应商，请点击右上角“+ 添加”新增接口。");
            empty.setTextColor(0xFF9E9E9E);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            empty.setTypeface(fontRegular);
            empty.setPadding(dp(8), dp(14), dp(8), dp(14));
            providersContainer.addView(empty);
            return;
        }

        for (CcSwitchStore.ProviderRoute route : config.routes) {
            providersContainer.addView(buildProviderCard(route, isHybrid));
        }
    }

    private View buildProviderCard(CcSwitchStore.ProviderRoute route, boolean isHybrid) {
        boolean isPrimary = route.id != null && route.id.equals(config.activeProviderId);
        LinearLayout box = createBox();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        box.setLayoutParams(lp);
        if ((!isHybrid && isPrimary) || (isHybrid && route.enabled)) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF1C2329);
            bg.setCornerRadius(dp(8));
            bg.setStroke(dp(1), isPrimary ? 0xFF60CDFF : 0xFF314654);
            box.setBackground(bg);
        }

        // Top line: name + protocol badge + active badge
        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = new TextView(activity);
        name.setText(route.name);
        name.setTextColor(0xFFF5F5F5);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        name.setTypeface(fontMedium);
        name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(name);

        TextView proto = new TextView(activity);
        proto.setText("openai_chat".equals(route.apiFormat) ? "OpenAI" : "Anthropic");
        proto.setTextColor(0xFFB5D6F2);
        proto.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        proto.setTypeface(fontMedium);
        proto.setPadding(dp(7), dp(2), dp(7), dp(2));
        GradientDrawable pBg = new GradientDrawable();
        pBg.setColor(0xFF233240);
        pBg.setCornerRadius(dp(4));
        proto.setBackground(pBg);
        top.addView(proto);

        if (!isHybrid && isPrimary) {
            TextView badge = createBadge("当前主线路", 0xFF17382C, 0xFF6EE7B7);
            ((LinearLayout.LayoutParams) badge.getLayoutParams()).setMarginStart(dp(6));
            top.addView(badge);
        } else if (isHybrid && route.enabled) {
            TextView badge = createBadge("已接入混合", 0xFF17382C, 0xFF6EE7B7);
            ((LinearLayout.LayoutParams) badge.getLayoutParams()).setMarginStart(dp(6));
            top.addView(badge);
        }
        box.addView(top);

        // URL & models summary
        TextView meta = new TextView(activity);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(4);
        meta.setLayoutParams(mLp);
        meta.setText(route.baseUrl + "  [" + TextUtils.join(", ", route.models) + "]");
        meta.setTextColor(0xFF9C9C9C);
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        meta.setTypeface(fontRegular);
        meta.setMaxLines(2);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(meta);

        // Latency result line (hidden until tested)
        TextView testLine = new TextView(activity);
        testLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        testLine.setTypeface(fontMedium);
        testLine.setVisibility(View.GONE);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(4);
        testLine.setLayoutParams(tLp);
        box.addView(testLine);

        // Action buttons row
        LinearLayout actRow = new LinearLayout(activity);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aLp.topMargin = dp(8);
        actRow.setLayoutParams(aLp);

        if (isHybrid) {
            TextView btnToggle = createMiniBtn(route.enabled ? "移出混合" : "加入混合");
            btnToggle.setOnClickListener(v -> {
                route.enabled = !route.enabled;
                refreshUi();
            });
            actRow.addView(btnToggle);
        } else {
            TextView btnUse = createMiniBtn(isPrimary ? "已选中" : "设为主线路");
            btnUse.setEnabled(!isPrimary);
            btnUse.setOnClickListener(v -> {
                config.activeProviderId = route.id;
                refreshUi();
            });
            actRow.addView(btnUse);
        }

        TextView btnTest = createMiniBtn("测速");
        ((LinearLayout.LayoutParams) btnTest.getLayoutParams()).setMarginStart(dp(6));
        btnTest.setOnClickListener(v -> {
            testLine.setVisibility(View.VISIBLE);
            testLine.setTextColor(0xFF60CDFF);
            testLine.setText("测速中...");
            executor.execute(() -> {
                CcSwitchStore.TestResult tr = CcSwitchStore.testProvider(route);
                mainHandler.post(() -> {
                    if (tr.ok) {
                        testLine.setTextColor(0xFF6EE7B7);
                        testLine.setText("连通正常 " + tr.latencyMs + " ms (HTTP " + tr.status + ")");
                    } else {
                        testLine.setTextColor(0xFFFCA5A5);
                        testLine.setText("失败 " + tr.latencyMs + " ms: " + tr.detail);
                    }
                });
            });
        });
        actRow.addView(btnTest);

        TextView btnEdit = createMiniBtn("编辑");
        ((LinearLayout.LayoutParams) btnEdit.getLayoutParams()).setMarginStart(dp(6));
        btnEdit.setOnClickListener(v -> showEditProviderDialog(route));
        actRow.addView(btnEdit);

        TextView btnDel = createMiniBtn("删除");
        ((LinearLayout.LayoutParams) btnDel.getLayoutParams()).setMarginStart(dp(6));
        btnDel.setTextColor(0xFFFCA5A5);
        btnDel.setOnClickListener(v -> {
            config.routes.remove(route);
            if (route.id != null && route.id.equals(config.activeProviderId) && !config.routes.isEmpty()) {
                config.activeProviderId = config.routes.get(0).id;
            }
            refreshUi();
        });
        actRow.addView(btnDel);

        box.addView(actRow);
        return box;
    }

    private void pickModelForSlot(String slotName) {
        List<String> fullIds = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (CcSwitchStore.ProviderRoute r : config.routes) {
            if (!r.enabled) continue;
            for (String m : r.models) {
                fullIds.add(r.fullModelId(m));
                labels.add(r.name + " / " + m);
            }
        }
        if (fullIds.isEmpty()) {
            Toast.makeText(activity, "请先启用至少一个供应商", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("选择模型")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    String chosen = fullIds.get(which);
                    if ("opus".equals(slotName)) {
                        config.opusModel = chosen;
                    } else if ("sonnet".equals(slotName)) {
                        config.sonnetModel = chosen;
                    } else {
                        config.haikuModel = chosen;
                        config.subagentModel = chosen;
                    }
                    refreshUi();
                })
                .show();
    }

    private void showEditProviderDialog(CcSwitchStore.ProviderRoute existing) {
        boolean isNew = (existing == null);
        CcSwitchStore.ProviderRoute target = isNew ? new CcSwitchStore.ProviderRoute() : existing;

        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(18), dp(20), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF242424);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), 0xFF3A3A3A);
        form.setBackground(bg);

        TextView title = new TextView(activity);
        title.setText(isNew ? "添加供应商" : "编辑供应商");
        title.setTextColor(0xFFF5F5F5);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        title.setTypeface(fontBold);
        form.addView(title);

        EditText etName = createInput("名称（例如 DeepSeek / Kiro）", false, target.name);
        EditText etUrl = createInput("API 地址（例如 https://api.deepseek.com/anthropic）", false, target.baseUrl);
        EditText etKey = createInput("API Key", true, target.apiKey);
        EditText etModels = createInput(
                "模型列表（逗号分隔，例: claude-opus-5.5, claude-sonnet-5.5）",
                false,
                TextUtils.join(", ", target.models)
        );

        final String[] fmt = {target.apiFormat != null ? target.apiFormat : "anthropic"};
        LinearLayout fmtRow = new LinearLayout(activity);
        fmtRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(10);
        fmtRow.setLayoutParams(fLp);

        TextView btnAnth = createModeTabBtn("Anthropic 协议");
        TextView btnOa = createModeTabBtn("OpenAI Chat 转译");
        ((LinearLayout.LayoutParams) btnOa.getLayoutParams()).setMarginStart(dp(6));
        Runnable refreshFmt = () -> {
            styleModeTab(btnAnth, !"openai_chat".equals(fmt[0]));
            styleModeTab(btnOa, "openai_chat".equals(fmt[0]));
        };
        refreshFmt.run();
        btnAnth.setOnClickListener(v -> {
            fmt[0] = "anthropic";
            refreshFmt.run();
        });
        btnOa.setOnClickListener(v -> {
            fmt[0] = "openai_chat";
            refreshFmt.run();
        });
        fmtRow.addView(btnAnth);
        fmtRow.addView(btnOa);

        form.addView(etName);
        form.addView(etUrl);
        form.addView(etKey);
        form.addView(etModels);
        form.addView(fmtRow);

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(16);
        btnRow.setLayoutParams(bLp);

        AlertDialog editDlg = new AlertDialog.Builder(activity).setView(form).create();
        if (editDlg.getWindow() != null) {
            editDlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        TextView btnCancel = createActionBtn("取消", false);
        btnCancel.setOnClickListener(v -> editDlg.dismiss());
        btnRow.addView(btnCancel);

        TextView btnSave = createActionBtn("确定", true);
        ((LinearLayout.LayoutParams) btnSave.getLayoutParams()).setMarginStart(dp(8));
        btnSave.setOnClickListener(v -> {
            String n = etName.getText().toString().trim();
            String u = etUrl.getText().toString().trim();
            String k = etKey.getText().toString().trim();
            String ms = etModels.getText().toString().trim();
            if (n.isEmpty() || u.isEmpty()) {
                Toast.makeText(activity, "名称与 API 地址不能为空", Toast.LENGTH_SHORT).show();
                return;
            }
            target.name = n;
            target.baseUrl = u;
            target.apiKey = k;
            target.apiFormat = fmt[0];
            target.isFullUrl = "openai_chat".equals(fmt[0]) && u.contains("/chat/completions");
            if (isNew) {
                target.id = CcSwitchStore.slugify(n) + "-" + (System.currentTimeMillis() % 10000);
                target.prefix = "ccs-claude-" + CcSwitchStore.slugify(n) + "--";
                target.enabled = true;
            }
            List<String> parsedModels = new ArrayList<>();
            for (String part : ms.split("[,，]")) {
                String pm = part.trim();
                if (!pm.isEmpty()) parsedModels.add(pm);
            }
            if (parsedModels.isEmpty()) parsedModels.add("claude-opus-5.5");
            target.models = parsedModels;
            target.defaultModel = parsedModels.get(0);
            if (isNew) {
                config.routes.add(target);
                if (config.activeProviderId.isEmpty()) config.activeProviderId = target.id;
            }
            editDlg.dismiss();
            refreshUi();
        });
        btnRow.addView(btnSave);
        form.addView(btnRow);
        editDlg.show();
    }

    private String formatSlotDisplay(String fullModelId) {
        if (fullModelId == null || fullModelId.isEmpty()) return "未选择";
        for (CcSwitchStore.ProviderRoute r : config.routes) {
            if (r.prefix != null && fullModelId.startsWith(r.prefix)) {
                return r.name + " / " + fullModelId.substring(r.prefix.length());
            }
        }
        return CcSwitchStore.shortModelLabel(fullModelId);
    }

    private TextView addSlotRow(LinearLayout parent, String label, Runnable onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));

        TextView tvLabel = new TextView(activity);
        tvLabel.setText(label);
        tvLabel.setTextColor(0xFFD0D0D0);
        tvLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvLabel.setTypeface(fontMedium);
        tvLabel.setLayoutParams(new LinearLayout.LayoutParams(dp(106), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(tvLabel);

        TextView tvVal = new TextView(activity);
        tvVal.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvVal.setTextColor(0xFF60CDFF);
        tvVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvVal.setTypeface(fontMedium);
        tvVal.setGravity(Gravity.END);
        tvVal.setSingleLine(true);
        tvVal.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(tvVal);

        row.setOnClickListener(v -> onClick.run());
        parent.addView(row);
        return tvVal;
    }

    private LinearLayout createBox() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1A1A1A);
        bg.setCornerRadius(dp(8));
        bg.setStroke(dp(1), 0xFF323232);
        box.setBackground(bg);
        return box;
    }

    private TextView createModeTabBtn(String text) {
        TextView tv = new TextView(activity);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, dp(34), 1f));
        tv.setGravity(Gravity.CENTER);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        return tv;
    }

    private void styleModeTab(TextView tv, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(6));
        if (active) {
            bg.setColor(0xFF60CDFF);
            tv.setTextColor(0xFF001E2C);
            tv.setTypeface(fontMedium);
        } else {
            bg.setColor(0xFF1A1A1A);
            bg.setStroke(dp(1), 0xFF3A3A3A);
            tv.setTextColor(0xFFCCCCCC);
            tv.setTypeface(fontRegular);
        }
        tv.setBackground(bg);
    }

    private TextView createBadge(String text, int bgColor, int fgColor) {
        TextView tv = new TextView(activity);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tv.setText(text);
        tv.setTextColor(fgColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTypeface(fontMedium);
        tv.setPadding(dp(7), dp(2), dp(7), dp(2));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(4));
        tv.setBackground(gd);
        return tv;
    }

    private TextView createMiniBtn(String text) {
        TextView tv = new TextView(activity);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), 0, dp(10), 0);
        tv.setText(text);
        tv.setTextColor(0xFFE6E6E6);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(fontMedium);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF2E2E2E);
        gd.setCornerRadius(dp(5));
        gd.setStroke(dp(1), 0xFF424242);
        tv.setBackground(gd);
        return tv;
    }

    private TextView createChipBtn(String label, boolean primary) {
        TextView btn = new TextView(activity);
        btn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
        btn.setPadding(dp(12), 0, dp(12), 0);
        btn.setGravity(Gravity.CENTER);
        btn.setText(label);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        btn.setTypeface(fontMedium);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(6));
        bg.setColor(primary ? 0xFF60CDFF : 0xFF333333);
        btn.setTextColor(primary ? 0xFF001E2C : 0xFFF0F0F0);
        btn.setBackground(bg);
        return btn;
    }

    private TextView createActionBtn(String label, boolean primary) {
        TextView btn = new TextView(activity);
        btn.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        btn.setMinWidth(dp(72));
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

    private EditText createInput(String hint, boolean password, String initial) {
        EditText et = new EditText(activity);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38));
        lp.topMargin = dp(8);
        et.setLayoutParams(lp);
        et.setPadding(dp(12), 0, dp(12), 0);
        et.setHint(hint);
        et.setHintTextColor(0xFF767676);
        et.setText(initial != null ? initial : "");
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

    private void setDot(TextView dot, int color) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(color);
        dot.setBackground(gd);
    }

    private int dp(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }
}
