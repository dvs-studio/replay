# Native renderer JNI entry points are called by name.
-keep class com.victoryukpong.universalmediaplayerpro.graphics.NativeRenderer { *; }
-keepclasseswithmembernames class * { native <methods>; }

# Google Filament native JNI bridges & gltfio.
-keep class com.google.android.filament.** { *; }
-keep class com.google.android.filament.proguard.UsedBy*
-keep @com.google.android.filament.proguard.UsedBy* class * { *; }
-keepclassmembers class * { @com.google.android.filament.proguard.UsedBy* *; }
