package android.widget;
import android.content.Context;
import android.view.View;
public class TextView extends View {
    public TextView(Context context) { super(context); }
    public CharSequence getText() { return ""; }
    public final void setText(CharSequence t) {}
    public int getGravity() { return 0; }
    public void setGravity(int g) {}
    public int getMaxLines() { return Integer.MAX_VALUE; }
    public void setMaxLines(int n) {}
    public boolean getIncludeFontPadding() { return true; }
    public void setIncludeFontPadding(boolean b) {}
    public float getLetterSpacing() { return 0f; }
    public void setLetterSpacing(float f) {}
    public android.graphics.Typeface getTypeface() { return null; }
    public void setTypeface(android.graphics.Typeface tf) {}
    public void setTypeface(android.graphics.Typeface tf, int style) {}
    public android.text.TextUtils.TruncateAt getEllipsize() { return null; }
    public void setEllipsize(android.text.TextUtils.TruncateAt e) {}
    public float getTextSize() { return 14f; }
    public void setTextSize(float size) {}
    public void setTextSize(int unit, float size) {}
    public void setTextColor(int color) {}
    public void setHintTextColor(int color) {}
    public CharSequence getHint() { return null; }
    public void setHint(CharSequence h) {}
    public void setSingleLine(boolean b) {}
    public void setSingleLine() {}
    public int getInputType() { return 0; }
    public void setInputType(int t) {}
    public String getFontFeatureSettings() { return null; }
    public void setFontFeatureSettings(String s) {}
    public android.graphics.Paint getPaint() { return null; }
    public void setLineSpacing(float add, float mult) {}
    public void setAllCaps(boolean b) {}
    public void setFilters(android.text.InputFilter[] f) {}
    public android.text.InputFilter[] getFilters() { return null; }
    public int getMinLines() { return 0; }
    public void setMinLines(int n) {}
    public void setAutoSizeTextTypeUniformWithConfiguration(int min, int max, int step, int unit) {}
    public void setCompoundDrawablePadding(int p) {}
}
