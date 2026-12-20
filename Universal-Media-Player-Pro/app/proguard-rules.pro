# Native renderer JNI entry points are called by name.
-keep class com.victoryukpong.universalmediaplayerpro.graphics.NativeRenderer { *; }
-keepclasseswithmembernames class * { native <methods>; }
