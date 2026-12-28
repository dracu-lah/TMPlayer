# ProGuard rules for the desktop release image. Shrinking only: no obfuscation, no optimisation,
# so these rules only have to name what is reached without a visible reference in the bytecode.

# The app itself is small next to its libraries, and it uses JNA and D-Bus interfaces by class
# literal and reflection, so it is kept whole.
-keep class com.tmplayer.** { *; }

# TDLib: the JNI side looks up classes and methods by name from native code, and the tdl-coroutines
# DTOs are serialised and decoded by name. All of it stays.
-keep class org.drinkless.** { *; }
-keep class dev.g000sha256.tdl.** { *; }

# Enum.valueOf goes through values(), which nothing calls by name, so shrinking strips it and every
# valueOf then throws "is not an enum class". zxing's QRCodeWriter does exactly that with
# ErrorCorrectionLevel, which left the sign in QR code a spinner forever in release builds only.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# kotlinx.serialization finds a generated serializer through reflection on the companion object.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, RuntimeVisibleAnnotations
-keepclassmembers class **$$serializer { *; }
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# JNA builds its proxies and structure layouts by reflection, and native code calls back into
# these classes by name. The Library, Structure and Callback subtypes carry their own methods and
# fields, which are the native contract, so they keep every member.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }

# mediamp: the mpv bindings are JNI, and the runtime loader unpacks the native libraries by name.
-keep class org.openani.mediamp.** { *; }

# dbus-java: interfaces are proxied with java.lang.reflect.Proxy, signals and exported objects
# are matched by method name and annotation, and transports are found through ServiceLoader.
-keep class org.freedesktop.dbus.** { *; }
-keep class * implements org.freedesktop.dbus.interfaces.DBusInterface { *; }
-keep class * extends org.freedesktop.dbus.messages.DBusSignal { *; }
-keep class * extends org.freedesktop.dbus.types.UInt16 { *; }
-keepclassmembers class * { @org.freedesktop.dbus.annotations.* *; }

# ServiceLoader providers are named in META-INF/services and never referenced from code.
-keep class * implements kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keep class * implements kotlinx.coroutines.CoroutineExceptionHandler { *; }
-keepnames class * implements org.slf4j.spi.SLF4JServiceProvider
-keep class org.slf4j.** { *; }
-keep class org.slf4j.nop.** { *; }

# FileKit's dialogs reach the platform through JNA and Swing.
-keep class io.github.vinceglb.filekit.** { *; }
-keep class kotlinx.io.** { *; }

# Sentry (crash reports, off until the viewer turns them on): integrations and the transport are
# looked up by class name, and its JSON serialisers are reached through tables, not calls.
-keep class io.sentry.** { *; }

# In-app trailers (trailer/CefTrailerEngine): Chromium's native side calls JCEF's handlers, adapters
# and callbacks back by name, and jcefmaven reads build_meta.json through Gson's reflection.
# JOGL is left out on purpose (off-screen mode only); -dontwarn below covers its mentions.
-keep class org.cef.** { *; }
-keep class me.friwi.jcefmaven.** { *; }
-keep class com.google.gson.** { *; }

# Native methods keep their names whatever class they are in.
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }

# Optional dependencies that the libraries mention and the app never loads.
-dontwarn **
-ignorewarnings

# os/LinuxDisplayRate reaches Skiko's Linux frame limiter by reflection.
-keep class org.jetbrains.skiko.SkiaLayer { *** getRedrawer$skiko(); }
-keep class org.jetbrains.skiko.redrawer.LinuxOpenGLRedrawer { *** frameLimiter; *** frameLimit; }
-keep class org.jetbrains.skiko.FrameLimiter { *** frameMillis; }

# Our Direct3DContextHandler in Skiko's place (its native method is found by name), and what it and
# os/GpuDevice read by reflection to get a lost device back.
-keep class org.jetbrains.skiko.context.Direct3DContextHandler { *; }
-keep class org.jetbrains.skiko.redrawer.Direct3DRedrawer { *** device; }
-keep class org.jetbrains.skiko.SkiaLayer { *** redrawerManager; }
-keep class org.jetbrains.skiko.redrawer.RedrawerManager { *** fallbackRenderApiQueue; }
