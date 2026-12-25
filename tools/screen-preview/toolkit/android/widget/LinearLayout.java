package android.widget;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

public class LinearLayout extends ViewGroup {
    public static final int HORIZONTAL = 0, VERTICAL = 1;
    private int orientation = HORIZONTAL, gravity = 0x800003 /* START|TOP */;
    public LinearLayout(Context context) { super(context); }
    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        public float weight;
        public int gravity = -1;
        public LayoutParams(int width, int height) { super(width, height); }
        public LayoutParams(int width, int height, float weight) { super(width, height); this.weight = weight; }
    }
    @Override protected ViewGroup.LayoutParams generateDefaultLayoutParams() {
        return orientation == VERTICAL ? new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) : new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
    public int getOrientation() { return orientation; }
    public void setOrientation(int o) { orientation = o; }
    public int getGravity() { return gravity; }
    public void setGravity(int g) { gravity = g; }
    public float getWeightSum() { return 0f; }
    public void setWeightSum(float w) {}

    private static float weightOf(View v) { return v.getLayoutParams() instanceof LayoutParams ? ((LayoutParams) v.getLayoutParams()).weight : 0f; }
    private static int gravOf(View v, int dflt) { int g = v.getLayoutParams() instanceof LayoutParams ? ((LayoutParams) v.getLayoutParams()).gravity : -1; return g == -1 ? dflt : g; }

    @Override protected void onMeasure(int ws, int hs) {
        boolean vert = orientation == VERTICAL;
        int n = getChildCount();
        int pw = getPaddingLeft() + getPaddingRight(), ph = getPaddingTop() + getPaddingBottom();
        int main = 0, cross = 0;
        float totalW = 0;
        int mainSpec = vert ? hs : ws;
        boolean mainFixed = MeasureSpec.getMode(mainSpec) != MeasureSpec.UNSPECIFIED;
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 1) {
                if (totalW <= 0) break;
                int avail = mainFixed ? MeasureSpec.getSize(mainSpec) - (vert ? ph : pw) - main : 0;
                int left = Math.max(0, avail);
                float sum = totalW;
                for (int i = 0; i < n; i++) {
                    View c = getChildAt(i);
                    if (c.getVisibility() == GONE) continue;
                    ViewGroup.LayoutParams p = c.getLayoutParams();
                    float wt = weightOf(c);
                    int dimMain = vert ? p.height : p.width;
                    if (wt <= 0 || dimMain != 0) continue;
                    int share = mainFixed ? Math.round(left * wt / sum) : 0;
                    int cw, ch;
                    if (vert) {
                        cw = childSpec(ws, pw + ml(c) + mr(c), p.width);
                        ch = mainFixed ? MeasureSpec.makeMeasureSpec(share, MeasureSpec.EXACTLY) : MeasureSpec.makeMeasureSpec(Math.max(0, MeasureSpec.getSize(hs) - ph - mt(c) - mb(c)), MeasureSpec.UNSPECIFIED);
                    } else {
                        ch = childSpec(hs, ph + mt(c) + mb(c), p.height);
                        cw = mainFixed ? MeasureSpec.makeMeasureSpec(share, MeasureSpec.EXACTLY) : MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
                    }
                    c.measure(cw, ch);
                    main += vert ? c.getMeasuredHeight() + mt(c) + mb(c) : c.getMeasuredWidth() + ml(c) + mr(c);
                    cross = Math.max(cross, vert ? c.getMeasuredWidth() + ml(c) + mr(c) : c.getMeasuredHeight() + mt(c) + mb(c));
                }
                break;
            }
            for (int i = 0; i < n; i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                ViewGroup.LayoutParams p = c.getLayoutParams();
                float wt = weightOf(c);
                int dimMain = vert ? p.height : p.width;
                if (wt > 0 && dimMain == 0) { totalW += wt; main += vert ? mt(c) + mb(c) : ml(c) + mr(c); continue; }
                int cw, ch;
                if (vert) { cw = childSpec(ws, pw + ml(c) + mr(c), p.width); ch = childSpec(hs, ph + mt(c) + mb(c) + main, p.height); }
                else { cw = childSpec(ws, pw + ml(c) + mr(c) + main, p.width); ch = childSpec(hs, ph + mt(c) + mb(c), p.height); }
                c.measure(cw, ch);
                main += vert ? c.getMeasuredHeight() + mt(c) + mb(c) : c.getMeasuredWidth() + ml(c) + mr(c);
                cross = Math.max(cross, vert ? c.getMeasuredWidth() + ml(c) + mr(c) : c.getMeasuredHeight() + mt(c) + mb(c));
            }
        }
        // a MATCH_PARENT child of an AT_MOST/UNSPECIFIED parent is re-measured against the final cross size
        int crossSize = resolve(Math.max(cross + (vert ? pw : ph), vert ? getMinimumWidth() : getMinimumHeight()), vert ? ws : hs);
        int mainSize = resolve(Math.max(main + (vert ? ph : pw), vert ? getMinimumHeight() : getMinimumWidth()), vert ? hs : ws);
        if (vert) setMeasuredDimension(crossSize, mainSize); else setMeasuredDimension(mainSize, crossSize);
        for (int i = 0; i < n; i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            ViewGroup.LayoutParams p = c.getLayoutParams();
            int dimCross = vert ? p.width : p.height;
            if (dimCross == ViewGroup.LayoutParams.MATCH_PARENT && MeasureSpec.getMode(vert ? ws : hs) != MeasureSpec.EXACTLY) {
                int sz = (vert ? crossSize - pw - ml(c) - mr(c) : crossSize - ph - mt(c) - mb(c));
                if (vert) c.measure(MeasureSpec.makeMeasureSpec(sz, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(c.getMeasuredHeight(), MeasureSpec.EXACTLY));
                else c.measure(MeasureSpec.makeMeasureSpec(c.getMeasuredWidth(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(sz, MeasureSpec.EXACTLY));
            }
        }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        boolean vert = orientation == VERTICAL;
        int n = getChildCount();
        int W = getWidth(), H = getHeight();
        int pl = getPaddingLeft(), pt = getPaddingTop(), pr = getPaddingRight(), pb = getPaddingBottom();
        int used = 0;
        for (int i = 0; i < n; i++) { View c = getChildAt(i); if (c.getVisibility() == GONE) continue; used += vert ? c.getMeasuredHeight() + mt(c) + mb(c) : c.getMeasuredWidth() + ml(c) + mr(c); }
        int pos;
        int g = gravity;
        if (vert) {
            int free = H - pt - pb - used;
            int vg = g & 112;
            pos = pt + (vg == 16 ? free / 2 : vg == 80 ? free : 0);
        } else {
            int free = W - pl - pr - used;
            int hg = hgrav(g);
            pos = pl + (hg == 1 ? free / 2 : hg == 5 ? free : 0);
        }
        for (int i = 0; i < n; i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            if (vert) {
                int cg = gravOf(c, g);
                int hg = hgrav(cg);
                int areaL = pl + ml(c), areaR = W - pr - mr(c);
                int x = hg == 1 ? areaL + (areaR - areaL - cw) / 2 : hg == 5 ? areaR - cw : areaL;
                pos += mt(c);
                c.layout(x, pos, x + cw, pos + ch);
                pos += ch + mb(c);
            } else {
                int cg = gravOf(c, g);
                int vg = cg & 112;
                int areaT = pt + mt(c), areaB = H - pb - mb(c);
                int y = vg == 16 ? areaT + (areaB - areaT - ch) / 2 : vg == 80 ? areaB - ch : areaT;
                pos += ml(c);
                c.layout(pos, y, pos + cw, y + ch);
                pos += cw + mr(c);
            }
        }
    }
}
