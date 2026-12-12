package android.view;
/** The renderer has no clock: an animation just lands on its end values when it starts. */
public class ViewPropertyAnimator {
    private final View v;
    private Float a, tx, ty, sx, sy;
    public ViewPropertyAnimator(View v) { this.v = v; }
    public ViewPropertyAnimator alpha(float x) { a = x; return this; }
    public ViewPropertyAnimator translationX(float x) { tx = x; return this; }
    public ViewPropertyAnimator translationY(float x) { ty = x; return this; }
    public ViewPropertyAnimator scaleX(float x) { sx = x; return this; }
    public ViewPropertyAnimator scaleY(float x) { sy = x; return this; }
    public ViewPropertyAnimator setDuration(long ms) { return this; }
    public ViewPropertyAnimator setStartDelay(long ms) { return this; }
    public ViewPropertyAnimator setInterpolator(android.animation.TimeInterpolator i) { return this; }
    public ViewPropertyAnimator withEndAction(Runnable r) { if (r != null) r.run(); return this; }
    public void start() { if (a != null) v.setAlpha(a); if (tx != null) v.setTranslationX(tx); if (ty != null) v.setTranslationY(ty); if (sx != null) v.setScaleX(sx); if (sy != null) v.setScaleY(sy); }
    public void cancel() {}
}
