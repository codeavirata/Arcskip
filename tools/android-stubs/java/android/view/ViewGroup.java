package android.view;
import android.content.Context;

public abstract class ViewGroup extends View implements ViewParent {
    public ViewGroup(Context context) { super(context); }
    public static class LayoutParams {
        public static final int MATCH_PARENT = -1, WRAP_CONTENT = -2;
        public int width, height;
        public LayoutParams(int width, int height) { this.width = width; this.height = height; }
    }
    public static class MarginLayoutParams extends LayoutParams {
        public int leftMargin, topMargin, rightMargin, bottomMargin;
        public MarginLayoutParams(int width, int height) { super(width, height); }
        public void setMargins(int l, int t, int r, int b) {}
    }
    protected void dispatchDraw(android.graphics.Canvas canvas) {}
    public int getChildCount() { return 0; }
    public View getChildAt(int i) { return null; }
    public void addView(View child) {}
    public void addView(View child, int index) {}
    public void addView(View child, int width, int height) {}
    public void addView(View child, LayoutParams params) {}
    public void addView(View child, int index, LayoutParams params) {}
    public void removeView(View child) {}
    public void removeAllViews() {}
    public boolean getClipChildren() { return true; }
    public void setClipChildren(boolean b) {}
    public boolean getClipToPadding() { return true; }
    public void setClipToPadding(boolean b) {}
}
