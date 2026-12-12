package android.widget;
import android.content.Context;
public class HorizontalScrollView extends FrameLayout {
    public HorizontalScrollView(Context context) { super(context); }
    public boolean isHorizontalScrollBarEnabled() { return true; }
    public void setHorizontalScrollBarEnabled(boolean b) {}
    public boolean isFillViewport() { return false; }
    public void setFillViewport(boolean b) {}
    public int getOverScrollMode() { return 0; }
    public void setOverScrollMode(int m) {}
    public final void smoothScrollTo(int x, int y) {}
    public int getScrollX() { return 0; }
}
