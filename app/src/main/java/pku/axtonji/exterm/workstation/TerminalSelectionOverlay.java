package pku.axtonji.exterm.workstation;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.Nullable;

import com.termux.terminal.TerminalBuffer;
import com.termux.terminal.TerminalEmulator;
import com.termux.view.TerminalRenderer;
import com.termux.view.TerminalView;

/**
 * Transparent overlay drawn directly above TerminalView to provide desktop-grade
 * mouse text selection (left-drag, double-click word, triple-click line) and
 * reliable right-click context menu interception (before TerminalView swallows it).
 */
public class TerminalSelectionOverlay extends View {

    public interface Callback {
        void onRightClick(float x, float y, boolean hasSelection);
        void onSelectionChanged(boolean hasSelection);
    }

    private TerminalView terminalView;
    private Callback callback;

    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Selection endpoints in transcript-relative (col, row) coordinates
    private boolean hasSelection = false;
    private boolean isDraggingSelection = false;
    private int anchorCol, anchorRow;
    private int endCol, endRow;

    // Mouse state tracking
    private float downX, downY;
    private boolean primaryMouseDown = false;
    private boolean secondaryMouseDown = false;
    private boolean forwardingCancel = false;
    private long lastRightClickTime = 0L;

    // Multi-click (double-click word, triple-click line) tracking
    private long lastPrimaryDownTime = 0L;
    private float lastPrimaryDownX = -999f;
    private float lastPrimaryDownY = -999f;
    private int clickStreak = 0;

    private final float dragThresholdPx;
    private final float multiClickSlopPx;

    public TerminalSelectionOverlay(Context context) {
        this(context, null);
    }

