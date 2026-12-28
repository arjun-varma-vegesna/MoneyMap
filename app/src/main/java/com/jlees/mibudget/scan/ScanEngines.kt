package com.jlees.mibudget.scan

/**
 * The scanners you can choose from (Settings → Scanner): the built-in Standard reader, or Gemini Nano, Google's
 * on-device AI that looks at the picture itself (part of some phones; Android manages its model).
 */
enum class ScanEngine(
    val title: String,
    val summary: String,
    val speed: String,
) {
    STANDARD(
        title = "Standard",
        summary = "Google's text reader plus Money Map's rules. Built in, works on every phone.",
        speed = "about 1 s",
    ),
    GEMINI_NANO(
        title = "Gemini Nano",
        summary = "Google's on-device AI, built into Android on supported phones. Looks at the picture. Money Map checks automatically whether this phone has it; Android manages the model, so nothing is stored in Money Map.",
        speed = "about 2–4 s",
    ),
}
