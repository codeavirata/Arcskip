package android.widget;
import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;

/** Vertical scroller: the child is measured unbounded and laid out in full; the view clips to its own bounds. */
public class ScrollView extends FrameLayout {
    private boolean fill;
    public int scrollOffset = 0;
    public ScrollView(Context context) { super(context); }
    public boolean isFillViewport() { return fill; }
    public void setFillViewport(boolean b) { fill = b; }
    public boolean isVerticalScrollBarEnabled() { return true; }
    public void setVerticalScrollBarEnabled(boolean b) {}
    public int getOverScrollMode() { return 0; }
    public void setOverScrollMode(int m) {}
    public final void smoothScrollTo(int x, int y) { scrollOffset = y; }
    public void scrollTo(int x, int y) { scrollOffset = y; }
    public int getScrollY() { return scrollOffset; }
    @Override protected void onMeasure(int ws, int hs) {
        View c = getChildAt(0);
        int pw = getPaddingLeft() + getPaddingRight(), ph = getPaddingTop() + getPaddingBottom();
        int ch = 0;
        if (c != null && c.getVisibility() != GONE) {
            ViewGroup.LayoutParams p = c.getLayoutParams();
            c.measure(childSpec(ws, pw + ml(c) + mr(c), p.width), MeasureSpec.makeMeasureSpec(Math.max(0, MeasureSpec.getSize(hs) - ph - mt(c) - mb(c)), MeasureSpec.UNSPECIFIED));
            ch = c.getMeasuredHeight() + mt(c) + mb(c);
        }
        int W = resolve((c == null ? 0 : c.getMeasuredWidth() + ml(c) + mr(c)) + pw, ws);
        int H = resolve(ch + ph, hs);
        setMeasuredDimension(W, H);
        if (fill && c != null && c.getVisibility() != GONE && c.getMeasuredHeight() + mt(c) + mb(c) + ph < H) {
            ViewGroup.LayoutParams p = c.getLayoutParams();
            c.measure(childSpec(ws, pw + ml(c) + mr(c), p.width), MeasureSpec.makeMeasureSpec(H - ph - mt(c) - mb(c), MeasureSpec.EXACTLY));
        }
    }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        View c = getChildAt(0);
        if (c == null || c.getVisibility() == GONE) return;
        int x = getPaddingLeft() + ml(c), y = getPaddingTop() + mt(c) - scrollOffset;
        c.layout(x, y, x + c.getMeasuredWidth(), y + c.getMeasuredHeight());
    }
    @Override protected void dispatchDraw(Canvas canvas) {
        canvas.save();
        canvas.clipRect(0f, 0f, (float) getWidth(), (float) getHeight());
        super.dispatchDraw(canvas);
        canvas.restore();
    }
}
