package pku.axtonji.exterm.workstation;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.DocumentsContract;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.TypefaceSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.Display;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SubMenu;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.termux.terminal.TerminalColorScheme;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TextStyle;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class TerminalActivity extends AppCompatActivity implements TerminalService.WindowListener {

    private static final String TAG = "ExTermActivity";
    public static final String EXTRA_WINDOW_ID = "pku.axtonji.exterm.WINDOW_ID";
    public static final String EXTRA_INITIAL_PROFILE = "pku.axtonji.exterm.INITIAL_PROFILE";
    public static final String EXTRA_ADOPT_EXISTING = "pku.axtonji.exterm.ADOPT_EXISTING";
    public static final String EXTRA_DETACH_SESSION_ID = "pku.axtonji.exterm.DETACH_SESSION_ID";
    public static final String EXTRA_SOURCE_WINDOW_ID = "pku.axtonji.exterm.SOURCE_WINDOW_ID";

    private static final String MIME_EXTERM_TAB = "application/vnd.exterm.tab";
    private static final String PREFS_NAME = "exterm_prefs";
    private static final String KEY_THEME = "theme_id";
    private static final String KEY_TEXT_SIZE_PX = "text_size_px";
    private static final String KEY_EXTRA_KEYS_MODE = "extra_keys_mode"; // -1 auto, 0 hide, 1 show
    private static final String KEY_TERMINAL_FONT = "terminal_font"; // "google_sans_code" | "google_sans"
    private static final String KEY_FIRST_SETUP_PROMPTED = "first_setup_prompted";

    private String windowId;
    private ShellProfile initialProfile = ShellProfile.UBUNTU_CHROOT;
    private boolean adoptExisting = false;
    private String pendingDetachSessionId;
    private String pendingSourceWindowId;

    private TerminalService terminalService;
    private boolean serviceBound = false;

    private LinearLayout rootLayout;
    private FrameLayout tabStripWrapper;
    private LinearLayout tabStripBar;
    private View tabStripDivider;
    private LinearLayout tabRow;
    private LinearLayout tabContainer;
    private HorizontalScrollView tabScroll;
    private LinearLayout windowActions;
    private View newTabDivider;
    private FrameLayout terminalContainer;
    private TerminalView terminalView;
    private TerminalSelectionOverlay selectionOverlay;
    private View contextMenuAnchor;
    private HorizontalScrollView extraKeysScroll;
    private LinearLayout extraKeysContainer;

    private TextView ctrlKeyBtn;
    private TextView altKeyBtn;
    private boolean ctrlSticky = false;
    private boolean altSticky = false;

    private SharedPreferences prefs;
    private TerminalTheme currentTheme = TerminalTheme.WIN11_DARK;
    private int currentTextSizePx;
    private int extraKeysMode = -1;
    private String terminalFontMode = "google_sans_code";

    private Typeface googleSansRegular;
    private Typeface googleSansMedium;
    private Typeface googleSansBold;
    private Typeface googleSansCodeRegular;

    // Track drag-out state for cross-window tab tear-off
    private String activeDraggedSessionId;
    private boolean draggedTabInStrip = false;
    private float lastDragScreenX = -1f;
    private float lastDragScreenY = -1f;
    private int touchSlopPx;

    private final ActivityResultLauncher<Intent> folderTreeLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri treeUri = result.getData().getData();
                    String resolved = resolveTreeUriToPath(treeUri);
                    if (resolved != null && !resolved.isEmpty()) {
                        createFolderPickerDialog().showProfileChooser(resolved);
                    } else {
                        Toast.makeText(this, "无法解析该目录路径，请在内置目录列表中选择", Toast.LENGTH_SHORT).show();
                    }
                }
            });

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            TerminalService.LocalBinder localBinder = (TerminalService.LocalBinder) binder;
            terminalService = localBinder.getService();
            serviceBound = true;
            terminalService.registerWindowListener(windowId, TerminalActivity.this);

            // Handle Chrome-style tab tear-off launched via IntentSender
            if (pendingDetachSessionId != null && pendingSourceWindowId != null) {
                terminalService.moveSessionToWindow(pendingSourceWindowId, pendingDetachSessionId, windowId);
                pendingDetachSessionId = null;
                pendingSourceWindowId = null;
                adoptExisting = true;
            }

            List<TerminalService.SessionEntry> sessions = terminalService.getSessions(windowId);
            if (sessions.isEmpty()) {
                terminalService.createSession(windowId, initialProfile);
            } else {
                refreshTabsAndAttachActive();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            serviceBound = false;
            terminalService = null;
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_terminal);

        touchSlopPx = ViewConfiguration.get(this).getScaledTouchSlop();
        loadGoogleFonts();

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        currentTheme = TerminalTheme.fromId(prefs.getString(KEY_THEME, TerminalTheme.WIN11_DARK.id));
        extraKeysMode = prefs.getInt(KEY_EXTRA_KEYS_MODE, -1);
        terminalFontMode = prefs.getString(KEY_TERMINAL_FONT, "google_sans_code");

        int defaultPx = dpToPx(isWideDesktopMode() ? 15 : 13);
        currentTextSizePx = prefs.getInt(KEY_TEXT_SIZE_PX, defaultPx);

        if (savedInstanceState != null) {
            windowId = savedInstanceState.getString(EXTRA_WINDOW_ID, "main");
        } else {
            String intentWinId = getIntent().getStringExtra(EXTRA_WINDOW_ID);
            windowId = (intentWinId != null && !intentWinId.isEmpty()) ? intentWinId : "main";
        }
        initialProfile = ShellProfile.fromId(getIntent().getStringExtra(EXTRA_INITIAL_PROFILE));
        adoptExisting = getIntent().getBooleanExtra(EXTRA_ADOPT_EXISTING, false);
        pendingDetachSessionId = getIntent().getStringExtra(EXTRA_DETACH_SESSION_ID);
        pendingSourceWindowId = getIntent().getStringExtra(EXTRA_SOURCE_WINDOW_ID);

        bindViews();
        setupDesktopCaptionAndInsets();
        setupTabStripDragTarget();
        setupTerminalView();
        setupExtraKeysBar();
        applyTheme(currentTheme);
        applyTerminalFont();
        updateExtraKeysVisibility();

        Intent serviceIntent = new Intent(this, TerminalService.class);
        startService(serviceIntent);
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);

        maybeAutoPromptFirstRunSetup();
    }

    private void maybeAutoPromptFirstRunSetup() {
        if (!"main".equals(windowId) || prefs.getBoolean(KEY_FIRST_SETUP_PROMPTED, false)) {
            return;
        }
        new Thread(() -> {
            EnvironmentProvisioner.EnvStatus st = EnvironmentProvisioner.probe(TerminalActivity.this, true);
            prefs.edit().putBoolean(KEY_FIRST_SETUP_PROMPTED, true).apply();
            if (!st.isFullyReady()) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showSetupWizard();
                    }
                });
            }
        }).start();
    }

    private void showSetupWizard() {
        new SetupWizardDialog(
                this,
                googleSansRegular,
                googleSansMedium,
                googleSansBold,
                new SetupWizardDialog.Callback() {
                    @Override
                    public void onStartAutoProvision(String title, String script, boolean useRoot) {
                        if (serviceBound && terminalService != null) {
                            terminalService.createCustomSession(
                                    windowId,
                                    title,
                                    ShellProfile.UBUNTU_CHROOT,
                                    script,
                                    useRoot
                            );
                        }
                    }

                    @Override
                    public void onOpenCcSwitch() {
                        showCcSwitchManager();
                    }
                }
        ).show();
    }

    private void showCcSwitchManager() {
        new CcSwitchDialog(
                this,
                googleSansRegular,
                googleSansMedium,
                googleSansBold
        ).show();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(EXTRA_WINDOW_ID, windowId);
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        applyTransparentCaptionBarAppearance();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyTransparentCaptionBarAppearance();
        }
    }

    @Override
    protected void onDestroy() {
        if (serviceBound && terminalService != null) {
            terminalService.unregisterWindowListener(windowId, this);
            unbindService(serviceConnection);
            serviceBound = false;
        }
        super.onDestroy();
    }

    private void loadGoogleFonts() {
        try {
            googleSansRegular = ResourcesCompat.getFont(this, R.font.google_sans_regular);
            googleSansMedium = ResourcesCompat.getFont(this, R.font.google_sans_medium);
            googleSansBold = ResourcesCompat.getFont(this, R.font.google_sans_bold);
            googleSansCodeRegular = ResourcesCompat.getFont(this, R.font.google_sans_code_regular);
        } catch (Exception e) {
            Log.w(TAG, "Falling back to system fonts", e);
        }
        if (googleSansRegular == null) googleSansRegular = Typeface.SANS_SERIF;
        if (googleSansMedium == null) googleSansMedium = Typeface.SANS_SERIF;
        if (googleSansBold == null) googleSansBold = Typeface.DEFAULT_BOLD;
        if (googleSansCodeRegular == null) googleSansCodeRegular = Typeface.MONOSPACE;
    }

    private void applyGoogleSansToMenu(Menu menu) {
        if (menu == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            CharSequence title = item.getTitle();
            if (title != null && title.length() > 0) {
                SpannableString ss = new SpannableString(title);
                ss.setSpan(new TypefaceSpan(googleSansRegular), 0, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                item.setTitle(ss);
            }
            if (item.hasSubMenu()) {
                SubMenu sub = item.getSubMenu();
                if (sub != null) {
                    applyGoogleSansToMenu(sub);
                }
            }
        }
    }

    private void bindViews() {
        rootLayout = findViewById(R.id.root_layout);
        tabStripWrapper = findViewById(R.id.tab_strip_wrapper);
        tabStripBar = findViewById(R.id.tab_strip_bar);
        tabStripDivider = findViewById(R.id.tab_strip_divider);
        tabRow = findViewById(R.id.tab_row);
        tabContainer = findViewById(R.id.tab_container);
        tabScroll = findViewById(R.id.tab_scroll);
        windowActions = findViewById(R.id.window_actions);
        newTabDivider = findViewById(R.id.new_tab_divider);
        terminalContainer = findViewById(R.id.terminal_container);
        terminalView = findViewById(R.id.terminal_view);
        selectionOverlay = findViewById(R.id.selection_overlay);
        contextMenuAnchor = findViewById(R.id.context_menu_anchor);
        extraKeysScroll = findViewById(R.id.extra_keys_scroll);
        extraKeysContainer = findViewById(R.id.extra_keys_container);

        View.OnLayoutChangeListener exclusionUpdater = (v, l, t, r, b, ol, ot, or, ob) ->
                updateCaptionGestureExclusionRects();
        tabStripBar.addOnLayoutChangeListener(exclusionUpdater);
        tabRow.addOnLayoutChangeListener(exclusionUpdater);
        windowActions.addOnLayoutChangeListener(exclusionUpdater);
        tabScroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> updateCaptionGestureExclusionRects());

        ImageButton btnNewTab = findViewById(R.id.btn_new_tab);
        ImageButton btnProfileMenu = findViewById(R.id.btn_profile_menu);
        ImageButton btnToggleKeys = findViewById(R.id.btn_toggle_keys);
        ImageButton btnNewWindow = findViewById(R.id.btn_new_window);

        btnNewTab.setOnClickListener(v -> createTab(ShellProfile.UBUNTU_CHROOT));
        btnProfileMenu.setOnClickListener(this::showWin11DropdownMenu);
        btnToggleKeys.setOnClickListener(v -> toggleExtraKeysBar());
        btnNewWindow.setOnClickListener(v -> openNewWindow(ShellProfile.UBUNTU_CHROOT));
    }

    /**
     * Chrome-style Desktop Windowing integration:
     * Opt into transparent system caption bar (API 35+) and reserve exact left/right
     * bounding rects so our tabs share the EXACT SAME ROW as Android's - □ × controls.
     */
    private void setupDesktopCaptionAndInsets() {
        applyTransparentCaptionBarAppearance();

        rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets statusBars = insets.getInsets(
                        WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()
                );
                android.graphics.Insets captionBar = insets.getInsets(WindowInsets.Type.captionBar());
                android.graphics.Insets navBars = insets.getInsets(WindowInsets.Type.navigationBars());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());

                boolean hasDesktopCaptionBar = captionBar.top > 0;
                if (hasDesktopCaptionBar) {
                    applyTransparentCaptionBarAppearance();

                    int winWidth = v.getWidth() > 0
                            ? v.getWidth()
                            : getResources().getDisplayMetrics().widthPixels;
                    int leftOcclusion = 0;
                    int rightOcclusion = 0;

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                        List<Rect> rects = insets.getBoundingRects(WindowInsets.Type.captionBar());
                        for (Rect r : rects) {
                            if (r == null || r.isEmpty()) continue;
                            if (r.centerX() < winWidth / 2) {
                                leftOcclusion = Math.max(leftOcclusion, r.right);
                            } else {
                                rightOcclusion = Math.max(rightOcclusion, Math.max(0, winWidth - r.left));
                            }
                        }
                    }

                    // Safe fallback if ROM reported captionBar height without bounding rects
                    if (leftOcclusion == 0 && rightOcclusion == 0) {
                        leftOcclusion = dpToPx(44);
                        rightOcclusion = dpToPx(132);
                    }

                    // Tabs sit flush at y=0, on the exact same row as system - □ ×
                    tabStripWrapper.setPadding(0, 0, 0, 0);
                    int barHeight = Math.max(dpToPx(48), captionBar.top);
                    ViewGroup.LayoutParams lp = tabStripBar.getLayoutParams();
                    if (lp.height != barHeight) {
                        lp.height = barHeight;
                        tabStripBar.setLayoutParams(lp);
                    }
                    tabStripBar.setPadding(
                            leftOcclusion + dpToPx(6),
                            dpToPx(6),
                            rightOcclusion + dpToPx(6),
                            0
                    );
                } else {
                    // Phone / fullscreen mode: clear status bar cleanly
                    tabStripWrapper.setPadding(0, statusBars.top, 0, 0);
                    int barHeight = dpToPx(48);
                    ViewGroup.LayoutParams lp = tabStripBar.getLayoutParams();
                    if (lp.height != barHeight) {
                        lp.height = barHeight;
                        tabStripBar.setLayoutParams(lp);
                    }
                    tabStripBar.setPadding(dpToPx(6), dpToPx(6), dpToPx(6), 0);
                }

                int bottomPad = Math.max(navBars.bottom, ime.bottom);
                rootLayout.setPadding(navBars.left, 0, navBars.right, bottomPad);
                tabStripWrapper.post(this::updateCaptionGestureExclusionRects);
            }
            return insets;
        });
    }

    /**
     * Declare clickable caption-bar controls (tabs, +, dropdown, right-side icons)
     * via systemGestureExclusionRects so Android 15+ Desktop Windowing forwards
     * clicks and tab drags to ExTerm while leaving the empty strip draggable!
     */
    private void updateCaptionGestureExclusionRects() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        if (tabStripWrapper == null || tabStripWrapper.getWidth() <= 0 || tabStripWrapper.getHeight() <= 0) {
            return;
        }
        int[] wrapLoc = new int[2];
        tabStripWrapper.getLocationInWindow(wrapLoc);

        List<Rect> rects = new ArrayList<>(2);

        if (tabRow != null && tabScroll != null && tabRow.getWidth() > 0 && tabScroll.getWidth() > 0) {
            int[] scrollLoc = new int[2];
            int[] rowLoc = new int[2];
            tabScroll.getLocationInWindow(scrollLoc);
            tabRow.getLocationInWindow(rowLoc);

            int left = Math.max(scrollLoc[0], rowLoc[0]) - wrapLoc[0];
            int right = Math.min(scrollLoc[0] + tabScroll.getWidth(), rowLoc[0] + tabRow.getWidth()) - wrapLoc[0];
            if (right > left) {
                rects.add(new Rect(left, 0, right, tabStripWrapper.getHeight()));
            }
        }

        if (windowActions != null && windowActions.getVisibility() == View.VISIBLE && windowActions.getWidth() > 0) {
            int[] actLoc = new int[2];
            windowActions.getLocationInWindow(actLoc);
            int left = actLoc[0] - wrapLoc[0];
            int right = left + windowActions.getWidth();
            if (right > left) {
                rects.add(new Rect(left, 0, right, tabStripWrapper.getHeight()));
            }
        }

        tabStripWrapper.setSystemGestureExclusionRects(rects);
    }

    private void applyTransparentCaptionBarAppearance() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND,
                        WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND
                                | WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS
                );
            }
        }
    }

    /**
     * Chrome-style tab drag target:
     * - Drop on same window tab bar -> reorder tab
     * - Drop on another ExTerm window tab bar -> merge live session into that window
     * - Drop outside tab strip (over terminal body or out on desktop) -> detach into a
     *   standalone freeform window positioned near the drop point on the same display.
     */
    private void setupTabStripDragTarget() {
        tabStripWrapper.setOnDragListener((v, event) -> {
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED: {
                    ClipDescription desc = event.getClipDescription();
                    if (desc != null && desc.hasMimeType(MIME_EXTERM_TAB)) {
                        draggedTabInStrip = false;
                        return true;
                    }
                    return false;
                }

                case DragEvent.ACTION_DRAG_ENTERED:
                case DragEvent.ACTION_DRAG_LOCATION:
                    draggedTabInStrip = true;
                    recordScreenCoords(v, event.getX(), event.getY());
                    return true;

                case DragEvent.ACTION_DRAG_EXITED:
                    draggedTabInStrip = false;
                    return true;

                case DragEvent.ACTION_DROP: {
                    draggedTabInStrip = false;
                    ClipData clip = event.getClipData();
                    if (clip == null || clip.getItemCount() == 0 || !serviceBound || terminalService == null) {
                        return false;
                    }
                    CharSequence payloadSeq = clip.getItemAt(0).getText();
                    if (payloadSeq == null) return false;
                    String[] parts = payloadSeq.toString().split("\\|", 2);
                    if (parts.length != 2) return false;
                    String sourceWinId = parts[0];
                    String sessionId = parts[1];
                    terminalService.markTabDropHandled(sessionId);
                    int targetIndex = computeTabDropIndex(event.getX());
                    terminalService.moveSessionToWindowAtIndex(sourceWinId, sessionId, windowId, targetIndex);
                    return true;
                }

                case DragEvent.ACTION_DRAG_ENDED: {
                    String draggedId = activeDraggedSessionId;
                    boolean endedInsideStrip = draggedTabInStrip;
                    float dropX = lastDragScreenX;
                    float dropY = lastDragScreenY;
                    activeDraggedSessionId = null;
                    draggedTabInStrip = false;
                    lastDragScreenX = -1f;
                    lastDragScreenY = -1f;

                    if (draggedId != null && serviceBound && terminalService != null) {
                        boolean handledOnTabStrip = terminalService.consumeTabDropHandled(draggedId);
                        if (!handledOnTabStrip && !endedInsideStrip
                                && terminalService.hasSession(windowId, draggedId)) {
                            if (terminalService.getSessions(windowId).size() > 1) {
                                detachTabToNewWindow(draggedId, dropX, dropY);
                            } else {
                                Toast.makeText(this, "当前窗口仅剩 1 个标签页", Toast.LENGTH_SHORT).show();
                            }
                        }
                    }
                    return true;
                }

                default:
                    return true;
            }
        });

        // Also observe drag locations over the terminal body so dropping a tab below the tab bar
        // tracks exact screen coordinates and cleanly detaches into a standalone window!
        terminalContainer.setOnDragListener((v, event) -> {
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    ClipDescription desc = event.getClipDescription();
                    return desc != null && desc.hasMimeType(MIME_EXTERM_TAB);
                case DragEvent.ACTION_DRAG_ENTERED:
                case DragEvent.ACTION_DRAG_LOCATION:
                    draggedTabInStrip = false;
                    recordScreenCoords(v, event.getX(), event.getY());
                    return true;
                case DragEvent.ACTION_DROP:
                    draggedTabInStrip = false;
                    recordScreenCoords(v, event.getX(), event.getY());
                    // Return false so ACTION_DRAG_ENDED triggers standalone window detach
                    return false;
                default:
                    return true;
            }
        });
    }

    private void recordScreenCoords(View v, float localX, float localY) {
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        lastDragScreenX = loc[0] + localX;
        lastDragScreenY = loc[1] + localY;
    }

    private int computeTabDropIndex(float dropXInWrapper) {
        int[] wrapperLoc = new int[2];
        int[] containerLoc = new int[2];
        tabStripWrapper.getLocationOnScreen(wrapperLoc);
        tabContainer.getLocationOnScreen(containerLoc);
        float localX = (wrapperLoc[0] + dropXInWrapper) - containerLoc[0];

        int count = tabContainer.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = tabContainer.getChildAt(i);
            float centerX = (child.getLeft() + child.getRight()) / 2f;
            if (localX < centerX) {
                return i;
            }
        }
        return count;
    }

    private void startChromeStyleTabDrag(View tabView, TerminalService.SessionEntry entry) {
        if (!serviceBound || terminalService == null) return;
        String payload = windowId + "|" + entry.id;

        ClipData clipData = new ClipData(
                new ClipDescription("ExTermTab", new String[]{MIME_EXTERM_TAB, ClipDescription.MIMETYPE_TEXT_PLAIN}),
                new ClipData.Item(payload)
        );

        // Use GLOBAL | OPAQUE so tabs can merge across ExTerm windows AND reliably fire
        // ACTION_DRAG_ENDED in the source window to spawn a standalone window on any Android ROM.
        int dragFlags = View.DRAG_FLAG_GLOBAL | View.DRAG_FLAG_OPAQUE;

        activeDraggedSessionId = entry.id;
        draggedTabInStrip = false;
        lastDragScreenX = -1f;
        lastDragScreenY = -1f;
        terminalService.consumeTabDropHandled(entry.id);
        tabView.startDragAndDrop(clipData, new View.DragShadowBuilder(tabView), entry, dragFlags);
    }

    private void setupTerminalView() {
        terminalView.setTextSize(currentTextSizePx);
        terminalView.setKeepScreenOn(true);
        terminalView.setTerminalViewClient(new TerminalViewClient() {
            @Override
            public float onScale(float scale) {
                if (scale < 0.9f || scale > 1.1f) {
                    int delta = scale > 1.0f ? 2 : -2;
                    adjustTextSize(delta);
                    return 1.0f;
                }
                return scale;
            }

            @Override
            public void onSingleTapUp(MotionEvent e) {
                terminalView.requestFocus();
                if (!hasPhysicalKeyboard()) {
                    showSoftKeyboard();
                }
            }

            @Override
            public boolean shouldBackButtonBeMappedToEscape() {
                return false;
            }

            @Override
            public boolean shouldEnforceCharBasedInput() {
                return false;
            }

            @Override
            public boolean shouldUseCtrlSpaceWorkaround() {
                return false;
            }

            @Override
            public boolean isTerminalViewSelected() {
                // Returning false makes TerminalView.onCreateInputConnection advertise
                // InputType.TYPE_CLASS_TEXT (1) instead of VISIBLE_PASSWORD / TYPE_NULL,
                // enabling full Chinese Pinyin IME composition on external hardware keyboards.
                return false;
            }

            @Override
            public void copyModeChanged(boolean copyMode) {
            }

            @Override
            public boolean onKeyDown(int keyCode, KeyEvent e, TerminalSession session) {
                if (handleDesktopShortcut(keyCode, e)) {
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_ENTER && !session.isRunning()) {
                    closeCurrentTab();
                    return true;
                }
                if (ctrlSticky || altSticky) {
                    resetStickyModifiersLater();
                }
                return false;
            }

            @Override
            public boolean onKeyUp(int keyCode, KeyEvent e) {
                return false;
            }

            @Override
            public boolean onLongPress(MotionEvent event) {
                if (selectionOverlay != null && selectionOverlay.isDraggingSelection()) {
                    return true;
                }
                float x = event != null ? event.getX() : dpToPx(24);
                float y = event != null ? event.getY() : dpToPx(24);
                boolean hasSel = selectionOverlay != null && selectionOverlay.hasSelection();
                showTerminalContextMenuAt(x, y, hasSel, event);
                return true;
            }

            @Override
            public boolean readControlKey() {
                boolean active = ctrlSticky;
                if (active) {
                    resetStickyModifiersLater();
                }
                return active;
            }

            @Override
            public boolean readAltKey() {
                boolean active = altSticky;
                if (active) {
                    resetStickyModifiersLater();
                }
                return active;
            }

            @Override
            public boolean readShiftKey() {
                return false;
            }

            @Override
            public boolean readFnKey() {
                return false;
            }

            @Override
            public boolean onCodePoint(int codePoint, boolean ctrlDown, TerminalSession session) {
                if (ctrlSticky || altSticky) {
                    resetStickyModifiersLater();
                }
                return false;
            }

            @Override
            public void onEmulatorSet() {
                applyThemeToActiveSession();
            }

            @Override
            public void logError(String tag, String message) {
                Log.e(tag != null ? tag : TAG, message != null ? message : "");
            }

            @Override
            public void logWarn(String tag, String message) {
                Log.w(tag != null ? tag : TAG, message != null ? message : "");
            }

            @Override
            public void logInfo(String tag, String message) {
                Log.i(tag != null ? tag : TAG, message != null ? message : "");
            }

            @Override
            public void logDebug(String tag, String message) {
                Log.d(tag != null ? tag : TAG, message != null ? message : "");
            }

            @Override
            public void logVerbose(String tag, String message) {
                Log.v(tag != null ? tag : TAG, message != null ? message : "");
            }

            @Override
            public void logStackTraceWithMessage(String tag, String message, Exception e) {
                Log.e(tag != null ? tag : TAG, message != null ? message : "", e);
            }

            @Override
            public void logStackTrace(String tag, Exception e) {
                Log.e(tag != null ? tag : TAG, "Exception", e);
            }
        });

        if (selectionOverlay != null) {
            selectionOverlay.attach(terminalView, new TerminalSelectionOverlay.Callback() {
                @Override
                public void onRightClick(float x, float y, boolean hasSelection) {
                    showTerminalContextMenuAt(x, y, hasSelection, null);
                }

                @Override
                public void onSelectionChanged(boolean hasSelection) {
                    // Selection highlight updates immediately in overlay
                }
            });
        }
    }

    private void applyTerminalFont() {
        Typeface tf = "google_sans".equals(terminalFontMode) ? googleSansRegular : googleSansCodeRegular;
        terminalView.setTypeface(tf);
        terminalView.invalidate();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (handleDesktopShortcut(event.getKeyCode(), event)) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleDesktopShortcut(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE
                && selectionOverlay != null && selectionOverlay.hasSelection()) {
            selectionOverlay.clearSelection();
            return true;
        }
        boolean ctrl = e.isCtrlPressed();
        boolean shift = e.isShiftPressed();
        if (!ctrl) return false;

        if (!shift && keyCode == KeyEvent.KEYCODE_C
                && selectionOverlay != null && selectionOverlay.hasSelection()) {
            copySelectedTextOnly();
            return true;
        }

        if (shift) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_T:
                    createTab(ShellProfile.UBUNTU_CHROOT);
                    return true;
                case KeyEvent.KEYCODE_W:
                    closeCurrentTab();
                    return true;
                case KeyEvent.KEYCODE_N:
                    openNewWindow(ShellProfile.UBUNTU_CHROOT);
                    return true;
                case KeyEvent.KEYCODE_C:
                    copyVisibleSelectionOrLine();
                    return true;
                case KeyEvent.KEYCODE_V:
                    pasteFromClipboard();
                    return true;
                case KeyEvent.KEYCODE_K:
                    toggleExtraKeysBar();
                    return true;
                case KeyEvent.KEYCODE_EQUALS:
                case KeyEvent.KEYCODE_PLUS:
                    adjustTextSize(2);
                    return true;
                case KeyEvent.KEYCODE_MINUS:
                    adjustTextSize(-2);
                    return true;
                case KeyEvent.KEYCODE_TAB:
                    switchRelativeTab(-1);
                    return true;
                default:
                    return false;
            }
        } else {
            switch (keyCode) {
                case KeyEvent.KEYCODE_TAB:
                    switchRelativeTab(1);
                    return true;
                case KeyEvent.KEYCODE_EQUALS:
                case KeyEvent.KEYCODE_PLUS:
                    adjustTextSize(2);
                    return true;
                case KeyEvent.KEYCODE_MINUS:
                    adjustTextSize(-2);
                    return true;
                case KeyEvent.KEYCODE_0:
                    resetTextSize();
                    return true;
                case KeyEvent.KEYCODE_1:
                case KeyEvent.KEYCODE_2:
                case KeyEvent.KEYCODE_3:
                case KeyEvent.KEYCODE_4:
                case KeyEvent.KEYCODE_5:
                case KeyEvent.KEYCODE_6:
                case KeyEvent.KEYCODE_7:
                case KeyEvent.KEYCODE_8:
                case KeyEvent.KEYCODE_9:
                    switchToTabIndex(keyCode - KeyEvent.KEYCODE_1);
                    return true;
                default:
                    return false;
            }
        }
    }

    private void setupExtraKeysBar() {
        extraKeysContainer.removeAllViews();

        addExtraKey("ESC", () -> sendRaw("\u001b"));
        addExtraKey("TAB", () -> sendRaw("\t"));
        ctrlKeyBtn = addToggleExtraKey("CTRL", () -> {
            ctrlSticky = !ctrlSticky;
            updateModifierButtons();
        });
        altKeyBtn = addToggleExtraKey("ALT", () -> {
            altSticky = !altSticky;
            updateModifierButtons();
        });
        addExtraKey("←", () -> sendRaw("\u001b[D"));
        addExtraKey("↓", () -> sendRaw("\u001b[B"));
        addExtraKey("↑", () -> sendRaw("\u001b[A"));
        addExtraKey("→", () -> sendRaw("\u001b[C"));
        addExtraKey("|", () -> sendRaw("|"));
        addExtraKey("~", () -> sendRaw("~"));
        addExtraKey("/", () -> sendRaw("/"));
        addExtraKey("-", () -> sendRaw("-"));
        addExtraKey("^C", () -> sendRaw("\u0003"));
        addExtraKey("粘贴", this::pasteFromClipboard);
        addExtraKey("claude", () -> sendRaw("claude\n"));
    }

    private TextView addExtraKey(String label, Runnable action) {
        TextView btn = createExtraKeyButton(label);
        btn.setOnClickListener(v -> {
            action.run();
            terminalView.requestFocus();
        });
        extraKeysContainer.addView(btn);
        return btn;
    }

    private TextView addToggleExtraKey(String label, Runnable action) {
        TextView btn = createExtraKeyButton(label);
        btn.setOnClickListener(v -> {
            action.run();
            terminalView.requestFocus();
        });
        extraKeysContainer.addView(btn);
        return btn;
    }

    private TextView createExtraKeyButton(String label) {
        TextView btn = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dpToPx(28)
        );
        lp.setMarginEnd(dpToPx(5));
        btn.setLayoutParams(lp);
        btn.setMinWidth(dpToPx(38));
        btn.setPadding(dpToPx(9), 0, dpToPx(9), 0);
        btn.setGravity(Gravity.CENTER);
        btn.setText(label);
        btn.setTextColor(0xFFE6E6E6);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btn.setTypeface(googleSansMedium);
        btn.setBackgroundResource(R.drawable.win11_extra_key_bg);
        return btn;
    }

    private void updateModifierButtons() {
        if (ctrlKeyBtn != null) {
            ctrlKeyBtn.setBackgroundResource(ctrlSticky ? R.drawable.win11_extra_key_active_bg : R.drawable.win11_extra_key_bg);
            ctrlKeyBtn.setTextColor(ctrlSticky ? 0xFF001E2C : 0xFFE6E6E6);
        }
        if (altKeyBtn != null) {
            altKeyBtn.setBackgroundResource(altSticky ? R.drawable.win11_extra_key_active_bg : R.drawable.win11_extra_key_bg);
            altKeyBtn.setTextColor(altSticky ? 0xFF001E2C : 0xFFE6E6E6);
        }
    }

    private void resetStickyModifiersLater() {
        rootLayout.post(() -> {
            ctrlSticky = false;
            altSticky = false;
            updateModifierButtons();
        });
    }

    private void sendRaw(String text) {
        TerminalSession session = terminalView.getCurrentSession();
        if (session != null && session.isRunning()) {
            session.write(text);
        }
    }

    private void createTab(ShellProfile profile) {
        if (!serviceBound || terminalService == null) return;
        terminalService.createSession(windowId, profile);
    }

    private void closeCurrentTab() {
        if (!serviceBound || terminalService == null) return;
        TerminalService.SessionEntry active = terminalService.getActiveSession(windowId);
        if (active == null) {
            finishAndRemoveTask();
            return;
        }
        boolean empty = terminalService.closeSession(windowId, active.id);
        if (empty) {
            finishAndRemoveTask();
        }
    }

    private void closeTab(String sessionId) {
        if (!serviceBound || terminalService == null) return;
        boolean empty = terminalService.closeSession(windowId, sessionId);
        if (empty) {
            finishAndRemoveTask();
        }
    }

    private void switchRelativeTab(int delta) {
        if (!serviceBound || terminalService == null) return;
        List<TerminalService.SessionEntry> list = terminalService.getSessions(windowId);
        if (list.size() <= 1) return;
        TerminalService.SessionEntry active = terminalService.getActiveSession(windowId);
        int cur = 0;
        for (int i = 0; i < list.size(); i++) {
            if (active != null && list.get(i).id.equals(active.id)) {
                cur = i;
                break;
            }
        }
        int next = (cur + delta + list.size()) % list.size();
        terminalService.setActiveSession(windowId, list.get(next).id);
    }

    private void switchToTabIndex(int index) {
        if (!serviceBound || terminalService == null) return;
        List<TerminalService.SessionEntry> list = terminalService.getSessions(windowId);
        if (index >= 0 && index < list.size()) {
            terminalService.setActiveSession(windowId, list.get(index).id);
        }
    }

    private void openNewWindow(ShellProfile profile) {
        String newWindowId = "win-" + UUID.randomUUID().toString().substring(0, 8);
        Intent intent = new Intent(this, TerminalActivity.class);
        intent.setData(Uri.parse("exterm://window/" + newWindowId));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_NEW_DOCUMENT
                | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        intent.putExtra(EXTRA_WINDOW_ID, newWindowId);
        intent.putExtra(EXTRA_INITIAL_PROFILE, profile.id);
        startActivity(intent, buildNewWindowLaunchOptions(-1f, -1f));
    }

    private void detachTabToNewWindow(String sessionId) {
        detachTabToNewWindow(sessionId, -1f, -1f);
    }

    private void detachTabToNewWindow(String sessionId, float dropScreenX, float dropScreenY) {
        if (!serviceBound || terminalService == null) return;
        List<TerminalService.SessionEntry> list = terminalService.getSessions(windowId);
        if (list.size() <= 1) {
            Toast.makeText(this, "当前窗口仅剩 1 个标签页", Toast.LENGTH_SHORT).show();
            return;
        }
        String newWindowId = "win-" + UUID.randomUUID().toString().substring(0, 8);
        boolean moved = terminalService.moveSessionToWindow(windowId, sessionId, newWindowId);
        if (!moved) return;

        Intent intent = new Intent(this, TerminalActivity.class);
        intent.setData(Uri.parse("exterm://window/" + newWindowId));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_NEW_DOCUMENT
                | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        intent.putExtra(EXTRA_WINDOW_ID, newWindowId);
        intent.putExtra(EXTRA_ADOPT_EXISTING, true);
        startActivity(intent, buildNewWindowLaunchOptions(dropScreenX, dropScreenY));
    }

    @Nullable
    private Bundle buildNewWindowLaunchOptions(float dropScreenX, float dropScreenY) {
        try {
            ActivityOptions opts = ActivityOptions.makeBasic();
            Display display = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                    ? getDisplay()
                    : getWindowManager().getDefaultDisplay();
            if (display != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                opts.setLaunchDisplayId(display.getDisplayId());
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode()) {
                int[] curLoc = new int[2];
                rootLayout.getLocationOnScreen(curLoc);
                int curW = Math.max(dpToPx(480), rootLayout.getWidth());
                int curH = Math.max(dpToPx(340), rootLayout.getHeight());

                int dispW = getResources().getDisplayMetrics().widthPixels;
                int dispH = getResources().getDisplayMetrics().heightPixels;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Rect maxBounds = getWindowManager().getMaximumWindowMetrics().getBounds();
                    if (maxBounds.width() > 0 && maxBounds.height() > 0) {
                        dispW = maxBounds.width();
                        dispH = maxBounds.height();
                    }
                }

                int left;
                int top;
                if (dropScreenX >= 0f && dropScreenY >= 0f) {
                    left = Math.round(dropScreenX - curW * 0.25f);
                    top = Math.round(dropScreenY - dpToPx(24));
                } else {
                    left = curLoc[0] + dpToPx(48);
                    top = curLoc[1] + dpToPx(48);
                }

                int w = Math.min(curW, Math.max(dpToPx(420), dispW - dpToPx(40)));
                int h = Math.min(curH, Math.max(dpToPx(300), dispH - dpToPx(80)));
                left = Math.max(dpToPx(16), Math.min(left, Math.max(dpToPx(16), dispW - w - dpToPx(16))));
                top = Math.max(dpToPx(32), Math.min(top, Math.max(dpToPx(32), dispH - h - dpToPx(48))));
                opts.setLaunchBounds(new Rect(left, top, left + w, top + h));
            }
            return opts.toBundle();
        } catch (Exception e) {
            Log.w(TAG, "Unable to build launch options", e);
            return null;
        }
    }

    private void refreshTabsAndAttachActive() {
        if (!serviceBound || terminalService == null) return;
        List<TerminalService.SessionEntry> sessions = terminalService.getSessions(windowId);
        if (sessions.isEmpty()) {
            finishAndRemoveTask();
            return;
        }
        TerminalService.SessionEntry active = terminalService.getActiveSession(windowId);

        tabContainer.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);

        for (int i = 0; i < sessions.size(); i++) {
            TerminalService.SessionEntry entry = sessions.get(i);
            boolean isActive = (active != null && entry.id.equals(active.id));
            boolean nextIsActive = (i + 1 < sessions.size() && active != null && sessions.get(i + 1).id.equals(active.id));

            View tabView = inflater.inflate(R.layout.item_win11_tab, tabContainer, false);
            ImageView icon = tabView.findViewById(R.id.tab_icon);
            TextView title = tabView.findViewById(R.id.tab_title);
            ImageButton closeBtn = tabView.findViewById(R.id.tab_close);
            View sep = tabView.findViewById(R.id.tab_separator);

            icon.setImageResource(entry.profile.iconRes);
            String label = entry.getDisplayTitle();
            if (entry.finished) {
                label = "[已退出] " + label;
            }
            title.setText(label);

            if (isActive) {
                tabView.setBackground(createActiveTabDrawable());
                title.setTextColor(currentTheme.activeTextColor);
                title.setTypeface(googleSansMedium);
                closeBtn.setAlpha(0.95f);
                sep.setVisibility(View.GONE);
            } else {
                tabView.setBackground(createInactiveTabDrawable(false));
                title.setTextColor(currentTheme.inactiveTextColor);
                title.setTypeface(googleSansRegular);
                closeBtn.setAlpha(0.65f);
                sep.setBackgroundColor(currentTheme.dividerColor);
                sep.setVisibility(nextIsActive ? View.GONE : View.VISIBLE);

                tabView.setOnHoverListener((v, event) -> {
                    if (event.getAction() == MotionEvent.ACTION_HOVER_ENTER) {
                        v.setBackground(createInactiveTabDrawable(true));
                    } else if (event.getAction() == MotionEvent.ACTION_HOVER_EXIT) {
                        v.setBackground(createInactiveTabDrawable(false));
                    }
                    return false;
                });
            }

            // Mouse & touch Chrome-style drag to reorder / merge / tear off into standalone window!
            final float[] downPos = new float[2];
            final boolean[] dragStarted = new boolean[1];
            tabView.setOnTouchListener((v, event) -> {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    // Ignore right/middle clicks (handled in GenericMotionListener)
                    if (event.getButtonState() != 0 && (event.getButtonState() & MotionEvent.BUTTON_PRIMARY) == 0) {
                        return false;
                    }
                    downPos[0] = event.getRawX();
                    downPos[1] = event.getRawY();
                    dragStarted[0] = false;
                    if (!tabScroll.canScrollHorizontally(-1) && !tabScroll.canScrollHorizontally(1)) {
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    return false;
                } else if (action == MotionEvent.ACTION_MOVE && !dragStarted[0]) {
                    float dx = event.getRawX() - downPos[0];
                    float dy = event.getRawY() - downPos[1];
                    float dist = (float) Math.hypot(dx, dy);
                    boolean pulledOutVertically = Math.abs(dy) > dpToPx(10);
                    boolean draggedFar = dist > Math.max(touchSlopPx * 1.2f, dpToPx(14));
                    if (pulledOutVertically || draggedFar) {
                        dragStarted[0] = true;
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                        startChromeStyleTabDrag(v, entry);
                        return true;
                    }
                }
                return false;
            });

            tabView.setOnClickListener(v -> {
                if (!isActive) {
                    terminalService.setActiveSession(windowId, entry.id);
                }
                terminalView.requestFocus();
            });

            // Middle click closes tab; right click opens tab menu
            tabView.setOnGenericMotionListener((v, event) -> {
                if (event.getAction() == MotionEvent.ACTION_BUTTON_PRESS) {
                    int btn = event.getActionButton();
                    if (btn == MotionEvent.BUTTON_TERTIARY) {
                        closeTab(entry.id);
                        return true;
                    } else if (btn == MotionEvent.BUTTON_SECONDARY) {
                        showTabContextMenu(v, entry);
                        return true;
                    }
                }
                return false;
            });

            closeBtn.setOnClickListener(v -> closeTab(entry.id));

            tabContainer.addView(tabView);
            if (isActive) {
                final View activeView = tabView;
                tabScroll.post(() -> tabScroll.smoothScrollTo(activeView.getLeft(), 0));
            }
        }

        if (active != null) {
            if (terminalView.getCurrentSession() != active.session) {
                if (selectionOverlay != null) {
                    selectionOverlay.clearSelection();
                }
                terminalView.attachSession(active.session);
            }
            applyThemeToActiveSession();
            terminalView.onScreenUpdated();
            terminalView.requestFocus();
            updateWindowTaskDescription(active.getDisplayTitle());
        }
        tabStripWrapper.post(this::updateCaptionGestureExclusionRects);
        tabStripWrapper.postDelayed(this::updateCaptionGestureExclusionRects, 200);
    }

    private GradientDrawable createActiveTabDrawable() {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(currentTheme.terminalBg);
        float r = dpToPx(8);
        gd.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        gd.setStroke(dpToPx(1), currentTheme.dividerColor);
        return gd;
    }

    private GradientDrawable createInactiveTabDrawable(boolean hovered) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(hovered ? currentTheme.tabHoverBg : Color.TRANSPARENT);
        float r = dpToPx(6);
        gd.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        return gd;
    }

    private void showWin11DropdownMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        Menu menu = popup.getMenu();

        menu.add(0, 101, 0, "Ubuntu 24.04");
        menu.add(0, 102, 1, "Claude Code");
        menu.add(0, 103, 2, "Termux");
        menu.add(0, 104, 3, "Android Shell");
        menu.add(0, 105, 4, "在指定位置打开终端...");

        menu.add(1, 201, 10, "新建窗口");
        if (serviceBound && terminalService != null && terminalService.getSessions(windowId).size() > 1) {
            menu.add(1, 202, 11, "移至新窗口");
        }
        menu.add(1, 203, 12, "线路管理");

        SubMenu themeMenu = menu.addSubMenu(2, 300, 20, "主题");
        int tid = 301;
        for (TerminalTheme theme : TerminalTheme.values()) {
            String prefix = (theme == currentTheme) ? "✓ " : "   ";
            themeMenu.add(2, tid++, 0, prefix + theme.displayName);
        }

        SubMenu viewMenu = menu.addSubMenu(3, 400, 30, "外观与显示");
        boolean isCodeFont = !"google_sans".equals(terminalFontMode);
        boolean keysVisible = extraKeysScroll.getVisibility() == View.VISIBLE;
        viewMenu.add(3, 406, 0, (isCodeFont ? "✓ " : "   ") + "Google Sans Code");
        viewMenu.add(3, 407, 1, (!isCodeFont ? "✓ " : "   ") + "Google Sans");
        viewMenu.add(3, 401, 2, "放大字号");
        viewMenu.add(3, 402, 3, "缩小字号");
        viewMenu.add(3, 403, 4, "默认字号");
        viewMenu.add(3, 404, 5, (keysVisible ? "✓ " : "   ") + "快捷键栏");
        viewMenu.add(3, 405, 6, "清除屏幕");

        menu.add(4, 500, 39, "环境配置");
        menu.add(4, 501, 40, "关于");

        applyGoogleSansToMenu(menu);

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 101) {
                createTab(ShellProfile.UBUNTU_CHROOT);
                return true;
            } else if (id == 102) {
                createTab(ShellProfile.CLAUDE_DIRECT);
                return true;
            } else if (id == 103) {
                createTab(ShellProfile.TERMUX_NATIVE);
                return true;
            } else if (id == 104) {
                createTab(ShellProfile.ANDROID_ROOT);
                return true;
            } else if (id == 105) {
                openFolderPickerForTerminal();
                return true;
            } else if (id == 201) {
                openNewWindow(ShellProfile.UBUNTU_CHROOT);
                return true;
            } else if (id == 202) {
                TerminalService.SessionEntry active = terminalService.getActiveSession(windowId);
                if (active != null) detachTabToNewWindow(active.id);
                return true;
            } else if (id == 203) {
                showCcSwitchManager();
                return true;
            } else if (id >= 301 && id < 301 + TerminalTheme.values().length) {
                applyTheme(TerminalTheme.values()[id - 301]);
                return true;
            } else if (id == 401) {
                adjustTextSize(2);
                return true;
            } else if (id == 402) {
                adjustTextSize(-2);
                return true;
            } else if (id == 403) {
                resetTextSize();
                return true;
            } else if (id == 404) {
                toggleExtraKeysBar();
                return true;
            } else if (id == 405) {
                sendRaw("\u000c");
                return true;
            } else if (id == 406) {
                terminalFontMode = "google_sans_code";
                prefs.edit().putString(KEY_TERMINAL_FONT, terminalFontMode).apply();
                applyTerminalFont();
                return true;
            } else if (id == 407) {
                terminalFontMode = "google_sans";
                prefs.edit().putString(KEY_TERMINAL_FONT, terminalFontMode).apply();
                applyTerminalFont();
                return true;
            } else if (id == 500) {
                showSetupWizard();
                return true;
            } else if (id == 501) {
                showAboutDialog();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void showAboutDialog() {
        String versionName = "1.1.3";
        try {
            versionName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dpToPx(24), dpToPx(22), dpToPx(24), dpToPx(16));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(0xFF242424);
        cardBg.setCornerRadius(dpToPx(12));
        cardBg.setStroke(dpToPx(1), 0xFF3A3A3A);
        card.setBackground(cardBg);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView iconView = new ImageView(this);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dpToPx(42), dpToPx(42));
        iconLp.setMarginEnd(dpToPx(14));
        iconView.setLayoutParams(iconLp);
        iconView.setImageResource(R.mipmap.ic_launcher);
        header.addView(iconView);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView appTitle = new TextView(this);
        appTitle.setText("ExTerm WorkStation");
        appTitle.setTextColor(0xFFF5F5F5);
        appTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        appTitle.setTypeface(googleSansBold);
        titleCol.addView(appTitle);

        TextView versionText = new TextView(this);
        versionText.setText("版本 " + versionName);
        versionText.setTextColor(0xFFA0A0A0);
        versionText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        versionText.setTypeface(googleSansRegular);
        titleCol.addView(versionText);

        header.addView(titleCol);
        card.addView(header);

        TextView desc = new TextView(this);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dpToPx(16);
        desc.setLayoutParams(descLp);
        desc.setText("面向桌面模式的多标签、多窗口终端，集成 Ubuntu 24.04 ARM64（Root chroot）与 Claude Code 开发环境。");
        desc.setTextColor(0xFFD6D6D6);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        desc.setLineSpacing(dpToPx(3), 1.0f);
        desc.setTypeface(googleSansRegular);
        card.addView(desc);

        LinearLayout copyrightBox = new LinearLayout(this);
        copyrightBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        boxLp.topMargin = dpToPx(16);
        copyrightBox.setLayoutParams(boxLp);
        copyrightBox.setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12));
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(0xFF1A1A1A);
        boxBg.setCornerRadius(dpToPx(8));
        boxBg.setStroke(dpToPx(1), 0xFF323232);
        copyrightBox.setBackground(boxBg);

        TextView copyrightTitle = new TextView(this);
        copyrightTitle.setText("版权所有 © 2026 北京大学 季一舟（Axton JI）");
        copyrightTitle.setTextColor(0xFFFFFFFF);
        copyrightTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        copyrightTitle.setTypeface(googleSansMedium);
        copyrightBox.addView(copyrightTitle);

        TextView ncNotice = new TextView(this);
        LinearLayout.LayoutParams ncLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ncLp.topMargin = dpToPx(6);
        ncNotice.setLayoutParams(ncLp);
        ncNotice.setText("严禁商用：本软件及源代码仅限个人学习、科研与非商业用途，未经版权人书面授权严禁任何形式的商业使用、打包售卖或商业集成。");
        ncNotice.setTextColor(0xFFF2B8B5);
        ncNotice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        ncNotice.setLineSpacing(dpToPx(2), 1.0f);
        ncNotice.setTypeface(googleSansRegular);
        copyrightBox.addView(ncNotice);

        card.addView(copyrightBox);

        LinearLayout btnRow = new LinearLayout(this);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dpToPx(18);
        btnRow.setLayoutParams(rowLp);
        btnRow.setGravity(Gravity.END);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(card)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        TextView btnLicense = createDialogActionButton("许可协议", false);
        btnLicense.setOnClickListener(v -> {
            dialog.dismiss();
            showLicenseDialog();
        });
        btnRow.addView(btnLicense);

        TextView btnClose = createDialogActionButton("关闭", true);
        LinearLayout.LayoutParams closeLp = (LinearLayout.LayoutParams) btnClose.getLayoutParams();
        closeLp.setMarginStart(dpToPx(8));
        btnClose.setOnClickListener(v -> dialog.dismiss());
        btnRow.addView(btnClose);

        card.addView(btnRow);
        dialog.show();
    }

    private void showLicenseDialog() {
        StringBuilder sb = new StringBuilder();
        try (InputStream is = getAssets().open("LICENSE.txt");
             BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        } catch (Exception e) {
            sb.append("版权所有 © 2026 北京大学 季一舟（Axton JI）\n严禁商用。");
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dpToPx(22), dpToPx(20), dpToPx(22), dpToPx(16));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(0xFF242424);
        cardBg.setCornerRadius(dpToPx(12));
        cardBg.setStroke(dpToPx(1), 0xFF3A3A3A);
        card.setBackground(cardBg);

        TextView title = new TextView(this);
        title.setText("非商业开源许可协议");
        title.setTextColor(0xFFF5F5F5);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        title.setTypeface(googleSansBold);
        card.addView(title);

        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpToPx(320));
        scrollLp.topMargin = dpToPx(12);
        scroll.setLayoutParams(scrollLp);

        TextView body = new TextView(this);
        body.setText(sb.toString().trim());
        body.setTextColor(0xFFD8D8D8);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        body.setLineSpacing(dpToPx(3), 1.0f);
        body.setTypeface(googleSansRegular);
        body.setTextIsSelectable(true);
        scroll.addView(body);
        card.addView(scroll);

        LinearLayout btnRow = new LinearLayout(this);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dpToPx(14);
        btnRow.setLayoutParams(rowLp);
        btnRow.setGravity(Gravity.END);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(card)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        TextView btnClose = createDialogActionButton("关闭", true);
        btnClose.setOnClickListener(v -> dialog.dismiss());
        btnRow.addView(btnClose);
        card.addView(btnRow);

        dialog.show();
    }

    private TextView createDialogActionButton(String label, boolean primary) {
        TextView btn = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dpToPx(36));
        btn.setLayoutParams(lp);
        btn.setMinWidth(dpToPx(76));
        btn.setPadding(dpToPx(16), 0, dpToPx(16), 0);
        btn.setGravity(Gravity.CENTER);
        btn.setText(label);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setTypeface(googleSansMedium);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dpToPx(6));
        if (primary) {
            bg.setColor(0xFF60CDFF);
            btn.setTextColor(0xFF001E2C);
        } else {
            bg.setColor(0xFF333333);
            bg.setStroke(dpToPx(1), 0xFF474747);
            btn.setTextColor(0xFFF0F0F0);
        }
        btn.setBackground(bg);
        return btn;
    }

    private void showTabContextMenu(View anchor, TerminalService.SessionEntry entry) {
        PopupMenu popup = new PopupMenu(this, anchor);
        Menu menu = popup.getMenu();
        menu.add(0, 1, 0, "复制标签页");
        menu.add(0, 2, 1, "移至新窗口");
        menu.add(0, 3, 2, "关闭标签页");
        applyGoogleSansToMenu(menu);

        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    createTab(entry.profile);
                    return true;
                case 2:
                    detachTabToNewWindow(entry.id);
                    return true;
                case 3:
                    closeTab(entry.id);
                    return true;
                default:
                    return false;
            }
        });
        popup.show();
    }

    private void openFolderPickerForTerminal() {
        createFolderPickerDialog().show();
    }

    private FolderPickerDialog createFolderPickerDialog() {
        return new FolderPickerDialog(
                this,
                googleSansRegular,
                googleSansMedium,
                googleSansBold,
                new FolderPickerDialog.Callback() {
                    @Override
                    public void onRequestSystemPicker() {
                        try {
                            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                            folderTreeLauncher.launch(intent);
                        } catch (Exception e) {
                            Toast.makeText(TerminalActivity.this, "系统文件选择器不可用，请使用内置目录列表", Toast.LENGTH_SHORT).show();
                            createFolderPickerDialog().show();
                        }
                    }

                    @Override
                    public void onOpenTerminalAt(String path, ShellProfile profile) {
                        if (serviceBound && terminalService != null) {
                            terminalService.createSessionAt(windowId, profile, path);
                        }
                    }
                }
        );
    }

    @Nullable
    private String resolveTreeUriToPath(@Nullable Uri treeUri) {
        if (treeUri == null) return null;
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            if (docId == null || docId.isEmpty()) return null;
            int colon = docId.indexOf(':');
            if (colon < 0) return null;
            String volume = docId.substring(0, colon);
            String rel = docId.substring(colon + 1);
            if ("primary".equalsIgnoreCase(volume)) {
                return rel.isEmpty() ? "/storage/emulated/0" : "/storage/emulated/0/" + rel;
            }
            if ("home".equalsIgnoreCase(volume)) {
                return rel.isEmpty() ? "/storage/emulated/0/Documents" : "/storage/emulated/0/Documents/" + rel;
            }
            if ("raw".equalsIgnoreCase(volume)) {
                return rel;
            }
            // External SD / USB OTG volume
            return rel.isEmpty() ? "/storage/" + volume : "/storage/" + volume + "/" + rel;
        } catch (Exception e) {
            Log.w(TAG, "Unable to resolve tree URI: " + treeUri, e);
            return null;
        }
    }

    private void showTerminalContextMenuAt(float x, float y, boolean hasSelection, @Nullable MotionEvent longPressEvent) {
        View anchor = terminalView;
        if (contextMenuAnchor != null && terminalContainer != null) {
            int maxW = Math.max(1, terminalContainer.getWidth() - dpToPx(2));
            int maxH = Math.max(1, terminalContainer.getHeight() - dpToPx(2));
            int ax = Math.max(0, Math.min(Math.round(x), maxW));
            int ay = Math.max(0, Math.min(Math.round(y), maxH));
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) contextMenuAnchor.getLayoutParams();
            lp.leftMargin = ax;
            lp.topMargin = ay;
            contextMenuAnchor.setLayoutParams(lp);
            anchor = contextMenuAnchor;
        }

        PopupMenu popup = new PopupMenu(this, anchor);
        Menu menu = popup.getMenu();
        if (hasSelection) {
            menu.add(0, 10, 0, "复制");
            menu.add(0, 1, 1, "粘贴");
            menu.add(0, 11, 2, "清除选区");
            menu.add(0, 12, 3, "全选当前屏幕");
        } else {
            menu.add(0, 1, 0, "粘贴");
            menu.add(0, 12, 1, "全选当前屏幕");
            menu.add(0, 2, 2, "复制可见内容");
            if (longPressEvent != null) {
                menu.add(0, 13, 3, "触屏自由选字");
            }
        }
        menu.add(1, 7, 10, "在指定位置打开终端...");
        menu.add(1, 3, 11, "新建标签页");
        menu.add(1, 4, 12, "新建窗口");
        menu.add(1, 5, 13, "启动 Claude");
        menu.add(1, 6, 14, "清除屏幕");
        applyGoogleSansToMenu(menu);

        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 10:
                    copySelectedTextOnly();
                    return true;
                case 11:
                    if (selectionOverlay != null) selectionOverlay.clearSelection();
                    return true;
                case 12:
                    if (selectionOverlay != null) selectionOverlay.selectAllVisible();
                    return true;
                case 13:
                    if (longPressEvent != null) {
                        terminalView.startTextSelectionMode(longPressEvent);
                    }
                    return true;
                case 1:
                    pasteFromClipboard();
                    return true;
                case 2:
                    copyVisibleSelectionOrLine();
                    return true;
                case 7:
                    openFolderPickerForTerminal();
                    return true;
                case 3:
                    createTab(ShellProfile.UBUNTU_CHROOT);
                    return true;
                case 4:
                    openNewWindow(ShellProfile.UBUNTU_CHROOT);
                    return true;
                case 5:
                    sendRaw("claude\n");
                    return true;
                case 6:
                    if (selectionOverlay != null) selectionOverlay.clearSelection();
                    sendRaw("\u000c");
                    return true;
                default:
                    return false;
            }
        });
        popup.show();
    }

    private void applyTheme(TerminalTheme theme) {
        currentTheme = theme;
        prefs.edit().putString(KEY_THEME, theme.id).apply();

        rootLayout.setBackgroundColor(theme.terminalBg);
        tabStripWrapper.setBackgroundColor(theme.tabStripBg);
        tabStripDivider.setBackgroundColor(theme.dividerColor);
        newTabDivider.setBackgroundColor(theme.dividerColor);
        terminalContainer.setBackgroundColor(theme.terminalBg);
        terminalView.setBackgroundColor(theme.terminalBg);
        extraKeysScroll.setBackgroundColor(theme.extraKeysBg);

        Window window = getWindow();
        window.setStatusBarColor(theme.tabStripBg);
        window.setNavigationBarColor(theme.terminalBg);
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, window.getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
        }
        applyTransparentCaptionBarAppearance();

        applyThemeToActiveSession();
        if (serviceBound) {
            refreshTabsAndAttachActive();
        }
    }

    private void applyThemeToActiveSession() {
        TerminalSession session = terminalView.getCurrentSession();
        if (session == null) return;
        TerminalEmulator emulator = session.getEmulator();
        if (emulator == null) return;

        TerminalColorScheme scheme = new TerminalColorScheme();
        scheme.updateWith(currentTheme.toColorProperties());
        System.arraycopy(
                scheme.mDefaultColors,
                0,
                emulator.mColors.mCurrentColors,
                0,
                TextStyle.NUM_INDEXED_COLORS
        );
        terminalView.invalidate();
    }

    private void adjustTextSize(int deltaPx) {
        int minPx = dpToPx(10);
        int maxPx = dpToPx(28);
        currentTextSizePx = Math.max(minPx, Math.min(maxPx, currentTextSizePx + deltaPx));
        prefs.edit().putInt(KEY_TEXT_SIZE_PX, currentTextSizePx).apply();
        terminalView.setTextSize(currentTextSizePx);
    }

    private void resetTextSize() {
        currentTextSizePx = dpToPx(isWideDesktopMode() ? 15 : 13);
        prefs.edit().putInt(KEY_TEXT_SIZE_PX, currentTextSizePx).apply();
        terminalView.setTextSize(currentTextSizePx);
    }

    private void toggleExtraKeysBar() {
        boolean currentlyVisible = extraKeysScroll.getVisibility() == View.VISIBLE;
        extraKeysMode = currentlyVisible ? 0 : 1;
        prefs.edit().putInt(KEY_EXTRA_KEYS_MODE, extraKeysMode).apply();
        updateExtraKeysVisibility();
    }

    private void updateExtraKeysVisibility() {
        boolean show;
        if (extraKeysMode == 1) {
            show = true;
        } else if (extraKeysMode == 0) {
            show = false;
        } else {
            show = !isWideDesktopMode() && !hasPhysicalKeyboard();
        }
        extraKeysScroll.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private boolean isWideDesktopMode() {
        return getResources().getConfiguration().screenWidthDp >= 700;
    }

    private boolean hasPhysicalKeyboard() {
        int[] ids = InputDevice.getDeviceIds();
        for (int id : ids) {
            InputDevice dev = InputDevice.getDevice(id);
            if (dev != null && !dev.isVirtual()
                    && (dev.getSources() & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
                    && dev.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC) {
                return true;
            }
        }
        return false;
    }

    private void showSoftKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(terminalView, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private boolean copySelectedTextOnly() {
        if (selectionOverlay == null || !selectionOverlay.hasSelection()) {
            return false;
        }
        String selected = selectionOverlay.getSelectedText();
        if (selected == null || selected.isEmpty()) {
            selectionOverlay.clearSelection();
            return false;
        }
        copyTextToClipboard(selected);
        selectionOverlay.clearSelection();
        Toast.makeText(this, "已复制 " + selected.length() + " 个字符", Toast.LENGTH_SHORT).show();
        return true;
    }

    private void copyVisibleSelectionOrLine() {
        if (copySelectedTextOnly()) {
            return;
        }
        TerminalSession session = terminalView.getCurrentSession();
        if (session == null || session.getEmulator() == null) return;
        String raw = session.getEmulator().getScreen().getTranscriptTextWithoutJoinedLines();
        if (raw == null) return;
        String text = raw.trim();
        if (text.isEmpty()) return;
        if (text.length() > 4000) {
            text = text.substring(text.length() - 4000);
        }
        copyTextToClipboard(text);
        Toast.makeText(this, "已复制可见终端文本", Toast.LENGTH_SHORT).show();
    }

    private void copyTextToClipboard(String text) {
        if (text == null || text.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("ExTerm", text));
        }
    }

    private void pasteFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) return;
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return;
        CharSequence seq = clip.getItemAt(0).coerceToText(this);
        if (seq != null && seq.length() > 0) {
            TerminalSession session = terminalView.getCurrentSession();
            if (session != null && session.isRunning()) {
                session.getEmulator().paste(seq.toString());
            }
        }
    }

    private void updateWindowTaskDescription(String title) {
        String label = "ExTerm - " + title;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setTaskDescription(new ActivityManager.TaskDescription.Builder()
                    .setLabel(label)
                    .setPrimaryColor(currentTheme.tabStripBg)
                    .build());
        } else {
            setTaskDescription(new ActivityManager.TaskDescription(label));
        }
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    // --- TerminalService.WindowListener ---

    @Override
    public void onSessionsChanged(String changedWindowId) {
        if (!windowId.equals(changedWindowId)) return;
        runOnUiThread(this::refreshTabsAndAttachActive);
    }

    @Override
    public void onTextChanged(TerminalService.SessionEntry entry) {
        runOnUiThread(() -> {
            if (terminalView.getCurrentSession() == entry.session) {
                terminalView.onScreenUpdated();
                if (selectionOverlay != null) {
                    selectionOverlay.refreshOverlay();
                }
            }
        });
    }

    @Override
    public void onTitleChanged(TerminalService.SessionEntry entry) {
        runOnUiThread(this::refreshTabsAndAttachActive);
    }

    @Override
    public void onSessionFinished(TerminalService.SessionEntry entry) {
        runOnUiThread(() -> {
            if (terminalView.getCurrentSession() == entry.session) {
                terminalView.onScreenUpdated();
            }
            refreshTabsAndAttachActive();
        });
    }

    @Override
    public void onCopyTextToClipboard(TerminalService.SessionEntry entry, String text) {
        runOnUiThread(() -> copyTextToClipboard(text));
    }

    @Override
    public void onPasteTextFromClipboard(TerminalService.SessionEntry entry) {
        runOnUiThread(this::pasteFromClipboard);
    }

    @Override
    public void onBell(TerminalService.SessionEntry entry) {
    }

    @Override
    public void onColorsChanged(TerminalService.SessionEntry entry) {
        runOnUiThread(() -> {
            if (terminalView.getCurrentSession() == entry.session) {
                terminalView.onScreenUpdated();
            }
        });
    }

    @Override
    public void onCursorStateChanged(TerminalService.SessionEntry entry, boolean state) {
        runOnUiThread(() -> terminalView.setTerminalCursorBlinkerState(state, false));
    }
}
