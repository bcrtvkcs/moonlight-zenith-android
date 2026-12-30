# Don't obfuscate code
-dontobfuscate

# Our code
-keep class com.limelight.binding.input.evdev.* {*;}
-keep class com.limelight.binding.audio.OboeAudioRenderer {*;}
-keep class com.limelight.binding.video.VulkanVideoBridge {*;}

# Moonlight common
-keep class com.limelight.nvstream.jni.* {*;}

# Okio
-keep class sun.misc.Unsafe {*;}
-dontwarn java.nio.file.*
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn okio.**

# jMDNS
-dontwarn javax.jmdns.impl.DNSCache
-dontwarn org.slf4j.**

# Kyant0 AndroidLiquidGlass (Backdrop) & Shapes
-keep class com.kyant.backdrop.** { *; }
-keep class com.kyant.shapes.** { *; }
-keep class com.kyant.capsule.** { *; }
-dontwarn com.kyant.backdrop.**
-dontwarn com.kyant.shapes.**
-dontwarn com.kyant.capsule.**

# NEORUAA Glasmio Liquid Glass (native SDF JNI & RuntimeShaders)
-keep class io.github.neoruaa.glasmio.glass.LiquidMenuNativeField { *; }
-dontwarn io.github.neoruaa.glasmio.**
-dontwarn io.github.nevodev.sfcompose.**
-dontwarn com.nevoit.sfcompose.**
