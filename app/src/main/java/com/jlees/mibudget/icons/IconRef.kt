package com.jlees.mibudget.icons

/**
 * What icon an item uses, stored as a short string (purchase/subscription `brandKey`,
 * payment method `icon`):
 *
 *   null              → Auto: detect the brand from the name (merchants only)
 *   "" / "none"       → No brand: show the category icon
 *   "brand:<id>"      → A brand from the catalog (a bare "<id>" is the older form)
 *   "text:#RRGGBB:ABC"→ Custom 1–3 letters on a color
 *   "image:<file>"    → Your own picture (app storage, folder "icons")
 *   "generic:<key>"   → A plain symbol (cash, card, bank…)
 */
sealed interface IconRef {
    data object Auto : IconRef
    data object None : IconRef
    data class BrandRef(val id: String) : IconRef
    data class Text(val text: String, val color: Long) : IconRef
    data class Image(val file: String) : IconRef
    data class Generic(val key: String) : IconRef

    companion object {
        const val MAX_TEXT = 3

        private fun validFileName(file: String): String? =
            file.takeIf { it.isNotBlank() && it != "." && it != ".." && '/' !in it && '\\' !in it }

        /** Slices by Unicode code points so emoji/surrogate pairs are never split in half. */
        private fun takeCodePoints(s: String, max: Int): String {
            var offset = 0
            var count = 0
            while (offset < s.length && count < max) {
                offset += Character.charCount(s.codePointAt(offset))
                count++
            }
            return s.substring(0, offset)
        }

        fun parse(key: String?): IconRef = when {
            key == null -> Auto
            key.isEmpty() || key == "none" -> None
            key.startsWith("brand:") -> BrandRef(key.removePrefix("brand:"))
            key.startsWith("image:") -> validFileName(key.removePrefix("image:"))?.let(::Image) ?: None
            key.startsWith("generic:") -> Generic(key.removePrefix("generic:"))
            key.startsWith("text:") -> {
                val rest = key.removePrefix("text:")
                val color = rest.substringBefore(':', "")
                val text = rest.substringAfter(':', rest)
                Text(takeCodePoints(text, MAX_TEXT), parseColor(color) ?: 0xFF607D8B)
            }
            else -> BrandRef(key) // legacy: bare brand id
        }

        fun text(text: String, color: Long): String =
            "text:#%06X:%s".format(color and 0xFFFFFF, takeCodePoints(text.trim(), MAX_TEXT))

        fun brand(id: String) = "brand:$id"

        /** "#RRGGBB" as an opaque colour, or null (strict hex digits only; rejects "-12345"). */
        fun parseColor(hex: String): Long? {
            val clean = hex.removePrefix("#")
            if (clean.length != 6 || !clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            return clean.toLongOrNull(16)?.let { 0xFF000000 or it }
        }
    }
}
