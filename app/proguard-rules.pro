# Step 1: minimal rules. Native core bridges (libbox / libv2ray / byedpi) are
# reached from JNI, so their entry points must keep their names.
-keepclasseswithmembernames class * {
    native <methods>;
}

# Step 3: engines are built by class name from EngineProvider.
-keep class com.freedpi.proxy.core.StubTunnelEngine { *; }
-keep class io.nekohasekai.libbox.** { *; }
-keep class go.** { *; }
-keep class libv2ray.** { *; }
-keep class com.freedpi.proxy.core.libbox.** { *; }
-keep class com.freedpi.proxy.core.xray.** { *; }
-keep class com.freedpi.proxy.core.byedpi.** { *; }
-keep class com.freedpi.proxy.core.libbox.** { *; }
-keep class com.freedpi.proxy.core.xray.** { *; }
-keep class com.freedpi.proxy.core.byedpi.** { *; }
-keep class com.freedpi.proxy.service.byedpi.NativeByeDpiAdapter { *; }

# Step 4: Glance creates action callbacks and the receiver by name.
-keep class com.freedpi.proxy.widget.** { *; }
-keep class * extends androidx.glance.appwidget.action.ActionCallback { *; }
-keep class com.freedpi.proxy.service.QuickTileService { *; }

# Room / WorkManager ship their own rules; keep annotations readable in crashes.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
