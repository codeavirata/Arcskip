package android.view;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

/** Dev-only working View for the screen renderer: tree, padding, background, measure, layout and draw. No input, no real animation. */
public class View {
    public static final int VISIBLE = 0, INVISIBLE = 4, GONE = 8;
    public static final int OVER_SCROLL_NEVER = 2;
    public static final int LAYER_TYPE_SOFTWARE = 1, LAYER_TYPE_HARDWARE = 2;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_AUTO = 0, IMPORTANT_FOR_ACCESSIBILITY_YES = 1, IMPORTANT_FOR_ACCESSIBILITY_NO = 2;
    public static int resolveSize(int size, int spec) {
        int m = spec & (3 << 30), v = spec & ~(3 << 30);
        return m == (1 << 30) ? v : m == (2 << 30) ? Math.min(size, v) : size;
    }
    public static int getDefaultSize(int size, int spec) {
        int m = spec & (3 << 30), v = spec & ~(3 << 30);
        return m == 0 ? size : v;
    }
    public static class MeasureSpec {
        public static final int UNSPECIFIED = 0, EXACTLY = 1 << 30, AT_MOST = 2 << 30;
        public static int getMode(int spec) { return spec & (3 << 30); }
        public static int getSize(int spec) { return spec & ~(3 << 30); }
        public static int makeMeasureSpec(int size, int mode) { return size + mode; }
    }
    public interface OnClickListener { void onClick(View v); }
    public interface OnTouchListener { boolean onTouch(View v, MotionEvent event); }
    public interface OnLayoutChangeListener { void onLayoutChange(View v, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom); }
    public interface OnApplyWindowInsetsListener { WindowInsets onApplyWindowInsets(View v, WindowInsets insets); }

    private final Context ctx;
    ViewGroup parent;
    ViewGroup.LayoutParams lp;
    private int visibility = VISIBLE;
    private int l, t, w, h, mw, mh;
    private int pl, pt, pr, pb, minW, minH;
    private Drawable bg;
    private int bgColor;
    private boolean hasBgColor;
    private float alpha = 1f, rotation, tx, ty, sx = 1f, sy = 1f;
    private boolean attached, pressed, clickable, enabled = true, focusable;
    private CharSequence desc;
    private Object tag;
    private OnClickListener click;

