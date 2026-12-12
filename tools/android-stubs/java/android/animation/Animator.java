package android.animation;
public abstract class Animator {
    public interface AnimatorListener {
        void onAnimationStart(Animator a);
        void onAnimationEnd(Animator a);
        void onAnimationCancel(Animator a);
        void onAnimationRepeat(Animator a);
    }
    public void cancel() {}
    public void start() {}
    public void end() {}
    public boolean isRunning() { return false; }
    public abstract Animator setDuration(long d);
    public long getDuration() { return 0L; }
    public void addListener(AnimatorListener l) {}
    public void setInterpolator(TimeInterpolator i) {}
    public long getStartDelay() { return 0L; }
    public void setStartDelay(long d) {}
}
