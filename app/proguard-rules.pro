# NewPipeExtractor runs YouTube's own JavaScript through Rhino, which works by reflection.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn org.jspecify.**
-dontwarn com.google.re2j.**
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
# TagLib's native code creates these by name.
-keep class com.kyant.taglib.** { *; }
-keep class com.roberrini.sillon.playback.CastOptionsProvider { *; }
# The text reader finds its own parts by name, from the manifest.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
