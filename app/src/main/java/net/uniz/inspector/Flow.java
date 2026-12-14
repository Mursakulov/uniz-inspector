package net.uniz.inspector;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Row of buttons that wraps onto the next line instead of squeezing the last button to zero width (narrow phone screens). */
final class Flow extends ViewGroup {
    Flow(Context c) {
        super(c);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int maxW = MeasureSpec.getSize(widthSpec);
        int x = 0;
        int y = 0;
        int lineH = 0;
        int usedW = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            v.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int w = v.getMeasuredWidth();
            int h = v.getMeasuredHeight();
            if (x > 0 && x + w > maxW) {
                x = 0;
                y += lineH;
                lineH = 0;
            }
            x += w;
            usedW = Math.max(usedW, x);
            lineH = Math.max(lineH, h);
        }
        setMeasuredDimension(maxW, y + lineH);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int maxW = r - l;
        int x = 0;
        int y = 0;
        int lineH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            int w = v.getMeasuredWidth();
            int h = v.getMeasuredHeight();
            if (x > 0 && x + w > maxW) {
                x = 0;
                y += lineH;
                lineH = 0;
            }
            v.layout(x, y, x + w, y + h);
            x += w;
            lineH = Math.max(lineH, h);
        }
    }
}
