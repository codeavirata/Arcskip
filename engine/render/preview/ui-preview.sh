#!/usr/bin/env bash
# Dev-only: draws the custom views of app/.../ui (buttons, tabs, gauges, art, badges) with the Java2D shim and writes /tmp/uipreview/sheet.png.
# The View stub is patched into a tiny working View (size, measure, draw) so each view's own onDraw runs for real; text views and layouts are not drawn.
# Run engine/render/preview/build-classes.sh first (it produces /tmp/aout). Output is a look at the code's drawing, not a screenshot from a device.
cd /home/claude/arcskip-repo
L=/opt/gradle/lib; STD="$(ls $L/kotlin-stdlib-2*.jar | grep -v -E 'jdk|common' | head -1)"
CP="$(ls $L/kotlin-compiler-embeddable-*.jar "$STD" $L/kotlin-script-runtime-*.jar $L/kotlin-reflect-*.jar $L/kotlin-daemon-embeddable-*.jar $L/trove4j-*.jar $L/annotations-*.jar $L/kotlinx-coroutines-core-jvm-*.jar 2>/dev/null | tr '\n' ':')"
src() { find "$@" -name '*.kt' | LC_ALL=C sort; }
DEPS="/tmp/aout/sim:/tmp/aout/loop:/tmp/aout/layout:/tmp/aout/duel:/tmp/aout/hudcore:/tmp/aout/host:/tmp/aout/replay:/tmp/aout/policy:/tmp/aout/mon:/tmp/aout/wire:/tmp/aout/integ:/tmp/aout/boards"
W=/tmp/uishim; rm -rf $W; mkdir -p $W/java $W/out /tmp/uipreview
cp -r tools/android-stubs/java/. $W/java/
python3 - <<'PY'
p='/tmp/uishim/java/android/view/View.java'
s=open(p).read()
s=s.replace("public static int resolveSize(int size, int measureSpec) { return size; }","public static int resolveSize(int size, int spec) { int m = spec & (3 << 30), v = spec & ~(3 << 30); return m == (1 << 30) ? v : m == (2 << 30) ? Math.min(size, v) : size; }")
s=s.replace("public View(Context context) {}","private Context __ctx; private int __w, __h, __mw, __mh; private boolean __att;\n    public View(Context context) { __ctx = context; }\n    public final void __measure(int w) { onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)); }\n    public final int __mw() { return __mw; }\n    public final int __mh() { return __mh; }\n    public final void __layout(int w, int h) { __w = w; __h = h; onSizeChanged(w, h, 0, 0); }\n    public final void __attach() { __att = true; onAttachedToWindow(); }\n    public final void __draw(Canvas c) { onDraw(c); }")
s=s.replace("public final Context getContext() { return null; }","public final Context getContext() { return __ctx; }")
s=s.replace("public android.content.res.Resources getResources() { return null; }","public android.content.res.Resources getResources() { return __ctx.getResources(); }")
s=s.replace("public final int getWidth() { return 0; }","public final int getWidth() { return __w; }")
s=s.replace("public final int getHeight() { return 0; }","public final int getHeight() { return __h; }")
s=s.replace("public boolean isAttachedToWindow() { return false; }","public boolean isAttachedToWindow() { return __att; }")
s=s.replace("protected final void setMeasuredDimension(int w, int h) {}","protected final void setMeasuredDimension(int w, int h) { __mw = w; __mh = h; }")
open(p,'w').write(s)
PY
STUBS="$(find $W/java -name '*.java' | LC_ALL=C sort) $(src tools/android-stubs | grep -v "GraphicsStubs.kt\|DrawableStubs2.kt")"
java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -nowarn -cp "$STD:$DEPS" -d $W/out $STUBS engine/render/preview/Graphics.kt engine/render/preview/Drawable.kt $(src adaptive/posture/src monetization/android/src integrity/android/src boards/android/src engine/render/src/main feature/hud/src/main app/src/main/kotlin/app/arcskip/ui) engine/render/preview/UiPreview.kt 2>&1 | grep -v "^Picked up\|^warning:"
javac -nowarn -d $W/out -cp "$W/out:$STD" $(find $W/java -name '*.java' | LC_ALL=C sort) 2>&1 | grep -v "^Picked up\|^Note:" | head -20
java -Djava.awt.headless=true -cp "$STD:$DEPS:$W/out" UiPreviewKt "$@" 2>&1 | grep -v "^Picked up\|^_JAVA"
