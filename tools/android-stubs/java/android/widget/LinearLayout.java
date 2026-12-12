package android.widget;
import android.content.Context;
import android.view.ViewGroup;
public class LinearLayout extends ViewGroup {
    public static final int HORIZONTAL = 0, VERTICAL = 1;
    public LinearLayout(Context context) { super(context); }
    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        public float weight;
        public int gravity = -1;
        public LayoutParams(int width, int height) { super(width, height); }
        public LayoutParams(int width, int height, float weight) { super(width, height); this.weight = weight; }
    }
    public int getOrientation() { return 0; }
    public void setOrientation(int o) {}
    public int getGravity() { return 0; }
    public void setGravity(int g) {}
    public float getWeightSum() { return 0f; }
    public void setWeightSum(float w) {}
}
