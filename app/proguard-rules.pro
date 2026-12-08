# Hasikit R8 rules — release builds run with minify + resource shrinking.
# Everything here guards reflection/JNI entry points; the app crashes at runtime
# (not at compile time) when one of these is missing.

# ── TDLib (bundled org.drinkless.tdlib sources + libtdjni.so) ────────────────
# The native side looks up Java classes/methods by name via JNI.
-keep class org.drinkless.tdlib.** { *; }
-dontwarn org.drinkless.tdlib.**

# ── Hilt / Dagger ────────────────────────────────────────────────────────────
# Generated components are kept by their own rules; this covers injected classes.
-keep class dagger.hilt.** { *; }
-keepclasseswithmembernames class * { @dagger.* <fields>; }
-keepclasseswithmembernames class * { @javax.inject.* <fields>; }
-keepclasseswithmembernames class * { @hilt.* <init>(...); }

# ── Room ─────────────────────────────────────────────────────────────────────
-keep class androidx.room.** { *; }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.**

# ── Kotlin coroutines ────────────────────────────────────────────────────────
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlinx.coroutines.**

# ── WorkManager + Hilt worker factory ────────────────────────────────────────
-keep class androidx.work.** { *; }
-keep class androidx.hilt.work.** { *; }
-dontwarn androidx.work.**

# ── Keep BuildConfig constants (BuildConfig.TELEGRAM_*, UPDATE_FEED_URL) ──────
-keep class com.trixsearch.hasikit.BuildConfig { *; }

# ── Compose / Material3 / Coil / Media3: consumer rules ship with the AARs ────
# (no manual rules needed — listed here so the intent is explicit)
-dontwarn coil.**
