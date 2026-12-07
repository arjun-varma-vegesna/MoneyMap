package com.jlees.mibudget.ui.tools

import android.content.Context
import android.net.Uri
import com.jlees.mibudget.domain.Check
import com.jlees.mibudget.domain.CustomKind
import com.jlees.mibudget.domain.SplitItem
import com.jlees.mibudget.domain.SplitMode
import com.jlees.mibudget.domain.SplitPerson
import com.jlees.mibudget.domain.TipSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** A check split in progress, as saved on the phone. */
@Serializable
data class SavedSplit(
    val items: List<Item> = emptyList(),
    val subtotalOverride: Long? = null,
    val taxCents: Long = 0,
    val feesCents: Long = 0,
    val tipPercent: Double? = 18.0,
    val tipAmount: Long? = null,
    val people: List<Person> = emptyList(),
    val mode: String = SplitMode.EVEN.name,
    val customKind: String = CustomKind.AMOUNT.name,
    val tipByOrder: Boolean = true,
    val subtotalText: String = "",
    val taxText: String = "",
    val feesText: String = "",
    val tipAmountText: String = "",
    /** Path of the saved receipt photo. */
    val image: String? = null,
    val summary: String? = null,
    /** What the scan read ("View text"). */
    val scanText: List<Section> = emptyList(),
    val savedAt: Long = System.currentTimeMillis(),
) {
    @Serializable
    data class Section(val title: String, val text: String)

    @Serializable
    data class Item(val id: String, val name: String, val priceCents: Long, val qty: Int = 1, val people: List<String> = emptyList())

    @Serializable
    data class Person(val id: String, val name: String, val sharesTip: Boolean = true, val custom: String = "")

    /** Worth offering to resume (not just two blank people and an empty bill). */
    val isMeaningful: Boolean
        get() = items.isNotEmpty() || image != null || subtotalOverride != null || taxCents != 0L || feesCents != 0L ||
            people.any { it.name.isNotBlank() || it.custom.isNotBlank() } || people.size > 2

    fun toCheck() = Check(
        items = items.map { SplitItem(it.id, it.name, it.priceCents, it.qty, it.people.toSet()) },
        subtotalOverride = subtotalOverride,
        taxCents = taxCents,
        feesCents = feesCents,
        tip = TipSpec(percent = tipPercent, amountCents = tipAmount),
        people = people.map { SplitPerson(it.id, it.name, it.sharesTip, it.custom) }.ifEmpty { listOf(SplitPerson("p1", ""), SplitPerson("p2", "")) },
        mode = com.jlees.mibudget.data.enumOr(mode, SplitMode.EVEN),
        customKind = com.jlees.mibudget.data.enumOr(customKind, CustomKind.AMOUNT),
        tipByOrder = tipByOrder,
    )

    fun toInputs() = BillInputs(subtotalText, taxText, feesText, tipAmountText)

    companion object {
        fun of(ch: Check, inputs: BillInputs, image: File?, summary: String?, scanText: List<com.jlees.mibudget.ui.components.ScanTextSection> = emptyList()) = SavedSplit(
            items = ch.items.map { Item(it.id, it.name, it.priceCents, it.qty, it.people.toList()) },
            subtotalOverride = ch.subtotalOverride,
            taxCents = ch.taxCents,
            feesCents = ch.feesCents,
            tipPercent = ch.tip.percent,
            tipAmount = ch.tip.amountCents,
            people = ch.people.map { Person(it.id, it.name, it.sharesTip, it.custom) },
            mode = ch.mode.name,
            customKind = ch.customKind.name,
            tipByOrder = ch.tipByOrder,
            subtotalText = inputs.subtotal,
            taxText = inputs.tax,
            feesText = inputs.fees,
            tipAmountText = inputs.tipAmount,
            image = image?.path,
            summary = summary,
            scanText = scanText.map { Section(it.title, it.text) },
        )
    }
}

/** Keeps one check split (and its receipt photo) in the app's private storage. */
class SplitStore(private val context: Context) {
    private val dir get() = File(context.filesDir, "tools").apply { mkdirs() }
    private val file get() = File(dir, "check_split.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun load(): SavedSplit? = withContext(Dispatchers.IO) {
        synchronized(writeLock) {
            runCatching { json.decodeFromString(SavedSplit.serializer(), file.readText()) }.getOrNull()
        }
    }

    suspend fun save(split: SavedSplit) = withContext(Dispatchers.IO) { saveNow(split) }

    /** Writes right away (used when the screen closes). Empty splits remove the save instead. */
    fun saveNow(split: SavedSplit) {
        // One writer at a time: the screen closing (main thread) and a debounced save in the
        // background used to write the same temp file at once and could corrupt the saved split.
        synchronized(writeLock) {
            runCatching {
                if (!split.isMeaningful) {
                    file.delete()
                    return
                }
                com.jlees.mibudget.data.writeAtomically(file, json.encodeToString(SavedSplit.serializer(), split))
            }
        }
    }

    private companion object {
        /** Shared by every SplitStore (there's one file). */
        val writeLock = Any()
    }

    /**
     * The receipt photo you picked, kept so rescans work and it survives leaving the screen: upright and at most 2400 px
     * (the size the text reader reads it at anyway), not the camera's full 3–5 MB. One at a time.
     */
    private val photos = com.jlees.mibudget.data.ReceiptStore(context, folder = "check_split", maxDimension = 2400, quality = 90)

    suspend fun keepImage(uri: Uri): File {
        val name = photos.importImage(uri)
        withContext(Dispatchers.IO) { photos.cleanupOrphans(setOf(name)) }
        com.jlees.mibudget.data.TempFiles.releaseCamera(context, uri) // our own camera capture isn't needed once copied
        return photos.file(name)
    }

    /**
     * Deletes split photos the saved split doesn't use (e.g. you left with nothing worth keeping,
     * so nothing was saved). Run when the screen closes and at app start.
     */
    fun cleanupPhotos(before: Long = Long.MAX_VALUE) {
        synchronized(writeLock) {
            runCatching {
                val keep = runCatching { json.decodeFromString(SavedSplit.serializer(), file.readText()).image }.getOrNull()
                    ?.let { File(it).name }
                photos.cleanupOrphans(setOfNotNull(keep), before)
                // photos kept by 1.0.0 and earlier, beside the saved split
                dir.listFiles()?.filter { it.name.startsWith("check_split_receipt_") && it.name != keep }?.forEach { it.delete() }
                dir.listFiles()?.filter { it.name.startsWith("check_split.json") && it.name.endsWith(".tmp") }?.forEach { it.delete() }
            }
        }
    }

    /** Forget the saved split and its photo. */
    fun clear() {
        synchronized(writeLock) {
            runCatching {
                file.delete()
                photos.cleanupOrphans(emptySet())
            }
        }
    }
}
