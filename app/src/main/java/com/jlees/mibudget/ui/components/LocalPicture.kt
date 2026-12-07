// Pictures kept on the phone (receipt photos, custom icons), drawn without an image library: decoded off the main
// thread at about the size they're shown (ImageDecode, turned upright from their EXIF), and kept in a small cache so a
// list scrolling back over them doesn't decode them again. Their names are unique (a replaced picture gets a new one),
// so a cached picture never goes stale.
package com.jlees.mibudget.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.jlees.mibudget.data.ImageDecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Decoded pictures, capped at ~16 MB. */
private val pictures = object : android.util.LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** Frees the decoded pictures (Android asked the app to use less memory). */
fun trimPictures() = pictures.evictAll()

/** [file], decoded at most [maxPx] on its longest side. Until it's ready (or if it can't be read) its place stays empty. */
@Composable
fun LocalPicture(file: File, contentDescription: String?, maxPx: Int, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val key = "${file.path}@$maxPx"
    val bitmap by produceState(pictures.get(key), key) {
        val cached = pictures.get(key)
        value = cached
        if (cached == null) value = withContext(Dispatchers.IO) {
            ImageDecode.decodeUpright(file, maxPx)?.asImageBitmap()?.also { pictures.put(key, it) }
        }
    }
    val b = bitmap
    if (b != null) Image(b, contentDescription, modifier, contentScale = contentScale) else Box(modifier)
}
