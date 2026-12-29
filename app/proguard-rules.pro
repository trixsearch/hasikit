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

# ── Eclipse Paho MQTT (v1.1.20 CRITICAL — the Watch Party create crash) ──────
# Paho's LoggerFactory loads its logger class by NAME via Class.forName
# ("org.eclipse.paho.client.mqttv3.logging.JSR47Logger"). R8 sees no direct
# reference to that class and strips it — Class.forName then fails and
# LoggerFactory throws "MissingResourceException: Error locating the logging
# class", which killed the app the moment Create Party built the MQTT client
# (the user's log, 2026-12-29/30: four identical crashes). Keep the whole
# logging package (it is only reached reflectively).
-keep class org.eclipse.paho.client.mqttv3.logging.** { *; }
-dontwarn org.eclipse.paho.client.mqttv3.**
-dontwarn javax.net.ssl.**
-dontwarn javax.management.**

# ── Compose / Material3 / Coil / Media3: consumer rules ship with the AARs ────
# (no manual rules needed — listed here so the intent is explicit)
-dontwarn coil.**
