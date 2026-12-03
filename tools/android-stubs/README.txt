Hand-written approximations of the few Android and AndroidX classes that adaptive/posture, feature/hud, engine/render
and app use (android.*, androidx.core, androidx.window).
They exist only so tools/verify-offline.sh can type-check the Android code without an Android SDK.
They are NOT the real SDK: a green check here proves the Kotlin is well-formed and consistent with these stubs,
not that every call matches the real API. Build the real thing with Gradle and the Android SDK.
Class and method names follow the real APIs (androidx.window 1.5.1, androidx.core 1.19.1); where a signature was
simplified it is only to keep the stub small.
