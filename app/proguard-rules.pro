# JNI: native code constructs NativeSegment and calls WhisperNative by name.
-keep class app.notchclip.transcribe.NativeSegment { *; }
-keep class app.notchclip.transcribe.WhisperNative { *; }
-keepclasseswithmembernames class * { native <methods>; }
