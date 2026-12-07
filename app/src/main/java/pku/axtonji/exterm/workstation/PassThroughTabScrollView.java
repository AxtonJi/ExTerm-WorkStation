package pku.axtonji.exterm.workstation;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.HorizontalScrollView;

/**
 * HorizontalScrollView that:
 * 1. Does NOT swallow touch/mouse events in the empty area to the right of tabs,
 *    allowing Android Desktop Mode to drag or double-click-maximize the window.
 * 2. Does NOT steal tab drag-out gestures (vertical pull or drags when tabs do not overflow).
 */
public class PassThroughTabScrollView extends HorizontalScrollView {

    private float downX;
    private float downY;
    private final int touchSlop;

    public PassThroughTabScrollView(Context context) {
        this(context, null);
    }

    public PassThroughTabScrollView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public PassThroughTabScrollView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    private boolean isInEmptyCaptionArea(MotionEvent ev) {
        if (getChildCount() == 0) return true;
        View child = getChildAt(0);
        float contentRight = child.getRight() - getScrollX();
        return ev.getX() > contentRight;
    }

    private boolean hasHorizontalOverflow() {
        return canScrollHorizontally(-1) || canScrollHorizontally(1);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
            downY = ev.getY();
            if (isInEmptyCaptionArea(ev)) {
                return false;
            }
        }
        // Never steal tab drag gestures when tabs fit without horizontal scrolling
        if (!hasHorizontalOverflow()) {
            return false;
        }
        // If user is pulling a tab downward/upward out of the tab strip, don't intercept!
        if (action == MotionEvent.ACTION_MOVE) {
            float dx = Math.abs(ev.getX() - downX);
            float dy = Math.abs(ev.getY() - downY);
            if (dy > touchSlop * 0.6f && dy >= dx * 0.6f) {
                return false;
            }
        }
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && isInEmptyCaptionArea(ev)) {
            return false;
        }
        if (!hasHorizontalOverflow()) {
            return false;
        }
        return super.onTouchEvent(ev);
    }
}
