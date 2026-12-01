package com.jlees.mibudget.data.backup

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import com.jlees.mibudget.BuildConfig
import com.jlees.mibudget.data.BudgetRepository
import com.jlees.mibudget.data.SettingsRepository
import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.SubscriptionPeriodEntity
import com.jlees.mibudget.data.db.displayName
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.newId
import com.jlees.mibudget.domain.CategoryTree
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import com.jlees.mibudget.domain.Money

class BackupManager(
    private val context: Context,
    private val repository: BudgetRepository,
    private val settings: SettingsRepository,
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        // a backup from a newer mi. Budget may hold a setting value this one doesn't know: it gets the default
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
    }

    /** e.g. mi-budget-2026-10-03_14-05-09.mibudgetdata — down to the second so each export gets its own name. */
    fun suggestedFileName(): String =
        "mi-budget-${java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))}.$BACKUP_EXTENSION"

    /** Dumps everything (all records, settings, receipt images) into a zip at [uri]. */
    suspend fun export(uri: Uri): Int = withContext(Dispatchers.IO) {
        val db = repository.database
        // Read everything in one transaction: a payment auto-logged mid-export can't end up in the
        // backup without the subscription change that went with it (or the other way round).
        data class Snapshot(
            val categories: List<CategoryEntity>, val purchases: List<PurchaseEntity>, val subs: List<SubscriptionEntity>,
            val methods: List<PaymentMethodEntity>, val periods: List<SubscriptionPeriodEntity>,
        )
        val snap = db.withTransaction {
            Snapshot(
                db.categoryDao().getAll(), db.purchaseDao().getAll(), db.subscriptionDao().getAll(),
                // Recently Deleted stays on this phone: a deleted subscription's history periods stay out too
                db.paymentMethodDao().getAll(), db.subscriptionPeriodDao().getAll(),
            )
        }
        val categories = snap.categories
        val tree = CategoryTree(categories)
        val purchases = snap.purchases
        val subs = snap.subs
        val methods = snap.methods
        val periods = snap.periods.filter { p -> subs.any { it.id == p.subscriptionId } }
        val s = settings.current()
        val backup = BackupFile(
            appVersion = BuildConfig.VERSION_NAME,
            exportedAt = Instant.now().toString(),
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            currency = Money.currencyCode,
            categories = categories.map { it.toDto(tree.path(it.id).map { p -> p.name }) },
            purchases = purchases.map { it.toDto() },
            subscriptions = subs.map { it.toDto() },
            appSettings = s.forBackup(),
            paymentMethods = methods.map { it.toDto() },
            subscriptionPeriods = periods.map { it.toDto() },
        )
        // Custom pictures used as icons by payment methods, purchases and subscriptions.
        val iconNames = (methods.map { it.icon } + purchases.mapNotNull { it.brandKey } + subs.mapNotNull { it.brandKey })
            .filter { it.startsWith("image:") }.map { it.removePrefix("image:") }.toSet()
        val receiptNames = (purchases.mapNotNull { it.receiptFile } + subs.mapNotNull { it.receiptFile }).toSet()
        // "wt" (write + truncate) isn't supported by every storage app; plain "w" is the fallback.
        val out = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(uri, "w")
            ?: error("Couldn't open the export location")
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("data.json"))
            zip.write(json.encodeToString(BackupFile.serializer(), backup).toByteArray())
            zip.closeEntry()
            receiptNames.forEach { name ->
                val f = repository.receipts.file(name)
                if (f.exists()) {
                    zip.putNextEntry(ZipEntry("receipts/$name"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            iconNames.forEach { name ->
                val f = repository.paymentIcons.file(name)
                if (f.exists()) {
                    zip.putNextEntry(ZipEntry("icons/$name"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        purchases.size + subs.size + categories.size
    }

    /** Reads a backup zip (or a bare data.json) without changing anything. */
    suspend fun load(uri: Uri): LoadedBackup = withContext(Dispatchers.IO) {
        val tmp = com.jlees.mibudget.data.TempFiles.importDir(context).apply { deleteRecursively(); mkdirs() }
        try {
        val receiptsDir = File(tmp, "receipts").apply { mkdirs() }
        val iconsDir = File(tmp, "icons").apply { mkdirs() }
        var dataJson: String? = null
        // Streamed, never read into memory whole: a backup with years of receipt photos can be large.
        val input = (context.contentResolver.openInputStream(uri) ?: error("Couldn't open file")).buffered(64 * 1024)
        input.use { stream ->
        stream.mark(4)
        val isZip = stream.read() == 'P'.code && stream.read() == 'K'.code
        stream.reset()
        if (isZip) {
            ZipInputStream(stream).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    val safe = File(name).name // guards against ../ paths
                    when {
                        name == "data.json" -> dataJson = readCapped(zip).decodeToString()
                        entry.isDirectory || safe.isEmpty() || safe == "." || safe == ".." -> Unit
                        name.startsWith("receipts/") -> unpack(zip, File(receiptsDir, safe))
                        name.startsWith("icons/") -> unpack(zip, File(iconsDir, safe))
                    }
                    entry = zip.nextEntry
                }
            }
        } else {
            dataJson = readCapped(stream).decodeToString()
        }
        }
        val text = dataJson ?: error("This file isn't a mi. Budget backup")
        val file = json.decodeFromString(BackupFile.serializer(), text)
        require(file.format == BACKUP_FORMAT || file.format in LEGACY_BACKUP_FORMATS) { "Not a mi. Budget backup" }
        require(file.schemaVersion <= BACKUP_SCHEMA_VERSION) {
            "This backup was made by a newer mi. Budget. Update the app first."
        }
        LoadedBackup(file, receiptsDir, iconsDir)
        } catch (t: Throwable) {
            tmp.deleteRecursively() // a broken or cancelled load leaves nothing behind
            throw t
        }
    }

    /**
     * A backup is a file from anywhere, so nothing in it is trusted to be a sane size: the data is read up to
     * [MAX_ENTRY] (years of purchases are a few MB), and photos are unpacked only while the phone keeps [MIN_FREE] free.
     */
    private fun readCapped(input: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        copyCapped(input, out)
        return out.toByteArray()
    }

    private fun unpack(input: java.io.InputStream, to: File) {
        to.outputStream().use { copyCapped(input, it) }
        if (to.parentFile!!.usableSpace < MIN_FREE) error("This backup is too big for the space on this phone")
    }

    private fun copyCapped(input: java.io.InputStream, out: java.io.OutputStream) {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) return
            total += n
            if (total > MAX_ENTRY) error("This backup has a file too big to be from mi. Budget")
            out.write(buf, 0, n)
        }
    }

    suspend fun import(backup: LoadedBackup, plan: ImportPlan): ImportResult = withContext(Dispatchers.IO) {
        val db = repository.database
        val file = backup.file
        var result = ImportResult()

        db.withTransaction {
            val existingCats = db.categoryDao().getAll().toMutableList()
            val existingById = existingCats.associateBy { it.id }.toMutableMap()
            val catIdMap = HashMap<String, String>() // backup id -> local id

            // ---- Categories, parents first ----
            val selected = backup.categoryTree.flattened().map { it.first }.filter { it.id in plan.categoryIds }
            for (cat in selected) {
                val parentLocal = cat.parentId?.let { catIdMap[it] }
                    ?: if (cat.parentId != null && cat.parentId in plan.categoryIds) null else plan.destinationParentId
                val sameName = if (plan.mergeCategoriesByName) existingCats.firstOrNull {
                    it.parentId == parentLocal && it.name.equals(cat.name, ignoreCase = true)
                } else null
                val sameId = existingById[cat.id]
                when {
                    sameName != null -> {
                        catIdMap[cat.id] = sameName.id
                        if (plan.duplicates == DuplicateStrategy.REPLACE || (sameName.budgetCents == null && cat.budgetCents != null)) {
                            val merged = sameName.copy(
                                budgetCents = cat.budgetCents ?: sameName.budgetCents,
                                budgetPeriod = if (cat.budgetCents != null) cat.budgetPeriod else sameName.budgetPeriod,
                                icon = if (plan.duplicates == DuplicateStrategy.REPLACE) cat.icon else sameName.icon,
                                color = if (plan.duplicates == DuplicateStrategy.REPLACE) cat.color else sameName.color,
                            )
                            db.categoryDao().upsert(merged)
                        }
                        result = result.copy(categoriesMerged = result.categoriesMerged + 1)
                    }
                    sameId != null && plan.duplicates == DuplicateStrategy.SKIP -> {
                        catIdMap[cat.id] = sameId.id
                        result = result.copy(categoriesMerged = result.categoriesMerged + 1)
                    }
                    else -> {
                        val id = if (sameId != null && plan.duplicates == DuplicateStrategy.KEEP_BOTH) newId() else cat.id
                        val entity = cat.copy(id = id, parentId = parentLocal)
                        db.categoryDao().upsert(entity)
                        existingCats += entity
                        existingById[id] = entity
                        catIdMap[cat.id] = id
                        result = result.copy(categoriesAdded = result.categoriesAdded + 1)
                    }
                }
            }

            fun mapCategory(backupCatId: String?): Pair<Boolean, String?> = when {
                backupCatId == null -> false to null
                backupCatId in catIdMap -> true to catIdMap[backupCatId]
                else -> false to null
            }

            // ---- Custom icon pictures (payment methods, purchases, subscriptions) ----
            backup.iconsDir.listFiles()?.forEach { src ->
                val dst = repository.paymentIcons.file(src.name)
                if (!dst.exists()) src.copyTo(dst)
            }

            // ---- Payment methods: always brought in, merged by id or (case-insensitive) name ----
            val methodIdMap = HashMap<String, String>()
            val localMethods = db.paymentMethodDao().getAll().toMutableList()
            for (dto in file.paymentMethods) {
                val match = localMethods.firstOrNull { it.id == dto.id }
                    ?: localMethods.firstOrNull { it.name.equals(dto.name, ignoreCase = true) && it.last4 == dto.last4 }
                if (match != null) {
                    methodIdMap[dto.id] = match.id
                } else {
                    val entity = dto.toEntity()
                    db.paymentMethodDao().upsert(entity)
                    localMethods += entity
                    methodIdMap[dto.id] = entity.id
                    if (entity.icon.startsWith("image:")) { // a plain name by now (PaymentMethodDto.toEntity)
                        val name = entity.icon.removePrefix("image:")
                        val src = File(backup.iconsDir, name)
                        val dst = repository.paymentIcons.file(name)
                        if (src.exists() && !dst.exists()) src.copyTo(dst)
                    }
                }
            }
            /** Linked id, or — for older backups with only a typed name — a saved method with that name (created if needed). */
            suspend fun mapMethod(id: String?, name: String): String? {
                id?.let { methodIdMap[it] }?.let { return it }
                val n = name.trim()
                if (n.isEmpty()) return null
                localMethods.firstOrNull { it.displayName.equals(n, true) || it.name.equals(n, true) }?.let { return it.id }
                val created = PaymentMethodEntity(name = n, sortOrder = localMethods.size)
                db.paymentMethodDao().upsert(created)
                localMethods += created
                return created.id
            }

            // ---- Subscriptions ----
            val subIdMap = HashMap<String, String>()
            /** Subscriptions actually written by this import (not skipped as duplicates). */
            val importedSubIds = HashSet<String>()
            val existingSubs = db.subscriptionDao().getAll().associateBy { it.id }
            for (dto in file.subscriptions) {
                val (inSelected, localCat) = mapCategory(dto.categoryId)
                val include = inSelected || (dto.categoryId == null && plan.includeUncategorizedSubscriptions) ||
                    (dto.categoryId != null && dto.categoryId !in backup.categoryTree.byId && plan.includeUncategorizedSubscriptions)
                if (!include) continue
                val existing = existingSubs[dto.id]
                if (existing != null && plan.duplicates == DuplicateStrategy.SKIP) {
                    subIdMap[dto.id] = existing.id
                    result = result.copy(subscriptionsSkipped = result.subscriptionsSkipped + 1)
                    continue
                }
                val sub = dto.toEntity()
                if (sub == null) {
                    result = result.copy(damagedSkipped = result.damagedSkipped + 1)
                    continue
                }
                val id = if (existing != null && plan.duplicates == DuplicateStrategy.KEEP_BOTH) newId() else dto.id
                subIdMap[dto.id] = id
                importedSubIds += id
                // Replacing: its price history comes from the backup too, not a mix of both.
                if (existing != null && plan.duplicates == DuplicateStrategy.REPLACE) db.subscriptionPeriodDao().deleteFor(id)
                db.subscriptionDao().upsert(sub.copy(id = id, categoryId = localCat, paymentMethodId = mapMethod(dto.paymentMethodId, dto.paymentMethod)))
                copyReceipt(backup, dto.receiptFile)
                result = result.copy(subscriptionsAdded = result.subscriptionsAdded + 1)
            }

            // ---- Price-history periods of the subscriptions that were imported ----
            val existingPeriodIds = db.subscriptionPeriodDao().getAll().map { it.id }.toSet()
            val newPeriods = file.subscriptionPeriods.mapNotNull { dto ->
                // Only for subscriptions this import wrote: a skipped one keeps its own history.
                val subId = subIdMap[dto.subscriptionId]?.takeIf { it in importedSubIds } ?: return@mapNotNull null
                if (dto.id in existingPeriodIds && plan.duplicates == DuplicateStrategy.SKIP) return@mapNotNull null
                val id = if (dto.id in existingPeriodIds && plan.duplicates == DuplicateStrategy.KEEP_BOTH) newId() else dto.id
                dto.toEntity()?.copy(id = id, subscriptionId = subId)
            }
            if (newPeriods.isNotEmpty()) db.subscriptionPeriodDao().upsertAll(newPeriods)

            // ---- Purchases ----
            val existingPurchases = db.purchaseDao().getAll()
            val existingPurchaseIds = existingPurchases.associateBy { it.id }
            val lookalikes = existingPurchases.map { Triple(it.date, it.merchant.lowercase(), it.amountCents) }.toHashSet()
            for (dto in file.purchases) {
                val (inSelected, localCat) = mapCategory(dto.categoryId)
                val include = inSelected || (dto.categoryId == null && plan.includeUncategorizedPurchases) ||
                    (dto.categoryId != null && dto.categoryId !in backup.categoryTree.byId && plan.includeUncategorizedPurchases)
                if (!include) continue
                // A purchase whose date can't be read is left out (and counted) rather than landing on today.
                val entity = dto.toEntity()
                if (entity == null) {
                    result = result.copy(damagedSkipped = result.damagedSkipped + 1)
                    continue
                }
                val existing = existingPurchaseIds[dto.id]
                val skipLookalike = existing == null && plan.skipLookalikePurchases &&
                    Triple(entity.date, entity.merchant.lowercase(), entity.amountCents) in lookalikes
                if ((existing != null && plan.duplicates == DuplicateStrategy.SKIP) || skipLookalike) {
                    result = result.copy(purchasesSkipped = result.purchasesSkipped + 1)
                    continue
                }
                val id = if (existing != null && plan.duplicates == DuplicateStrategy.KEEP_BOTH) newId() else dto.id
                db.purchaseDao().upsert(
                    entity.copy(
                        id = id,
                        categoryId = localCat,
                        subscriptionId = dto.subscriptionId?.let { subIdMap[it] ?: it },
                        paymentMethodId = mapMethod(dto.paymentMethodId, dto.paymentMethod),
                    )
                )
                copyReceipt(backup, dto.receiptFile)
                result = result.copy(purchasesAdded = result.purchasesAdded + 1)
            }
        }

        // a mi. Budget backup carries the settings whole; an older (Budgey) one carries the few it had
        val newSettings = file.appSettings
        val oldSettings = file.settings
        if (plan.includeSettings && (newSettings != null || oldSettings != null)) {
            settings.update { cur -> if (newSettings != null) cur.restoredFrom(newSettings) else cur.applyDto(oldSettings!!) }
            result = result.copy(settingsApplied = true)
        }
        result
    }

    /**
     * Puts a full backup back exactly as it was (the "undo erase" safety copy): every category,
     * purchase, subscription and payment method comes back with its original id, icon, color and
     * order — no merging with the re-created default categories by name, no skipping look-alikes.
     * The default categories that were re-created after the erase are removed first if they're still
     * empty (so ones you had deleted don't come back); anything you've added since is kept.
     */
    suspend fun restoreExact(backup: LoadedBackup): ImportResult {
        val db = repository.database
        db.withTransaction {
            val cats = db.categoryDao().getAll()
            val tree = CategoryTree(cats)
            val used = (db.purchaseDao().getAll().mapNotNull { it.categoryId } +
                db.subscriptionDao().getAll().mapNotNull { it.categoryId }).toSet()
            val inBackup = backup.file.categories.map { it.id }.toSet()
            cats.filter { c -> c.templateKey != null && c.id !in inBackup && tree.subtreeIds(c.id).none { it in used } }
                .forEach { db.categoryDao().delete(it.id) }
        }
        return import(
            backup,
            ImportPlan(
                categoryIds = backup.file.categories.map { it.id }.toSet(),
                includeUncategorizedPurchases = true,
                includeUncategorizedSubscriptions = true,
                includeSettings = false,
                duplicates = DuplicateStrategy.REPLACE,
                mergeCategoriesByName = false,
                skipLookalikePurchases = false,
            ),
        )
    }

    private fun copyReceipt(backup: LoadedBackup, raw: String?) {
        val name = plainName(raw) ?: return
        val src = File(backup.receiptsDir, name)
        val dst = repository.receipts.file(name)
        if (src.exists() && !dst.exists()) src.copyTo(dst)
    }
}

// ---------------- Mapping ----------------
