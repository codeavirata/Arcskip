package android.widget;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import java.util.ArrayList;

/** Working TextView for the renderer: wraps words to the width, honours gravity, maxLines, ellipsize, letter spacing and line spacing. */
public class TextView extends View {
    private CharSequence text = "", hint;
    private float sizePx = 14f * 1f, lineMult = 1f, lineAdd = 0f, letter = 0f;
    private int color = 0xFFFFFFFF, gravity = 0x800003 | 48, maxLines = Integer.MAX_VALUE, minLines = 0;
    private android.graphics.Typeface tf;
    private android.text.TextUtils.TruncateAt ellipsize;
    private boolean single, caps;
    private final Paint paint = new Paint(1);
    private ArrayList<String> lines = new ArrayList<>();
    private float[] lineW = new float[0];
    private int layoutW = -1;

    public TextView(Context context) { super(context); sizePx = 14f * context.getResources().getDisplayMetrics().density; }
    public CharSequence getText() { return text; }
    public final void setText(CharSequence t) { text = t == null ? "" : t; layoutW = -1; }
    public int getGravity() { return gravity; }
    public void setGravity(int g) { gravity = g; }
    public int getMaxLines() { return maxLines; }
    public void setMaxLines(int n) { maxLines = n; layoutW = -1; }
    public boolean getIncludeFontPadding() { return true; }
    public void setIncludeFontPadding(boolean b) {}
    public float getLetterSpacing() { return letter; }
    public void setLetterSpacing(float f) { letter = f; layoutW = -1; }
    public android.graphics.Typeface getTypeface() { return tf; }
    public void setTypeface(android.graphics.Typeface t) { tf = t; layoutW = -1; }
    public void setTypeface(android.graphics.Typeface t, int style) { tf = t; layoutW = -1; }
    public android.text.TextUtils.TruncateAt getEllipsize() { return ellipsize; }
    public void setEllipsize(android.text.TextUtils.TruncateAt e) { ellipsize = e; layoutW = -1; }
    public float getTextSize() { return sizePx; }
    public void setTextSize(float size) { sizePx = size * getContext().getResources().getDisplayMetrics().density; layoutW = -1; }
    public void setTextSize(int unit, float size) { sizePx = unit == 0 ? size : size * getContext().getResources().getDisplayMetrics().density; layoutW = -1; }
    public void setTextColor(int c) { color = c; }
    public void setHintTextColor(int c) {}
    public CharSequence getHint() { return hint; }
    public void setHint(CharSequence h) { hint = h; }
    public void setSingleLine(boolean b) { single = b; if (b) maxLines = 1; }
    public void setSingleLine() { setSingleLine(true); }
    public int getInputType() { return 0; }
    public void setInputType(int t) {}
    public String getFontFeatureSettings() { return null; }
    public void setFontFeatureSettings(String s) {}
    public Paint getPaint() { return paint; }
    public void setLineSpacing(float add, float mult) { lineAdd = add; lineMult = mult; layoutW = -1; }
    public void setAllCaps(boolean b) { caps = b; }
    public void setFilters(android.text.InputFilter[] f) {}
    public android.text.InputFilter[] getFilters() { return null; }
    public int getMinLines() { return minLines; }
    public void setMinLines(int n) { minLines = n; }
    public void setAutoSizeTextTypeUniformWithConfiguration(int min, int max, int step, int unit) {}
    public void setCompoundDrawablePadding(int p) {}

    private void prep() {
        paint.setTextSize(sizePx);
        paint.setTypeface(tf);
        paint.setLetterSpacing(letter);
    }
    private float lineHeight() { return (-paint.ascent() + paint.descent()) * lineMult + lineAdd; }

    private void wrap(int avail) {
        if (layoutW == avail) return;
        layoutW = avail;
        prep();
        lines = new ArrayList<>();
        String s = (caps ? text.toString().toUpperCase() : text.toString());
        for (String para : s.split("\n", -1)) {
            if (avail <= 0 || single) { lines.add(para); continue; }
            String[] words = para.split(" ", -1);
            StringBuilder cur = new StringBuilder();
            for (String wd : words) {
                String tryS = cur.length() == 0 ? wd : cur + " " + wd;
                if (paint.measureText(tryS) <= avail || cur.length() == 0) cur = new StringBuilder(tryS);
                else { lines.add(cur.toString()); cur = new StringBuilder(wd); }
            }
            lines.add(cur.toString());
        }
        if (lines.size() > maxLines) {
            ArrayList<String> cut = new ArrayList<>(lines.subList(0, maxLines));
            if (ellipsize != null) cut.set(maxLines - 1, fit(cut.get(maxLines - 1) + "…", avail));
            lines = cut;
        } else if (ellipsize != null && avail > 0 && !lines.isEmpty()) {
            int last = lines.size() - 1;
            if (paint.measureText(lines.get(last)) > avail) lines.set(last, fit(lines.get(last), avail));
        }
        lineW = new float[lines.size()];
        for (int i = 0; i < lines.size(); i++) lineW[i] = paint.measureText(lines.get(i));
    }
    private String fit(String s, int avail) {
        String t = s.endsWith("…") ? s.substring(0, s.length() - 1) : s;
        while (t.length() > 1 && paint.measureText(t + "…") > avail) t = t.substring(0, t.length() - 1);
        return t + "…";
    }

    @Override protected void onMeasure(int ws, int hs) {
        int pw = getPaddingLeft() + getPaddingRight(), ph = getPaddingTop() + getPaddingBottom();
        int wm = MeasureSpec.getMode(ws), wsz = MeasureSpec.getSize(ws);
        int avail = wm == MeasureSpec.UNSPECIFIED ? 100000 : Math.max(0, wsz - pw);
        wrap(avail);
        float widest = 0f;
        for (float x : lineW) widest = Math.max(widest, x);
        int W = wm == MeasureSpec.EXACTLY ? wsz : Math.min((int) Math.ceil(widest) + pw, wm == MeasureSpec.AT_MOST ? wsz : Integer.MAX_VALUE);
        int n = Math.max(lines.size(), minLines);
        int H = (int) Math.ceil(lineHeight() * n) + ph;
        H = View.resolveSize(Math.max(H, getMinimumHeight()), hs);
        setMeasuredDimension(Math.max(W, getMinimumWidth()), H);
        layoutW = -1;
        wrap(Math.max(0, getMeasuredWidth() - pw));
    }

    @Override protected void onDraw(Canvas c) {
        int pw = getPaddingLeft() + getPaddingRight();
        wrap(Math.max(0, getWidth() - pw));
        prep();
        paint.setColor(color);
        float lh = lineHeight();
        float total = lh * lines.size();
        int vg = gravity & 112;
        float top = getPaddingTop() + (vg == 16 ? (getHeight() - getPaddingTop() - getPaddingBottom() - total) / 2f : vg == 80 ? getHeight() - getPaddingBottom() - total : 0f);
        int hg = gravity & 7;
        for (int i = 0; i < lines.size(); i++) {
            float x = getPaddingLeft();
            float room = getWidth() - pw;
            if (hg == 1) x += (room - lineW[i]) / 2f; else if (hg == 5) x += room - lineW[i];
            float base = top + i * lh + (lh - (-paint.ascent() + paint.descent())) / 2f - paint.ascent();
            paint.setTextAlign(Paint.Align.LEFT);
            c.drawText(lines.get(i), x, base, paint);
        }
    }
}