    public TerminalSelectionOverlay(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TerminalSelectionOverlay(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);

        highlightPaint.setStyle(Paint.Style.FILL);
        highlightPaint.setColor(0x5A60CDFF); // Fluent sky-blue translucent highlight

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density));
        borderPaint.setColor(0x8860CDFF);

        float density = getResources().getDisplayMetrics().density;
        dragThresholdPx = Math.max(4f * density, 6f);
        multiClickSlopPx = 18f * density;
    }

    public void attach(TerminalView tv, Callback cb) {
        this.terminalView = tv;
        this.callback = cb;

        // Intercept mouse touch events BEFORE TerminalView.onTouchEvent swallows right-click
        // or turns left-drag into touch scroll.
        tv.setOnTouchListener((v, event) -> handleTerminalTouch(event));
        tv.setOnGenericMotionListener((v, event) -> handleTerminalGenericMotion(event));
    }

    public void setAccentColor(int rgbColor) {
        int rgb = rgbColor & 0x00FFFFFF;
        highlightPaint.setColor(0x55000000 | rgb);
        borderPaint.setColor(0x88000000 | rgb);
        invalidate();
    }

    public boolean hasSelection() {
        return hasSelection;
    }

    public boolean isDraggingSelection() {
        return isDraggingSelection;
    }

    public void clearSelection() {
        if (hasSelection || isDraggingSelection) {
            hasSelection = false;
            isDraggingSelection = false;
            invalidate();
            if (callback != null) {
                callback.onSelectionChanged(false);
            }
        }
    }

    public void selectAllVisible() {
        if (terminalView == null || terminalView.mEmulator == null) return;
        TerminalEmulator emu = terminalView.mEmulator;
        int topRow = terminalView.getTopRow();
        anchorCol = 0;
        anchorRow = topRow;
        endCol = Math.max(0, emu.mColumns - 1);
        endRow = topRow + Math.max(0, emu.mRows - 1);
        hasSelection = true;
        isDraggingSelection = false;
        invalidate();
        if (callback != null) {
            callback.onSelectionChanged(true);
        }
    }

    @Nullable
    public String getSelectedText() {
        if (!hasSelection || terminalView == null || terminalView.mEmulator == null) {
            return null;
        }
        int[] norm = getNormalizedSelection();
        if (norm == null) return null;
        try {
            String text = terminalView.mEmulator.getSelectedText(norm[0], norm[1], norm[2], norm[3]);
            if (text != null && !text.isEmpty()) {
                return text;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public void refreshOverlay() {
        if (hasSelection) {
            invalidate();
        }
    }

    private boolean isMouseEvent(MotionEvent event) {
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            return true;
        }
        if (event.getPointerCount() > 0) {
            int tool = event.getToolType(0);
            return tool == MotionEvent.TOOL_TYPE_MOUSE || tool == MotionEvent.TOOL_TYPE_STYLUS;
        }
        return false;
    }

    private boolean handleTerminalGenericMotion(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_BUTTON_PRESS
                && event.getActionButton() == MotionEvent.BUTTON_SECONDARY) {
            dispatchRightClickDedup(event.getX(), event.getY());
            return true;
        }
        if (action == MotionEvent.ACTION_SCROLL && hasSelection) {
            // Let TerminalView scroll normally, then repaint selection overlay in new scroll position
            post(this::invalidate);
        }
        return false;
    }

    private boolean handleTerminalTouch(MotionEvent event) {
        if (forwardingCancel) {
            return false;
        }
        if (terminalView == null || terminalView.mEmulator == null || terminalView.mRenderer == null) {
            return false;
        }

        int action = event.getActionMasked();
        int buttons = event.getButtonState();

        // 1. Always intercept right-click (secondary button) before TerminalView.onTouchEvent swallows it
        if (action == MotionEvent.ACTION_DOWN && (buttons & MotionEvent.BUTTON_SECONDARY) != 0) {
            secondaryMouseDown = true;
            dispatchRightClickDedup(event.getX(), event.getY());
            return true;
        }
        if (secondaryMouseDown) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                secondaryMouseDown = false;
            }
            return true;
        }

        // 2. Non-mouse touch: clear mouse selection on tap and let TerminalView handle touch normally
        if (!isMouseEvent(event)) {
            if (action == MotionEvent.ACTION_DOWN && hasSelection) {
                clearSelection();
            }
            return false;
        }

        // 3. Middle button: let TerminalView paste directly
        if ((buttons & MotionEvent.BUTTON_TERTIARY) != 0) {
            return false;
        }

        // 4. Left mouse button: desktop drag-to-select, double-click word, triple-click line
        if (action == MotionEvent.ACTION_DOWN) {
            boolean primaryPressed = (buttons == 0) || ((buttons & MotionEvent.BUTTON_PRIMARY) != 0);
            if (!primaryPressed) {
                return false;
            }

            terminalView.requestFocus();
            primaryMouseDown = true;
            isDraggingSelection = false;
            downX = event.getX();
            downY = event.getY();

            int[] cell = pointToCell(downX, downY);
            anchorCol = cell[0];
            anchorRow = cell[1];
            endCol = anchorCol;
            endRow = anchorRow;

            long now = event.getEventTime();
            long dt = now - lastPrimaryDownTime;
            float dist = (float) Math.hypot(downX - lastPrimaryDownX, downY - lastPrimaryDownY);
            if (dt <= ViewConfiguration.getDoubleTapTimeout() + 100 && dist <= multiClickSlopPx) {
                clickStreak++;
            } else {
                clickStreak = 1;
            }
            lastPrimaryDownTime = now;
            lastPrimaryDownX = downX;
            lastPrimaryDownY = downY;

            if (clickStreak == 2) {
                selectWordAt(anchorCol, anchorRow);
                return true;
            } else if (clickStreak >= 3) {
                selectLineAt(anchorRow);
                clickStreak = 0;
                return true;
            } else {
                // Single click clears any previous selection
                if (hasSelection) {
                    clearSelection();
                }
                // Let TerminalView also receive focus/click unless user starts dragging
                return false;
            }
        }

        if (action == MotionEvent.ACTION_MOVE && primaryMouseDown) {
            float x = event.getX();
            float y = event.getY();
            if (!isDraggingSelection) {
                float moved = (float) Math.hypot(x - downX, y - downY);
                if (moved >= dragThresholdPx) {
                    isDraggingSelection = true;
                    hasSelection = true;
                    // Cancel TerminalView's internal GestureDetector long-press timer cleanly
                    cancelTerminalGesture(event);
                    if (callback != null) {
                        callback.onSelectionChanged(true);
                    }
                } else {
                    return false;
                }
            }

            // Auto-scroll gently if dragging past top or bottom edge
            int edgeMargin = Math.max(12, terminalView.mRenderer.getFontLineSpacing() / 2);
            if (y < edgeMargin) {
                int minTop = -terminalView.mEmulator.getScreen().getActiveTranscriptRows();
                int nextTop = Math.max(minTop, terminalView.getTopRow() - 1);
                if (nextTop != terminalView.getTopRow()) {
                    terminalView.setTopRow(nextTop);
                    terminalView.invalidate();
                }
            } else if (y > terminalView.getHeight() - edgeMargin) {
                int nextTop = Math.min(0, terminalView.getTopRow() + 1);
                if (nextTop != terminalView.getTopRow()) {
                    terminalView.setTopRow(nextTop);
                    terminalView.invalidate();
                }
            }

            int[] cell = pointToCell(x, y);
            if (cell[0] != endCol || cell[1] != endRow) {
                endCol = cell[0];
                endRow = cell[1];
                invalidate();
            }
            return true;
        }

        if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && primaryMouseDown) {
            primaryMouseDown = false;
            if (isDraggingSelection) {
                isDraggingSelection = false;
                invalidate();
                // Cancel any pending press state inside TerminalView cleanly
                return true;
            }
            return false;
        }

        return false;
    }

    private void cancelTerminalGesture(MotionEvent source) {
        if (terminalView == null) return;
        MotionEvent cancel = MotionEvent.obtain(source);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        forwardingCancel = true;
        try {
            terminalView.onTouchEvent(cancel);
        } finally {
            forwardingCancel = false;
            cancel.recycle();
        }
    }

    private void dispatchRightClickDedup(float x, float y) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastRightClickTime < 150) {
            return;
        }
        lastRightClickTime = now;
        if (callback != null) {
            callback.onRightClick(x, y, hasSelection);
        }
    }

    private int[] pointToCell(float x, float y) {
        TerminalEmulator emu = terminalView.mEmulator;
        TerminalRenderer renderer = terminalView.mRenderer;
        float fontWidth = Math.max(1f, renderer.getFontWidth());
        int lineSpacing = Math.max(1, renderer.getFontLineSpacing());

        int col = (int) Math.floor(x / fontWidth);
        int visRow = (int) Math.floor(y / lineSpacing);
        int row = visRow + terminalView.getTopRow();

        col = Math.max(0, Math.min(col, Math.max(0, emu.mColumns - 1)));
        int minRow = -emu.getScreen().getActiveTranscriptRows();
        int maxRow = Math.max(0, emu.mRows - 1);
        row = Math.max(minRow, Math.min(row, maxRow));
        return new int[]{col, row};
    }

    private void selectWordAt(int col, int row) {
        TerminalEmulator emu = terminalView.mEmulator;
        if (emu == null) return;
        int cols = Math.max(1, emu.mColumns);
        String line = safeGetLineText(emu, row, cols);
        if (line == null || line.isEmpty()) {
            anchorCol = col;
            anchorRow = row;
            endCol = col;
            endRow = row;
        } else {
            int c = Math.max(0, Math.min(col, cols - 1));
            int left = c;
            int right = c;
            boolean startIsSpace = isSpaceAt(emu, row, c);
            while (left > 0 && isSpaceAt(emu, row, left - 1) == startIsSpace) {
                left--;
            }
            while (right < cols - 1 && isSpaceAt(emu, row, right + 1) == startIsSpace) {
                right++;
            }
            anchorCol = left;
            anchorRow = row;
            endCol = right;
            endRow = row;
        }
        hasSelection = true;
        isDraggingSelection = false;
        invalidate();
        if (callback != null) {
            callback.onSelectionChanged(true);
        }
    }

    private void selectLineAt(int row) {
        TerminalEmulator emu = terminalView.mEmulator;
        if (emu == null) return;
        anchorCol = 0;
        anchorRow = row;
        endCol = Math.max(0, emu.mColumns - 1);
        endRow = row;
        hasSelection = true;
        isDraggingSelection = false;
        invalidate();
        if (callback != null) {
            callback.onSelectionChanged(true);
        }
    }

    private String safeGetLineText(TerminalEmulator emu, int row, int cols) {
        try {
            return emu.getSelectedText(0, row, cols - 1, row);
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isSpaceAt(TerminalEmulator emu, int row, int col) {
        try {
            String ch = emu.getSelectedText(col, row, col, row);
            if (ch == null || ch.isEmpty()) return true;
            char c = ch.charAt(0);
            return Character.isWhitespace(c) || c == '│' || c == '─';
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * Returns [x1, y1, x2, y2] ordered so (y1, x1) <= (y2, x2).
     */
    @Nullable
    private int[] getNormalizedSelection() {
        if (!hasSelection) return null;
        int x1 = anchorCol;
        int y1 = anchorRow;
        int x2 = endCol;
        int y2 = endRow;
        if (y1 > y2 || (y1 == y2 && x1 > x2)) {
            int tx = x1; x1 = x2; x2 = tx;
            int ty = y1; y1 = y2; y2 = ty;
        }
        return new int[]{x1, y1, x2, y2};
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!hasSelection || terminalView == null || terminalView.mEmulator == null || terminalView.mRenderer == null) {
            return;
        }
        int[] norm = getNormalizedSelection();
        if (norm == null) return;

        int x1 = norm[0];
        int y1 = norm[1];
        int x2 = norm[2];
        int y2 = norm[3];

        TerminalEmulator emu = terminalView.mEmulator;
        TerminalRenderer renderer = terminalView.mRenderer;
        float fontWidth = renderer.getFontWidth();
        int lineSpacing = renderer.getFontLineSpacing();
        if (fontWidth <= 0f || lineSpacing <= 0) return;

        int topRow = terminalView.getTopRow();
        int visStart = Math.max(y1, topRow);
        int visEnd = Math.min(y2, topRow + emu.mRows - 1);
        if (visStart > visEnd) return;

        int cols = Math.max(1, emu.mColumns);
        for (int row = visStart; row <= visEnd; row++) {
            int startCol = (row == y1) ? x1 : 0;
            int stopCol = (row == y2) ? x2 : (cols - 1);
            if (stopCol < startCol) continue;

            float left = startCol * fontWidth;
            float right = (stopCol + 1) * fontWidth;
            int visRow = row - topRow;
            float top = visRow * lineSpacing;
            float bottom = top + lineSpacing;

            canvas.drawRect(left, top, right, bottom, highlightPaint);
        }
    }
}
