package android.widget;
import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;

public class HorizontalScrollView extends FrameLayout {
    private boolean fill;
    public HorizontalScrollView(Context context) { super(context); }
    public boolean isHorizontalScrollBarEnabled() { return true; }
    public void setHorizontalScrollBarEnabled(boolean b) {}
    public boolean isFillViewport() { return fill; }
    public void setFillViewport(boolean b) { fill = b; }
    public int getOverScrollMode() { return 0; }
    public void setOverScrollMode(int m) {}
    public final void smoothScrollTo(int x, int y) {}
    public int getScrollX() { return 0; }
    @Override protected void onMeasure(int ws, int hs) {
        View c = getChildAt(0);
        int pw = getPaddingLeft() + getPaddingRight(), ph = getPaddingTop() + getPaddingBottom();
        if (c != null && c.getVisibility() != GONE) {
            ViewGroup.LayoutParams p = c.getLayoutParams();
            c.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), childSpec(hs, ph + mt(c) + mb(c), p.height));
        }
        int W = resolve((c == null ? 0 : c.getMeasuredWidth()) + pw, ws);
        int H = resolve((c == null ? 0 : c.getMeasuredHeight() + mt(c) + mb(c)) + ph, hs);
        setMeasuredDimension(W, H);
        if (fill && c != null && c.getMeasuredWidth() + pw < W) c.measure(MeasureSpec.makeMeasureSpec(W - pw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(c.getMeasuredHeight(), MeasureSpec.EXACTLY));
    }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        View c = getChildAt(0);
        if (c == null || c.getVisibility() == GONE) return;
        c.layout(getPaddingLeft(), getPaddingTop() + mt(c), getPaddingLeft() + c.getMeasuredWidth(), getPaddingTop() + mt(c) + c.getMeasuredHeight());
    }
    @Override protected void dispatchDraw(Canvas canvas) {
        canvas.save();
        canvas.clipRect(0f, 0f, (float) getWidth(), (float) getHeight());
        super.dispatchDraw(canvas);
        canvas.restore();
    }
}
