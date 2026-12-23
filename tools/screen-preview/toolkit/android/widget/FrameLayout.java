package android.widget;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

public class FrameLayout extends ViewGroup {
    public FrameLayout(Context context) { super(context); }
    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        public int gravity = -1;
        public LayoutParams(int width, int height) { super(width, height); }
        public LayoutParams(int width, int height, int gravity) { super(width, height); this.gravity = gravity; }
    }
    @Override protected ViewGroup.LayoutParams generateDefaultLayoutParams() { return new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT); }

    protected int unspecifiedChildHeight() { return 0; }

    @Override protected void onMeasure(int ws, int hs) {
        int n = getChildCount();
        int pw = getPaddingLeft() + getPaddingRight(), ph = getPaddingTop() + getPaddingBottom();
        int mw = 0, mh = 0;
        boolean fillW = MeasureSpec.getMode(ws) != MeasureSpec.EXACTLY, fillH = MeasureSpec.getMode(hs) != MeasureSpec.EXACTLY;
        for (int i = 0; i < n; i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            ViewGroup.LayoutParams p = c.getLayoutParams();
            c.measure(childSpec(ws, pw + ml(c) + mr(c), p.width), childSpec(hs, ph + mt(c) + mb(c), p.height));
            mw = Math.max(mw, c.getMeasuredWidth() + ml(c) + mr(c));
            mh = Math.max(mh, c.getMeasuredHeight() + mt(c) + mb(c));
        }
        int W = resolve(Math.max(mw + pw, getMinimumWidth()), ws), H = resolve(Math.max(mh + ph, getMinimumHeight()), hs);
        setMeasuredDimension(W, H);
        if ((fillW || fillH)) {
            for (int i = 0; i < n; i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                ViewGroup.LayoutParams p = c.getLayoutParams();
                boolean mW = p.width == ViewGroup.LayoutParams.MATCH_PARENT && fillW, mH = p.height == ViewGroup.LayoutParams.MATCH_PARENT && fillH;
                if (mW || mH) c.measure(
                    mW ? MeasureSpec.makeMeasureSpec(W - pw - ml(c) - mr(c), MeasureSpec.EXACTLY) : MeasureSpec.makeMeasureSpec(c.getMeasuredWidth(), MeasureSpec.EXACTLY),
                    mH ? MeasureSpec.makeMeasureSpec(H - ph - mt(c) - mb(c), MeasureSpec.EXACTLY) : MeasureSpec.makeMeasureSpec(c.getMeasuredHeight(), MeasureSpec.EXACTLY));
            }
        }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int W = getWidth(), H = getHeight();
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            int g = c.getLayoutParams() instanceof LayoutParams ? ((LayoutParams) c.getLayoutParams()).gravity : -1;
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            int hg = g == -1 ? 3 : hgrav(g), vg = g == -1 ? 48 : (g & 112);
            int areaL = getPaddingLeft() + ml(c), areaR = W - getPaddingRight() - mr(c);
            int areaT = getPaddingTop() + mt(c), areaB = H - getPaddingBottom() - mb(c);
            int x = hg == 1 ? areaL + (areaR - areaL - cw) / 2 : hg == 5 ? areaR - cw : areaL;
            int y = vg == 16 ? areaT + (areaB - areaT - ch) / 2 : vg == 80 ? areaB - ch : areaT;
            c.layout(x, y, x + cw, y + ch);
        }
    }
}
