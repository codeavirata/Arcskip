package android.view;
import android.content.Context;
import android.graphics.Canvas;
import java.util.ArrayList;

public abstract class ViewGroup extends View implements ViewParent {
    private final ArrayList<View> kids = new ArrayList<>();
    public ViewGroup(Context context) { super(context); }
    public static class LayoutParams {
        public static final int MATCH_PARENT = -1, WRAP_CONTENT = -2;
        public int width, height;
        public LayoutParams(int width, int height) { this.width = width; this.height = height; }
    }
    public static class MarginLayoutParams extends LayoutParams {
        public int leftMargin, topMargin, rightMargin, bottomMargin;
        public MarginLayoutParams(int width, int height) { super(width, height); }
        public void setMargins(int l, int t, int r, int b) { leftMargin = l; topMargin = t; rightMargin = r; bottomMargin = b; }
    }
    protected LayoutParams generateDefaultLayoutParams() { return new MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); }
    public int getChildCount() { return kids.size(); }
    public View getChildAt(int i) { return i >= 0 && i < kids.size() ? kids.get(i) : null; }
    public void addView(View child) { addView(child, -1, null); }
    public void addView(View child, int index) { addView(child, index, null); }
    public void addView(View child, int width, int height) { addView(child, -1, generateDefaultLayoutParams()); child.getLayoutParams().width = width; child.getLayoutParams().height = height; }
    public void addView(View child, LayoutParams params) { addView(child, -1, params); }
    public void addView(View child, int index, LayoutParams params) {
        if (params != null) child.setLayoutParams(params);
        else if (child.getLayoutParams() == null) child.setLayoutParams(generateDefaultLayoutParams());
        child.parent = this;
        if (index < 0 || index > kids.size()) kids.add(child); else kids.add(index, child);
        if (isAttachedToWindow()) child.dispatchAttached();
    }
    public void removeView(View child) { if (kids.remove(child)) { child.parent = null; } }
    public void removeAllViews() { for (View k : kids) k.parent = null; kids.clear(); }
    public boolean getClipChildren() { return true; }
    public void setClipChildren(boolean b) {}
    public boolean getClipToPadding() { return true; }
    public void setClipToPadding(boolean b) {}
    @Override public void dispatchAttached() { super.dispatchAttached(); for (View k : new ArrayList<>(kids)) k.dispatchAttached(); }
    @Override protected void dispatchDraw(Canvas canvas) { for (View k : new ArrayList<>(kids)) k.draw(canvas); }

    // ---- helpers for the layouts ----
    protected static int childSpec(int spec, int used, int dim) {
        int mode = MeasureSpec.getMode(spec), size = Math.max(0, MeasureSpec.getSize(spec) - used);
        if (dim >= 0) return MeasureSpec.makeMeasureSpec(dim, MeasureSpec.EXACTLY);
        if (mode == MeasureSpec.EXACTLY) return dim == LayoutParams.MATCH_PARENT ? MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY) : MeasureSpec.makeMeasureSpec(size, MeasureSpec.AT_MOST);
        if (mode == MeasureSpec.AT_MOST) return MeasureSpec.makeMeasureSpec(size, MeasureSpec.AT_MOST);
        // like Android since 6.0: "as tall as you like" still carries the size of the window it scrolls in, as a hint
        return MeasureSpec.makeMeasureSpec(size, MeasureSpec.UNSPECIFIED);
    }
    protected static int ml(View v) { return v.getLayoutParams() instanceof MarginLayoutParams ? ((MarginLayoutParams) v.getLayoutParams()).leftMargin : 0; }
    protected static int mr(View v) { return v.getLayoutParams() instanceof MarginLayoutParams ? ((MarginLayoutParams) v.getLayoutParams()).rightMargin : 0; }
    protected static int mt(View v) { return v.getLayoutParams() instanceof MarginLayoutParams ? ((MarginLayoutParams) v.getLayoutParams()).topMargin : 0; }
    protected static int mb(View v) { return v.getLayoutParams() instanceof MarginLayoutParams ? ((MarginLayoutParams) v.getLayoutParams()).bottomMargin : 0; }
    protected static int hgrav(int g) { return g & 7; }
    protected static int resolve(int desired, int spec) { return View.resolveSize(desired, spec); }
}
