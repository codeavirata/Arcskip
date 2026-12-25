#!/usr/bin/env bash
# Dev-only: lays out and draws whole menu screens of app/.../ui (Home, How to play, Settings, Ranks, Shop, Daily, Missions, Locker, Sectors, Pause and the result of a run) with the
# working view toolkit in tools/screen-preview/toolkit, the Java2D shim and sample data -> /tmp/screens/<screen>.png (one screenful) and <screen>_full.png (whole scroll).
# Usage: screen-preview.sh [HOME,SHOP,...|all] [variant: default|signed|owned|banner|empty] [size in dp, like 360x640]. Run engine/render/preview/build-classes.sh first (it produces /tmp/aout). Lives under tools/ and not engine/ because its fake Host names money-side types, which the sim side must never import (tools/check-walls.sh).
cd /home/claude/arcskip-repo
L=/opt/gradle/lib; STD="$(ls $L/kotlin-stdlib-2*.jar | grep -v -E 'jdk|common' | head -1)"
CP="$(ls $L/kotlin-compiler-embeddable-*.jar "$STD" $L/kotlin-script-runtime-*.jar $L/kotlin-reflect-*.jar $L/kotlin-daemon-embeddable-*.jar $L/trove4j-*.jar $L/annotations-*.jar $L/kotlinx-coroutines-core-jvm-*.jar 2>/dev/null | tr '\n' ':')"
src() { find "$@" -name '*.kt' | LC_ALL=C sort; }
DEPS="/tmp/aout/sim:/tmp/aout/loop:/tmp/aout/layout:/tmp/aout/duel:/tmp/aout/hudcore:/tmp/aout/host:/tmp/aout/replay:/tmp/aout/policy:/tmp/aout/mon:/tmp/aout/wire:/tmp/aout/integ:/tmp/aout/boards"
W=/tmp/scrshim; rm -rf $W; mkdir -p $W/java $W/kt $W/out
cp -r tools/android-stubs/java/. $W/java/
cp -r tools/screen-preview/toolkit/. $W/java/
cp tools/android-stubs/*.kt $W/kt/
rm -f $W/kt/GraphicsStubs.kt $W/kt/DrawableStubs2.kt
sed -i 's|fun setSpan(what: Any?, start: Int, end: Int, flags: Int) {}|fun setSpan(what: Any?, start: Int, end: Int, flags: Int) {}; override fun toString() = s.toString()|' $W/kt/TextStubs.kt
sed -i 's|fun getSharedPreferences(name: String, mode: Int): SharedPreferences = throw NotImplementedError()|fun getSharedPreferences(name: String, mode: Int): SharedPreferences = MemPrefs|' $W/kt/ContentStubs.kt
# a counting number (the score of a finished run) is shown where it ends
python3 - <<'PY'
p='/tmp/scrshim/java/android/animation/ValueAnimator.java'
s=open(p).read()
s=s.replace("ofInt(int... values) { return new ValueAnimator(); }","ofInt(int... values) { ValueAnimator a = new ValueAnimator(); a.end = values[values.length - 1]; return a; }\n    private Integer end; private final java.util.List<AnimatorUpdateListener> ls = new java.util.ArrayList<>();\n    @Override public void start() { if (end != null) for (AnimatorUpdateListener l : ls) l.onAnimationUpdate(this); }")
s=s.replace("addUpdateListener(AnimatorUpdateListener l) {}","addUpdateListener(AnimatorUpdateListener l) { ls.add(l); }").replace("getAnimatedValue() { return 0f; }","getAnimatedValue() { return end != null ? (Object) end : (Object) 0f; }")
open(p,'w').write(s)
PY
# the Home emblem's still: the real one is a webp, the preview paints a PNG made from it
convert app/src/main/res/drawable-nodpi/home_art_poster.webp $W/poster.png
sed -i "s|fun getDrawable(id: Int): android.graphics.drawable.Drawable? = null|fun getDrawable(id: Int): android.graphics.drawable.Drawable? = android.graphics.drawable.PosterDrawable(if (id == 6) \"app/src/main/res/drawable-nodpi/play_games_controller.png\" else \"$W/poster.png\")|" $W/kt/ContentStubs.kt
java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -nowarn -cp "$STD:$DEPS" -d $W/out $(find $W/java -name '*.java' | LC_ALL=C sort) $(src $W/kt) engine/render/preview/Graphics.kt engine/render/preview/Drawable.kt tools/screen-preview/MemPrefs.kt tools/screen-preview/PosterDrawable.kt $(src adaptive/posture/src monetization/android/src integrity/android/src boards/android/src engine/render/src/main feature/hud/src/main app/src/main/kotlin/app/arcskip/ui) tools/screen-preview/ScreenPreview.kt 2>&1 | grep -v "^Picked up\|^warning:"
javac -nowarn -d $W/out -cp "$W/out:$STD" $(find $W/java -name '*.java' | LC_ALL=C sort) 2>&1 | grep -v "^Picked up\|^Note:" | head -30
java -Djava.awt.headless=true -cp "$STD:$DEPS:$W/out" ScreenPreviewKt "$@" 2>&1 | grep -v "^Picked up\|^_JAVA"
