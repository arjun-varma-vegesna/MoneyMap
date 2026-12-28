// What a restore is asked to do (the choices on the Restore screen) and what it did.
package com.jlees.mibudget.data.backup

import com.jlees.mibudget.domain.CategoryTree
import java.io.File

/** What to do when an imported record already exists (same id). */
enum class DuplicateStrategy(val label: String, val description: String) {
    SKIP("Keep Mine", "Existing items are left untouched"),
    REPLACE("Replace", "Imported items overwrite existing ones"),
    KEEP_BOTH("Keep Both", "Imported items are added as copies"),
}

/** The user's choices on the import screen. */
data class ImportPlan(
    /** Backup category ids to import. Purchases/subscriptions in these categories come along. */
    val categoryIds: Set<String>,
    val includeUncategorizedPurchases: Boolean,
    val includeUncategorizedSubscriptions: Boolean,
    val includeSettings: Boolean,
    val duplicates: DuplicateStrategy = DuplicateStrategy.SKIP,
    /** Reuse an existing category with the same name at the same place instead of creating a twin. */
    val mergeCategoriesByName: Boolean = true,
    /** Skip purchases with identical date + merchant + amount to one already here. */
    val skipLookalikePurchases: Boolean = true,
    /** Where selected top-level categories land (null = top level). */
    val destinationParentId: String? = null,
)

data class ImportResult(
    val categoriesAdded: Int = 0,
    val categoriesMerged: Int = 0,
    val purchasesAdded: Int = 0,
    val purchasesSkipped: Int = 0,
    val subscriptionsAdded: Int = 0,
    val subscriptionsSkipped: Int = 0,
    val settingsApplied: Boolean = false,
    /** Rows left out because the backup had them damaged (e.g. a date that can't be read). */
    val damagedSkipped: Int = 0,
)

/** A parsed backup waiting for the user to pick what to import. */
class LoadedBackup(val file: BackupFile, val receiptsDir: File, val iconsDir: File) {
    val categoryTree = CategoryTree(file.categories.map { it.toEntity() })

    /** Deletes the unpacked photos (call once the import is done or cancelled). */
    fun release() {
        runCatching { receiptsDir.parentFile?.deleteRecursively() }
    }
}