    public View(Context context) { ctx = context; }
    public final Context getContext() { return ctx; }
    public android.content.res.Resources getResources() { return ctx.getResources(); }
    public ViewParent getParent() { return parent; }
    public int getVisibility() { return visibility; }
    public void setVisibility(int v) { visibility = v; }
    public ViewGroup.LayoutParams getLayoutParams() { return lp; }
    public void setLayoutParams(ViewGroup.LayoutParams p) { lp = p; }
    public final int getWidth() { return w; }
    public final int getHeight() { return h; }
    public final int getMeasuredWidth() { return mw; }
    public final int getMeasuredHeight() { return mh; }
    public final int getLeft() { return l; }
    public final int getTop() { return t; }
    public final int getRight() { return l + w; }
    public final int getBottom() { return t + h; }
    public int getPaddingLeft() { return pl; }
    public int getPaddingTop() { return pt; }
    public int getPaddingRight() { return pr; }
    public int getPaddingBottom() { return pb; }
    public void setPadding(int a, int b, int c, int d) { pl = a; pt = b; pr = c; pb = d; }
    public int getMinimumWidth() { return minW; }
    public int getMinimumHeight() { return minH; }
    public void setMinimumWidth(int v) { minW = v; }
    public void setMinimumHeight(int v) { minH = v; }
    protected int getSuggestedMinimumWidth() { return Math.max(minW, bg == null ? 0 : 0); }
    protected int getSuggestedMinimumHeight() { return minH; }
    public boolean isFocusable() { return focusable; }
    public void setFocusable(boolean b) { focusable = b; }
    public boolean isFocusableInTouchMode() { return false; }
    public void setFocusableInTouchMode(boolean b) {}
    public boolean isClickable() { return clickable; }
    public void setClickable(boolean b) { clickable = b; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean b) { enabled = b; }
    public boolean isPressed() { return pressed; }
    public void setPressed(boolean b) { pressed = b; }
    private boolean selected;
    public boolean isSelected() { return selected; }
    public void setSelected(boolean b) { selected = b; }
    public int getScrollY() { return 0; }
    public boolean isAttachedToWindow() { return attached; }
    public CharSequence getContentDescription() { return desc; }
    public void setContentDescription(CharSequence s) { desc = s; }
    public Drawable getBackground() { return bg; }
    public void setBackground(Drawable d) { bg = d; hasBgColor = false; }
    public void setBackgroundColor(int color) { bgColor = color; hasBgColor = true; bg = null; }
    public float getAlpha() { return alpha; }
    public void setAlpha(float a) { alpha = a; }
    public float getRotation() { return rotation; }
    public void setRotation(float r) { rotation = r; }
    public float getTranslationX() { return tx; }
    public void setTranslationX(float v) { tx = v; }
    public float getTranslationY() { return ty; }
    public void setTranslationY(float v) { ty = v; }
    public float getScaleX() { return sx; }
    public void setScaleX(float v) { sx = v; }
    public float getScaleY() { return sy; }
    public void setScaleY(float v) { sy = v; }
    public float getElevation() { return 0f; }
    public void setElevation(float v) {}
    public Object getTag() { return tag; }
    public void setTag(Object o) { tag = o; }
    public boolean requestFocus() { return true; }
    public void setOnClickListener(OnClickListener c) { click = c; clickable = true; }
    public void setOnTouchListener(OnTouchListener c) {}
    public void setOnApplyWindowInsetsListener(OnApplyWindowInsetsListener c) {}
    public void requestApplyInsets() {}
    public void setLayerType(int type, android.graphics.Paint paint) { layerPaint = paint; }
    private android.graphics.Paint layerPaint;
    public int getImportantForAccessibility() { return 0; }
    public void setImportantForAccessibility(int v) {}
    public void setWillNotDraw(boolean b) {}
    public void scrollTo(int x, int y) {}
    public void invalidate() {}
    public void requestLayout() {}
    public void postInvalidateOnAnimation() {}
    public boolean post(Runnable r) { r.run(); return true; }
    public boolean postDelayed(Runnable r, long delayMillis) { return true; }
    public boolean removeCallbacks(Runnable r) { return true; }
    public ViewPropertyAnimator animate() { return new ViewPropertyAnimator(this); }
    public void getLocationOnScreen(int[] out) {}
    public boolean performHapticFeedback(int feedbackConstant) { return true; }
    public boolean performClick() { if (click != null) click.onClick(this); return true; }
    public void setRenderEffect(android.graphics.RenderEffect effect) {}
    public void addOnLayoutChangeListener(OnLayoutChangeListener x) {}
    public void removeOnLayoutChangeListener(OnLayoutChangeListener x) {}
    protected final void setMeasuredDimension(int a, int b) { mw = a; mh = b; }
    protected void onMeasure(int ws, int hs) { setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), ws), getDefaultSize(getSuggestedMinimumHeight(), hs)); }
    protected void onDraw(Canvas canvas) {}
    protected void onSizeChanged(int a, int b, int oa, int ob) {}
    protected void onAttachedToWindow() {}
    protected void onDetachedFromWindow() {}
    protected void onWindowVisibilityChanged(int visibility) {}
    protected void onLayout(boolean changed, int a, int b, int c, int d) {}
    public boolean onTouchEvent(MotionEvent e) { return false; }
    public boolean onKeyDown(int keyCode, KeyEvent event) { return false; }
    public boolean onKeyUp(int keyCode, KeyEvent event) { return false; }

    // ---- the renderer's own entry points ----
    public final void measure(int ws, int hs) { onMeasure(ws, hs); }
    public void layout(int a, int b, int c, int d) {
        int nw = c - a, nh = d - b;
        boolean size = nw != w || nh != h;
        int ow = w, oh = h;
        l = a; t = b; w = nw; h = nh;
        if (size) onSizeChanged(nw, nh, ow, oh);
        onLayout(true, a, b, c, d);
    }
    public void dispatchAttached() { if (!attached) { attached = true; onAttachedToWindow(); } }
    protected void dispatchDraw(Canvas c) {}
    public void draw(Canvas c) {
        if (visibility != VISIBLE || alpha <= 0.001f) return;
        c.save();
        c.translate(l + tx, t + ty);
        if (rotation != 0f) c.rotate(rotation, w / 2f, h / 2f);
        if (hasBgColor) {
            android.graphics.Paint p = new android.graphics.Paint(1);
            p.setColor(bgColor);
            c.drawRect(0f, 0f, (float) w, (float) h, p);
        }
        if (bg != null) { bg.setBounds(0, 0, w, h); bg.draw(c); }
        android.graphics.ColorFilter cf = layerPaint == null ? null : layerPaint.getColorFilter();
        if (cf instanceof android.graphics.ColorMatrixColorFilter && w > 0 && h > 0 && c.getG() != null) {
            // a layer with a colour matrix: drawn on its own, put through the matrix, then laid down
            java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Canvas own = new Canvas(im.createGraphics());
            onDraw(own);
            dispatchDraw(own);
            float[] m = ((android.graphics.ColorMatrixColorFilter) cf).array;
            int[] px = im.getRGB(0, 0, w, h, null, 0, w);
            for (int i = 0; i < px.length; i++) {
                int q = px[i], a = q >>> 24;
                if (a == 0) continue;
                int r = (q >> 16) & 255, g = (q >> 8) & 255, b = q & 255, out = 0;
                for (int k = 0; k < 4; k++) {
                    int row = k * 5;
                    int v = Math.max(0, Math.min(255, Math.round(m[row] * r + m[row + 1] * g + m[row + 2] * b + m[row + 3] * a + m[row + 4])));
                    out |= v << (k == 0 ? 16 : k == 1 ? 8 : k == 2 ? 0 : 24);
                }
                px[i] = out;
            }
            im.setRGB(0, 0, w, h, px, 0, w);
            c.getG().drawImage(im, 0, 0, null);
        } else {
            onDraw(c);
            dispatchDraw(c);
        }
        c.restore();
    }
}
