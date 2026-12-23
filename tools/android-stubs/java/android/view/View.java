package android.view;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

/** Stub of android.view.View: the members the app uses, with the real names and visibility. */
public class View {
    public static final int VISIBLE = 0, INVISIBLE = 4, GONE = 8;
    public static final int OVER_SCROLL_NEVER = 2;
    public static final int LAYER_TYPE_SOFTWARE = 1, LAYER_TYPE_HARDWARE = 2;
    public static final int IMPORTANT_FOR_ACCESSIBILITY_AUTO = 0, IMPORTANT_FOR_ACCESSIBILITY_YES = 1, IMPORTANT_FOR_ACCESSIBILITY_NO = 2;
    public static int resolveSize(int size, int measureSpec) { return size; }
    public static int getDefaultSize(int size, int measureSpec) { return size; }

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

    public View(Context context) {}
    public final Context getContext() { return null; }
    public android.content.res.Resources getResources() { return null; }
    public ViewParent getParent() { return null; }
    public int getVisibility() { return 0; }
    public void setVisibility(int v) {}
    public ViewGroup.LayoutParams getLayoutParams() { return null; }
    public void setLayoutParams(ViewGroup.LayoutParams p) {}
    public final int getWidth() { return 0; }
    public final int getHeight() { return 0; }
    public final int getMeasuredWidth() { return 0; }
    public final int getMeasuredHeight() { return 0; }
    public final int getLeft() { return 0; }
    public final int getTop() { return 0; }
    public final int getRight() { return 0; }
    public final int getBottom() { return 0; }
    public int getPaddingLeft() { return 0; }
    public int getPaddingTop() { return 0; }
    public int getPaddingRight() { return 0; }
    public int getPaddingBottom() { return 0; }
    public void setPadding(int l, int t, int r, int b) {}
    public int getMinimumWidth() { return 0; }
    public int getMinimumHeight() { return 0; }
    public void setMinimumWidth(int v) {}
    public void setMinimumHeight(int v) {}
    protected int getSuggestedMinimumWidth() { return 0; }
    protected int getSuggestedMinimumHeight() { return 0; }
    public boolean isFocusable() { return false; }
    public void setFocusable(boolean b) {}
    public boolean isFocusableInTouchMode() { return false; }
    public void setFocusableInTouchMode(boolean b) {}
    public boolean isClickable() { return false; }
    public void setClickable(boolean b) {}
    public boolean isEnabled() { return true; }
    public void setEnabled(boolean b) {}
    public boolean isPressed() { return false; }
    public void setPressed(boolean b) {}
    public boolean isSelected() { return false; }
    public void setSelected(boolean b) {}
    public int getScrollY() { return 0; }
    public boolean isAttachedToWindow() { return false; }
    public CharSequence getContentDescription() { return null; }
    public void setContentDescription(CharSequence s) {}
    public Drawable getBackground() { return null; }
    public void setBackground(Drawable d) {}
    public void setBackgroundColor(int color) {}
    public float getAlpha() { return 1f; }
    public void setAlpha(float a) {}
    public float getRotation() { return 0f; }
    public void setRotation(float r) {}
    public float getTranslationX() { return 0f; }
    public void setTranslationX(float v) {}
    public float getTranslationY() { return 0f; }
    public void setTranslationY(float v) {}
    public float getScaleX() { return 1f; }
    public void setScaleX(float v) {}
    public float getScaleY() { return 1f; }
    public void setScaleY(float v) {}
    public float getElevation() { return 0f; }
    public void setElevation(float v) {}
    public Object getTag() { return null; }
    public void setTag(Object o) {}
    public boolean requestFocus() { return true; }
    public void setOnClickListener(OnClickListener l) {}
    public void setOnTouchListener(OnTouchListener l) {}
    public void setOnApplyWindowInsetsListener(OnApplyWindowInsetsListener l) {}
    public void requestApplyInsets() {}
    public void setLayerType(int type, android.graphics.Paint paint) {}
    public int getImportantForAccessibility() { return 0; }
    public void setImportantForAccessibility(int v) {}
    public void setWillNotDraw(boolean b) {}
    public void scrollTo(int x, int y) {}
    public void invalidate() {}
    public void requestLayout() {}
    public void postInvalidateOnAnimation() {}
    public boolean post(Runnable r) { return true; }
    public boolean postDelayed(Runnable r, long delayMillis) { return true; }
    public boolean removeCallbacks(Runnable r) { return true; }
    public ViewPropertyAnimator animate() { return new ViewPropertyAnimator(); }
    public void getLocationOnScreen(int[] out) {}
    public boolean performHapticFeedback(int feedbackConstant) { return true; }
    public boolean performClick() { return true; }
    public void setRenderEffect(android.graphics.RenderEffect effect) {}
    public void addOnLayoutChangeListener(OnLayoutChangeListener l) {}
    public void removeOnLayoutChangeListener(OnLayoutChangeListener l) {}
    protected final void setMeasuredDimension(int w, int h) {}
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {}
    protected void onDraw(Canvas canvas) {}
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {}
    protected void onAttachedToWindow() {}
    protected void onDetachedFromWindow() {}
    protected void onWindowVisibilityChanged(int visibility) {}
    protected void onLayout(boolean changed, int l, int t, int r, int b) {}
    public boolean onTouchEvent(MotionEvent e) { return false; }
    public boolean onKeyDown(int keyCode, KeyEvent event) { return false; }
    public boolean onKeyUp(int keyCode, KeyEvent event) { return false; }
}
