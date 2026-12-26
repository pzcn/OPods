-keep class dev.pedroz.opods.Native { *; }
# Shizuku instantiates the user service by class name in its own process.
-keep class dev.pedroz.opods.ShutterUserService { public <init>(); }
-keep class top.yukonga.miuix.kmp.material.** { *; }
-keep class top.yukonga.miuix.kmp.blur.** { *; }
-keep class top.yukonga.miuix.kmp.glass.** { *; }
