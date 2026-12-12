package android.view;
public class ViewPropertyAnimator {
    public ViewPropertyAnimator alpha(float v) { return this; }
    public ViewPropertyAnimator translationX(float v) { return this; }
    public ViewPropertyAnimator translationY(float v) { return this; }
    public ViewPropertyAnimator scaleX(float v) { return this; }
    public ViewPropertyAnimator scaleY(float v) { return this; }
    public ViewPropertyAnimator setDuration(long ms) { return this; }
    public ViewPropertyAnimator setStartDelay(long ms) { return this; }
    public ViewPropertyAnimator setInterpolator(android.animation.TimeInterpolator i) { return this; }
    public ViewPropertyAnimator withEndAction(Runnable r) { return this; }
    public void start() {}
    public void cancel() {}
}
