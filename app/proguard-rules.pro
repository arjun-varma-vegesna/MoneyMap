# kotlinx.serialization brings its own R8 rules (in its library); the release build's backup and settings use them.

# Gemini Nano (ML Kit GenAI). Its native code looks up Java classes, fields and methods by their exact names through
# JNI, and R8 renames or removes them in release builds; it also talks to Android's AICore service.
-keep class com.google.mlkit.genai.** { *; }
-dontwarn com.google.mlkit.genai.**
