package android.animation;
public class ValueAnimator extends Animator {
    public static final int RESTART = 1, REVERSE = 2, INFINITE = -1;
    public interface AnimatorUpdateListener { void onAnimationUpdate(ValueAnimator animation); }
    public static ValueAnimator ofFloat(float... values) { return new ValueAnimator(); }
    public static ValueAnimator ofInt(int... values) { return new ValueAnimator(); }
    public static boolean areAnimatorsEnabled() { return true; }
    public ValueAnimator setDuration(long d) { return this; }
    public TimeInterpolator getInterpolator() { return null; }
    public void addUpdateListener(AnimatorUpdateListener l) {}
    public void removeAllUpdateListeners() {}
    public Object getAnimatedValue() { return 0f; }
    public float getAnimatedFraction() { return 0f; }
    public int getRepeatCount() { return 0; }
    public void setRepeatCount(int n) {}
    public void setRepeatMode(int m) {}
}
