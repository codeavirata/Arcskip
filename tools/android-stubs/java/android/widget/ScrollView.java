package android.widget;
import android.content.Context;
public class ScrollView extends FrameLayout {
    public ScrollView(Context context) { super(context); }
    public boolean isFillViewport() { return false; }
    public void setFillViewport(boolean b) {}
    public boolean isVerticalScrollBarEnabled() { return true; }
    public void setVerticalScrollBarEnabled(boolean b) {}
    public int getOverScrollMode() { return 0; }
    public void setOverScrollMode(int m) {}
    public final void smoothScrollTo(int x, int y) {}
    public void scrollTo(int x, int y) {}
    public int getScrollY() { return 0; }
}
