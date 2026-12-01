# kotlinx.serialization brings its own R8 rules (in its library); the release build's backup and settings use them.

# Gemini Nano (ML Kit GenAI). It talks to Android's AICore service over IPC, and its runtime reads its generated
# message classes by reflection. Its own rules cover that, but Gemini Nano can only be tried on a real phone, so the
# whole library is kept as it is in the debug build: shrinking can't be why a release build doesn't offer it (1.0.1).
-keep class com.google.mlkit.genai.** { *; }
-keep class com.google.android.gms.internal.mlkit_genai_prompt.** { *; }
-dontwarn com.google.mlkit.genai.**
