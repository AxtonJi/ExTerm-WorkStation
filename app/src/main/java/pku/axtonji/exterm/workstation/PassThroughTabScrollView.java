package pku.axtonji.exterm.workstation;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.HorizontalScrollView;

/**
 * HorizontalScrollView that does NOT swallow touch/mouse events in the empty
 * area to the right of its tab content, allowing Android Desktop Mode to drag
 * or double-click-maximize the window from the empty tab strip just like Chrome.
 */
public class PassThroughTabScrollView extends HorizontalScrollView {

    public PassThroughTabScrollView(Context context) {
        super(context);
    }

    public PassThroughTabScrollView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public PassThroughTabScrollView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    private boolean isInEmptyCaptionArea(MotionEvent ev) {
        if (getChildCount() == 0) return true;
        View child = getChildAt(0);
        float contentRight = child.getRight() - getScrollX();
        return ev.getX() > contentRight;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && isInEmptyCaptionArea(ev)) {
            return false;
        }
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && isInEmptyCaptionArea(ev)) {
            return false;
        }
        return super.onTouchEvent(ev);
    }
}
