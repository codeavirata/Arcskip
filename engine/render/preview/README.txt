Dev-only, never shipped. Draws the real renderer code (engine/render, feature/hud) with Java2D instead of Android, so a frame can be looked at without a device.
  build-classes.sh   compiles the JVM modules and the Android-facing code against tools/android-stubs into /tmp/aout (this is the offline typecheck)
  smoke.sh           plays full runs through WorldRenderer with the no-op stubs and fails on any exception
  preview.sh [Main] [scene]
                     same code, but with Graphics.kt (a Java2D stand-in for android.graphics) instead of the stubs.
                       Preview    (default) the world: orbs, trails, hazards, wells      -> /tmp/preview
                       HudPreview the HUD and the finger tutorial in four postures        -> /tmp/hudpreview/<scene>_<name>.png
                                  scenes: phone, tablet, tabletop, split (omit to render all four)
  tutorial-test.sh   fast compile and run of the hud math tests and the tutorial tests (about 30 s; the same tests tools/verify-offline.sh runs)
Differences from a phone: Java2D, not Skia (anti-aliasing and gradients differ slightly), additive glows (PorterDuff.ADD) draw as normal blends,
and the glass card is not blurred. Run build-classes.sh first.
