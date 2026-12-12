package android.graphics.drawable;
public class GradientDrawable extends Drawable {
    public enum Orientation { TOP_BOTTOM, BOTTOM_TOP, LEFT_RIGHT, RIGHT_LEFT, TL_BR, TR_BL, BL_TR, BR_TL }
    public static final int RECTANGLE = 0, OVAL = 1, LINE = 2, RING = 3;
    public GradientDrawable() {}
    public GradientDrawable(Orientation orientation, int[] colors) {}
    public float getCornerRadius() { return 0f; }
    public void setCornerRadius(float r) {}
    public void setCornerRadii(float[] radii) {}
    public int getShape() { return 0; }
    public void setShape(int shape) {}
    public void setColor(int color) {}
    public void setColors(int[] colors) {}
    public void setStroke(int width, int color) {}
    public void setSize(int w, int h) {}
    @Override public void draw(android.graphics.Canvas canvas) {}
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) {}
    @Override public int getOpacity() { return 0; }
}
