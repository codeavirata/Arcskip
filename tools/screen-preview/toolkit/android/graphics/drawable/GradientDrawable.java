package android.graphics.drawable;
import android.graphics.Canvas;
import android.graphics.Paint;

public class GradientDrawable extends Drawable {
    public enum Orientation { TOP_BOTTOM, BOTTOM_TOP, LEFT_RIGHT, RIGHT_LEFT, TL_BR, TR_BL, BL_TR, BR_TL }
    public static final int RECTANGLE = 0, OVAL = 1, LINE = 2, RING = 3;
    private float radius; private int shape, color, strokeW, strokeColor; private int[] colors; private Orientation ori = Orientation.TOP_BOTTOM;
    public GradientDrawable() {}
    public GradientDrawable(Orientation orientation, int[] colors) { this.colors = colors; this.ori = orientation; }
    public float getCornerRadius() { return radius; }
    public void setCornerRadius(float r) { radius = r; }
    public void setCornerRadii(float[] radii) { radius = radii.length > 0 ? radii[0] : 0f; }
    public int getShape() { return shape; }
    public void setShape(int s) { shape = s; }
    public void setColor(int c) { color = c; colors = null; }
    public void setColors(int[] c) { colors = c; }
    public void setStroke(int width, int c) { strokeW = width; strokeColor = c; }
    public void setSize(int w, int h) {}
    @Override public void draw(Canvas c) {
        android.graphics.Rect b = getBounds();
        Paint p = new Paint(1);
        float l = b.left, t = b.top, r = b.right, bt = b.bottom;
        float radius = Math.min(this.radius, Math.min(r - l, bt - t) / 2f);
        p.setStyle(Paint.Style.FILL);
        if (colors != null && colors.length > 1) {
            boolean vert = ori == Orientation.TOP_BOTTOM || ori == Orientation.BOTTOM_TOP;
            p.setShader(new android.graphics.LinearGradient(l, t, vert ? l : r, vert ? bt : t, colors, null, android.graphics.Shader.TileMode.CLAMP));
        } else p.setColor(color);
        if (shape == OVAL) c.drawOval(new android.graphics.RectF(l, t, r, bt), p); else c.drawRoundRect(l, t, r, bt, radius, radius, p);
        if (strokeW > 0) {
            Paint s = new Paint(1);
            s.setStyle(Paint.Style.STROKE); s.setStrokeWidth(strokeW); s.setColor(strokeColor);
            float h = strokeW / 2f;
            if (shape == OVAL) c.drawOval(new android.graphics.RectF(l + h, t + h, r - h, bt - h), s); else c.drawRoundRect(l + h, t + h, r - h, bt - h, radius, radius, s);
        }
    }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
    @Override public int getOpacity() { return 0; }
}
