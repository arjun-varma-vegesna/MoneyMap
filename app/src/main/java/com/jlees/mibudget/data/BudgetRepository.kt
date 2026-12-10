package com.jlees.mibudget.data


import kotlinx.coroutines.flow.flowOn
import androidx.room.withTransaction
import com.jlees.mibudget.data.db.AppDatabase
import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.DebtInterestType
import com.jlees.mibudget.data.db.DebtPersonInterestEntity
import com.jlees.mibudget.data.db.DebtSettlementEntity
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.LoanEntity
import com.jlees.mibudget.data.db.totalTermMonths
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.displayName
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionPeriodEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.data.db.cycle
import com.jlees.mibudget.domain.CategoryTree
import com.jlees.mibudget.domain.Renewals
import com.jlees.mibudget.data.db.isLive
import com.jlees.mibudget.icons.BrandCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import java.time.LocalDate
import kotlinx.coroutines.sync.withLock

/** Pending changes to a subscription's logged payments (see [BudgetRepository.planHistorySync]). */
data class HistorySync(
    val toAdd: List<PurchaseEntity>,
    val toUpdate: List<PurchaseEntity>,
    val toRemove: List<PurchaseEntity>,
) {
    val isEmpty: Boolean get() = toAdd.isEmpty() && toUpdate.isEmpty() && toRemove.isEmpty()
}

/** Note on payments the app logs for a subscription. */
const val AUTO_NOTE = "Auto-logged subscription payment"
/** …and on one logged on a next-payment date set by hand (off the usual rhythm). */
const val HAND_SET_NOTE = "Auto-logged subscription payment (date set by hand)"

/** Single source of truth for all budget data. Screens observe the Flows; writes go through here. */
class BudgetRepository(
    private val db: AppDatabase,
    val receipts: ReceiptStore,
    private val brands: BrandCatalog,
    val paymentIcons: ReceiptStore,
) {
    private val categoryDao = db.categoryDao()
    private val purchaseDao = db.purchaseDao()
    private val subscriptionDao = db.subscriptionDao()
    private val paymentMethodDao = db.paymentMethodDao()
    private val periodDao = db.subscriptionPeriodDao()
    private val incomeDao = db.incomeDao()
    private val debtDao = db.debtDao()
    private val loanDao = db.loanDao()

    // Lightweight latest-emission snapshots so item detail screens render immediately on frame 1 (no skeleton flash or
    // mid-morph segment changes) while still verifying against Room in the background.
    @Volatile var latestCategoryTree: CategoryTree = CategoryTree.EMPTY
        private set
    @Volatile var latestPaymentMethods: List<PaymentMethodEntity> = emptyList()
        private set
    @Volatile private var latestPurchaseList: List<PurchaseEntity> = emptyList()
    @Volatile private var latestSubscriptionList: List<SubscriptionEntity> = emptyList()

    fun cachedPurchase(id: String): PurchaseEntity? = latestPurchaseList.firstOrNull { it.id == id }
    fun cachedSubscription(id: String): SubscriptionEntity? = latestSubscriptionList.firstOrNull { it.id == id }

    val categories: Flow<List<CategoryEntity>> = categoryDao.observeAll()
    // built off the main thread (every screen collecting it would otherwise build it there)
    val categoryTree: Flow<CategoryTree> = categories.map { CategoryTree(it) }.flowOn(kotlinx.coroutines.Dispatchers.Default).onEach { latestCategoryTree = it }
    val purchases: Flow<List<PurchaseEntity>> = purchaseDao.observeAll().onEach { latestPurchaseList = it }
    val subscriptions: Flow<List<SubscriptionEntity>> = subscriptionDao.observeAll().onEach { latestSubscriptionList = it }
    val merchants: Flow<List<String>> = purchaseDao.observeMerchants()
    /** Saved payment methods (including archived ones, last). */
    val paymentMethods: Flow<List<PaymentMethodEntity>> = paymentMethodDao.observeAll().onEach { latestPaymentMethods = it }
    /** Salary and other incomes (strictly separate from purchases/spends and borrows/lends). */
    val incomes: Flow<List<IncomeEntity>> = incomeDao.observeAll()
    val incomeTitles: Flow<List<String>> = incomeDao.observeTitles()
    /** Borrows & Lends (strictly separate from purchases/spends and incomes). */
    val debts: Flow<List<DebtEntity>> = debtDao.observeAll()
    val debtSettlements: Flow<List<DebtSettlementEntity>> = debtDao.observeAllSettlements()
    val debtInterests: Flow<List<DebtPersonInterestEntity>> = debtDao.observeAllInterests()
    val debtPeople: Flow<List<String>> = debtDao.observePeople()
    /** Bank/personal Loans with EMI & amortization schedule. */
    val loans: Flow<List<LoanEntity>> = loanDao.observeAll()

    // ---------- Purchases ----------

    /** Runs [block] inside a single Room database transaction. */
    suspend fun <T> runInTransaction(block: suspend () -> T): T = db.withTransaction { block() }

    suspend fun purchase(id: String) = purchaseDao.get(id)

    /** Active (non-trashed) purchase by [id], or null if missing or in Recently Deleted. */
    suspend fun activePurchase(id: String) = purchaseDao.getActive(id)

    suspend fun savePurchase(p: PurchaseEntity) =
        purchaseDao.upsert(p.copy(updatedAt = System.currentTimeMillis()))

    /** Takes back something just added (the Undo of "Logged a payment"): gone for good, not to Recently Deleted. */
    suspend fun removePurchase(id: String) {
        val removed = db.withTransaction {
            purchaseDao.get(id)?.also { purchaseDao.delete(it) }
        }
        removed?.let { deleteReceiptIfUnused(it.receiptFile) }
    }

    /** Moves it to Recently Deleted (Undo, or restore it from there). */
    suspend fun deletePurchase(p: PurchaseEntity) = purchaseDao.trash(listOf(p.id), System.currentTimeMillis())

    /** Bulk delete (to Recently Deleted) in one transaction (chunked for SQLite's bind-variable limit). */
    suspend fun deletePurchases(list: List<PurchaseEntity>) {
        if (list.isEmpty()) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            list.map { it.id }.chunked(SQL_CHUNK).forEach { purchaseDao.trash(it, now) }
        }
    }

    /** Puts deleted purchases back (Undo), in one transaction without overwriting concurrent edits. */
    suspend fun restorePurchases(list: List<PurchaseEntity>) {
        if (list.isEmpty()) return
        db.withTransaction {
            list.map { it.id }.chunked(SQL_CHUNK).forEach { purchaseDao.untrash(it) }
        }
    }

    /**
     * Refunds [cents] of it (the whole amount by default): it stays in history, marked refunded, and only what's left
     * counts toward budgets and charts. 0 takes the refund back off.
     */
    suspend fun refundPurchase(p: PurchaseEntity, cents: Long = p.amountCents) =
        savePurchase(com.jlees.mibudget.domain.Refunds.apply(p, cents, java.time.LocalDate.now()))

    // ---------- Recently Deleted ----------

    val deletedPurchases: Flow<List<PurchaseEntity>> = purchaseDao.observeDeleted()
    val deletedSubscriptions: Flow<List<SubscriptionEntity>> = subscriptionDao.observeDeleted()

    suspend fun restoreFromTrash(purchaseIds: List<String>, subscriptionIds: List<String>) = db.withTransaction {
        purchaseIds.chunked(SQL_CHUNK).forEach { purchaseDao.untrash(it) }
        subscriptionIds.chunked(SQL_CHUNK).forEach { subscriptionDao.untrash(it) }
    }

    /** Deletes one thing in Recently Deleted for good (Delete Forever). */
    suspend fun purgeOne(purchaseId: String? = null, subscriptionId: String? = null, keepIconKeys: Set<String> = emptySet()) {
        val receiptsToCheck = ArrayList<String?>()
        val iconsToCheck = ArrayList<String?>()
        db.withTransaction {
            purchaseId?.let { id ->
                purchaseDao.get(id)?.takeIf { it.deletedAt != null }?.let { p ->
                    if (purchaseDao.deleteIfTrashed(id) > 0) {
                        receiptsToCheck += p.receiptFile
                        iconsToCheck += p.brandKey
                    }
                }
            }
            subscriptionId?.let { id ->
                subscriptionDao.get(id)?.takeIf { it.deletedAt != null }?.let { s ->
                    if (subscriptionDao.deleteIfTrashed(id) > 0) {
                        periodDao.deleteFor(s.id)
                        receiptsToCheck += s.receiptFile
                        iconsToCheck += s.brandKey
                    }
                }
            }
        }
        receiptsToCheck.forEach { deleteReceiptIfUnused(it) }
        iconsToCheck.forEach { deleteIconIfUnused(it, keepIconKeys) }
    }

    /**
     * Deletes for good what has been in Recently Deleted since before [before] (now: everything in it), with their
     * history periods, receipt photos and custom icons once nothing else uses them.
     */
    suspend fun purgeTrash(before: Long, keepIconKeys: Set<String> = emptySet()): Int {
        val (ps, ss) = db.withTransaction {
            val trashedPs = purchaseDao.trashedBefore(before)
            val trashedSs = subscriptionDao.trashedBefore(before)
            if (trashedPs.isNotEmpty()) {
                trashedPs.map { it.id }.chunked(SQL_CHUNK).forEach { purchaseDao.deleteManyIfTrashed(it) }
            }
            trashedSs.forEach { s ->
                if (subscriptionDao.deleteIfTrashed(s.id) > 0) periodDao.deleteFor(s.id)
            }
            trashedPs to trashedSs
        }
        if (ps.isEmpty() && ss.isEmpty()) return 0
        (ps.map { it.receiptFile } + ss.map { it.receiptFile }).distinct().forEach { deleteReceiptIfUnused(it) }
        (ps.map { it.brandKey } + ss.map { it.brandKey }).distinct().forEach { deleteIconIfUnused(it, keepIconKeys) }
        return ps.size + ss.size
    }

    /** How many things have been in Recently Deleted since before [before] (what a purge then would delete). */
    suspend fun trashCountBefore(before: Long): Int = purchaseDao.trashedBefore(before).size + subscriptionDao.trashedBefore(before).size

    suspend fun setCategory(purchaseIds: List<String>, categoryId: String?) {
        if (purchaseIds.isEmpty()) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            purchaseIds.chunked(SQL_CHUNK).forEach { purchaseDao.setCategory(it, categoryId, now) }
        }
    }

    /**
     * Suggests a category for a merchant: first whatever you used last time for that
     * merchant, then the brand's default category (if that default category still exists).
     */
    suspend fun suggestCategory(merchant: String, brandKey: String? = null): String? {
        if (merchant.isBlank()) return null
        purchaseDao.lastCategoryForMerchant(merchant.trim())?.let { id ->
            if (categoryDao.get(id) != null) return id
        }
        val brand = brands.resolve(brandKey, merchant) ?: return null
        val key = brand.category ?: return null
        return categoryDao.getAll().firstOrNull { it.templateKey == key }?.id
    }

    /** The user's category matching a brand's default category (e.g. Netflix → Streaming). */
    suspend fun categoryForBrand(brand: com.jlees.mibudget.icons.Brand): String? {
        val key = brand.category ?: return null
        return categoryDao.getAll().firstOrNull { it.templateKey == key }?.id
    }

    // ---------- Payment methods ----------

    suspend fun paymentMethod(id: String) = paymentMethodDao.get(id)

    /** Saves a method; renaming also updates the name shown on everything already linked to it. */
    suspend fun savePaymentMethod(m: PaymentMethodEntity) = db.withTransaction {
        val old = paymentMethodDao.get(m.id)
        paymentMethodDao.upsert(m)
        if (old != null && old.displayName != m.displayName) {
            paymentMethodDao.renameOnPurchases(m.id, m.displayName)
            paymentMethodDao.renameOnSubscriptions(m.id, m.displayName)
            paymentMethodDao.renameOnIncomes(m.id, m.displayName)
        }
    }

    /**
     * Deletes a method. Linked items keep showing its name as plain text but lose the link. Returns what puts it all
     * back as it was (Undo), or null if there was nothing to delete.
     */
    suspend fun deletePaymentMethod(id: String): (suspend () -> Unit)? = db.withTransaction {
        val m = paymentMethodDao.get(id) ?: return@withTransaction null
        // Capture all linked IDs including rows in Recently Deleted, and undo with targeted column updates.
        val pIds = purchaseDao.idsWithPaymentMethod(id)
        val sIds = subscriptionDao.idsWithPaymentMethod(id)
        val iIds = incomeDao.idsWithPaymentMethod(id)
        paymentMethodDao.unlinkPurchases(id)
        paymentMethodDao.unlinkSubscriptions(id)
        paymentMethodDao.unlinkIncomes(id)
        paymentMethodDao.delete(id)
        suspend {
            db.withTransaction {
                paymentMethodDao.upsert(m)
                pIds.chunked(SQL_CHUNK).forEach { purchaseDao.setPaymentMethodForIds(it, id) }
                sIds.chunked(SQL_CHUNK).forEach { subscriptionDao.setPaymentMethodForIds(it, id) }
                iIds.chunked(SQL_CHUNK).forEach { incomeDao.setPaymentMethodForIds(it, id) }
            }
        }
    }

    suspend fun suggestPaymentMethod(merchant: String): String? =
        if (merchant.isBlank()) null
        else purchaseDao.lastPaymentMethodForMerchant(merchant.trim())?.takeIf { paymentMethodDao.get(it)?.archived == false }

    // ---------- Categories ----------

    suspend fun saveCategory(c: CategoryEntity) = db.withTransaction {
        val tree = CategoryTree(categoryDao.getAll())
        require(!tree.wouldCycle(c.id, c.parentId)) { "A category can't be moved inside itself." }
        categoryDao.upsert(c.copy(updatedAt = System.currentTimeMillis()))
    }

    /**
     * Deletes a category. Its sub-categories, purchases, and subscriptions move up to the
     * deleted category's parent (or become uncategorized at the top level) — nothing is lost. Returns what puts it all
     * back as it was (Undo), or null if there was nothing to delete.
     */
    suspend fun deleteCategory(id: String): (suspend () -> Unit)? = db.withTransaction {
        val cat = categoryDao.get(id) ?: return@withTransaction null
        val kidIds = categoryDao.idsWithParent(id)
        val pIds = purchaseDao.idsWithCategory(id)
        val sIds = subscriptionDao.idsWithCategory(id)
        categoryDao.reparentChildren(id, cat.parentId)
        purchaseDao.reassignCategory(id, cat.parentId)
        subscriptionDao.reassignCategory(id, cat.parentId)
        categoryDao.delete(id)
        suspend {
            db.withTransaction {
                categoryDao.upsert(cat)
                kidIds.chunked(SQL_CHUNK).forEach { categoryDao.setParentForIds(it, id) }
                pIds.chunked(SQL_CHUNK).forEach { purchaseDao.setCategoryForIds(it, id) }
                sIds.chunked(SQL_CHUNK).forEach { subscriptionDao.setCategoryForIds(it, id) }
            }
        }
    }

    /** Adds built-in categories (with their children) that aren't already present. */
    suspend fun addTemplates(keys: Set<String>, parentId: String? = null) = db.withTransaction {
        val existing = categoryDao.getAll().mapNotNull { it.templateKey }.toSet()
        val wanted = DefaultCategories.templates.filter { it.key in keys && it.key !in existing }
        val childOnly = DefaultCategories.templates.flatMap { it.children }
            .filter { it.key in keys && it.key !in existing && wanted.none { w -> w.children.contains(it) } }
        val entities = DefaultCategories.toEntities(wanted.map { t ->
            t.copy(children = t.children.filter { it.key !in existing })
        }, parentId) + DefaultCategories.toEntities(childOnly, parentId)
        categoryDao.upsertAll(entities)
    }

    suspend fun seedDefaults() = db.withTransaction {
        if (categoryDao.getAll().isEmpty()) {
            categoryDao.upsertAll(DefaultCategories.toEntities(DefaultCategories.templates))
        }
    }

    // ---------- Subscriptions ----------

    suspend fun subscription(id: String) = subscriptionDao.get(id)

    /** Active (non-trashed) subscription by [id], or null if missing or in Recently Deleted. */
    suspend fun activeSubscription(id: String) = subscriptionDao.getActive(id)

    suspend fun allSubscriptions() = subscriptionDao.getAll()

    suspend fun allPurchases() = purchaseDao.getAll()

    suspend fun allCategories() = categoryDao.getAll()

    /** Moves it to Recently Deleted; its history periods stay with it until it's purged. */
    suspend fun deleteSubscription(s: SubscriptionEntity) = subscriptionDao.trash(s.id, System.currentTimeMillis())

    /** All history periods (every subscription) — for the calendar. */
    val subscriptionPeriods: Flow<List<SubscriptionPeriodEntity>> = periodDao.observeAll()

    suspend fun periodsFor(subscriptionId: String) = periodDao.getFor(subscriptionId)

    /** Only one auto-log pass at a time (start-up, the daily worker and a save can all ask at once). */
    private val autoLogGate = kotlinx.coroutines.sync.Mutex()

    /**
     * For every live subscription with auto-log on, creates a purchase for each billing date
     * that has passed and moves nextDueDate forward. Safe to call repeatedly (idempotent per date).
     * Returns the number of purchases created.
     */
    suspend fun processDueSubscriptions(today: LocalDate = LocalDate.now()): Int =
        autoLogGate.withLock {
            processDue(today, logEnabled = true)
        }

    /**
     * Saves a subscription, its price-history periods and (with [syncHistory]) the matching changes to
     * its logged payments in ONE transaction. The payment changes are planned inside it, from what's
     * stored right now — not from a plan made before a confirmation dialog, which could be stale (e.g.
     * the daily job logged a payment meanwhile) and double it.
     */
    suspend fun saveSubscriptionWithHistory(
        sub: SubscriptionEntity,
        periods: List<SubscriptionPeriodEntity>,
        syncHistory: Boolean,
    ) = autoLogGate.withLock {
        db.withTransaction {
            subscriptionDao.upsert(sub.copy(updatedAt = System.currentTimeMillis()))
            periodDao.deleteFor(sub.id)
            if (periods.isNotEmpty()) periodDao.upsertAll(periods.map { it.copy(subscriptionId = sub.id) })
            if (syncHistory) {
                val plan = planHistorySync(sub, periods, logEnabled = true)
                if (plan.toRemove.isNotEmpty()) purchaseDao.deleteMany(plan.toRemove)
                if (plan.toUpdate.isNotEmpty() || plan.toAdd.isNotEmpty()) purchaseDao.upsertAll(plan.toUpdate + plan.toAdd)
            }
        }
    }

    private suspend fun processDue(today: LocalDate, logEnabled: Boolean): Int = db.withTransaction {
        var created = 0
        for (sub in subscriptionDao.getAll()) {
            if (sub.status != SubscriptionStatus.ACTIVE && sub.status != SubscriptionStatus.TRIAL) continue
            // Nothing is charged during a free trial: billing starts when it ends (and an open-ended
            // trial isn't charged at all). A trial that has ended stays marked as a trial until you
            // confirm it on the Subscriptions page, so it gets flagged instead of silently converting.
            val start = Renewals.paidFrom(sub, today) ?: continue
            var due = if (sub.nextDueDate.isBefore(start)) start else sub.nextDueDate
            var guard = 0
            while (!due.isAfter(today) && guard++ < 400) {
                val isTrialCharge = Renewals.isFreeTrialDate(sub, due, today)
                if (logEnabled && sub.autoLog && !isTrialCharge && purchaseDao.countForSubscription(sub.id, due) == 0) {
                    // A next-payment date set by hand (off the usual rhythm) is marked, so a later
                    // history sync knows it's a real payment and doesn't offer to remove it.
                    val onRhythm = sub.cycle.nextOnOrAfter(start, due) == due
                    purchaseDao.upsert(
                        PurchaseEntity(
                            merchant = sub.name,
                            amountCents = sub.amountCents,
                            date = due,
                            categoryId = sub.categoryId,
                            paymentMethod = sub.paymentMethod,
                            paymentMethodId = sub.paymentMethodId,
                            brandKey = sub.brandKey,
                            source = PurchaseSource.SUBSCRIPTION,
                            subscriptionId = sub.id,
                            note = if (onRhythm) AUTO_NOTE else HAND_SET_NOTE,
                        )
                    )
                    created++
                }
                due = Renewals.nextAfterDue(start, sub.cycle, due)
            }
            if (due != sub.nextDueDate) {
                subscriptionDao.upsert(sub.copy(nextDueDate = due, updatedAt = System.currentTimeMillis()))
            }
        }
        created
    }

    /**
     * Works out how a subscription's logged payment history should change to match [sub]:
     * - backfill a purchase for every past billing date since the start date (when auto-log is on),
     * - remove auto-logged payments on dates that are no longer billing dates (start date / cycle changed),
     * - update name, price, category, payment method and icon on the payments that stay.
     * Only auto-logged payments (source = SUBSCRIPTION) are changed; manual ones are left alone.
     * Nothing is written here, so the UI can ask first; [saveSubscriptionWithHistory] works it out again and writes it.
     */
    suspend fun planHistorySync(
        sub: SubscriptionEntity,
        periods: List<SubscriptionPeriodEntity>,
        logEnabled: Boolean,
    ): HistorySync {
        val today = LocalDate.now()
        val linked = purchaseDao.getForSubscription(sub.id)
        val auto = linked.filter { it.source == PurchaseSource.SUBSCRIPTION }
        // What each billing date should cost, across the current period and all history periods.
        val priceByDate = Renewals.paidDates(sub, periods, today)
        // Dates are only reconciled when we know where the current period ends (live, or an end date is set).
        val reconcileDates = sub.autoLog && logEnabled && (sub.isLive || sub.endDate != null)
        // Payments logged on a hand-set date stand in for the regular billing date of their cycle.
        val handSet = auto.filter { it.note == HAND_SET_NOTE }
        val expected = if (reconcileDates) {
            val dates = priceByDate.keys.sorted()
            dates.filterIndexed { i, d ->
                val nextD = dates.getOrNull(i + 1)
                handSet.none { h -> !h.date.isBefore(d) && (nextD == null || h.date.isBefore(nextD)) && h.date != d }
            }.toSet()
        } else null
        val toRemove = if (expected != null) auto.filter { it.date !in expected && it.note != HAND_SET_NOTE } else emptyList()
        val removeIds = toRemove.map { it.id }.toSet()
        val now = System.currentTimeMillis()
        val toUpdate = auto.filter { it.id !in removeIds }.mapNotNull { p ->
            val updated = p.copy(
                merchant = sub.name, amountCents = priceByDate[p.date] ?: sub.amountCents, categoryId = sub.categoryId,
                paymentMethod = sub.paymentMethod, paymentMethodId = sub.paymentMethodId, brandKey = sub.brandKey,
            ).let { e ->
                if (e.refundedCents == 0L) e else com.jlees.mibudget.domain.Refunds.apply(e, e.refundedCents, e.refundedOn ?: today)
            }
            if (updated != p) updated.copy(updatedAt = now) else null
        }
        val datesTaken = linked.filter { it.id !in removeIds }.map { it.date }.toSet()
        val toAdd = expected.orEmpty().filter { it !in datesTaken }.sorted().map { d ->
            PurchaseEntity(
                merchant = sub.name, amountCents = priceByDate[d] ?: sub.amountCents, date = d, categoryId = sub.categoryId,
                paymentMethod = sub.paymentMethod, paymentMethodId = sub.paymentMethodId, brandKey = sub.brandKey,
                source = PurchaseSource.SUBSCRIPTION,
                subscriptionId = sub.id, note = AUTO_NOTE,
            )
        }
        return HistorySync(toAdd, toUpdate, toRemove)
    }

    // ---------- Income (separate section) ----------

    suspend fun income(id: String) = incomeDao.get(id)

    suspend fun allIncomes() = incomeDao.getAll()

    suspend fun saveIncome(income: IncomeEntity) {
        val clean = com.jlees.mibudget.domain.IncomeMath.sanitized(income)
        incomeDao.upsert(clean.copy(updatedAt = System.currentTimeMillis()))
    }

    /** Deletes an income entry and returns an Undo callback that restores it. */
    suspend fun deleteIncome(id: String): (suspend () -> Unit)? = db.withTransaction {
        val existing = incomeDao.get(id) ?: return@withTransaction null
        incomeDao.delete(id)
        suspend { incomeDao.upsert(existing) }
    }

    // ---------- Borrows & Lends (separate section) ----------

    suspend fun debt(id: String) = debtDao.get(id)

    suspend fun allDebts() = debtDao.getAll()

    suspend fun allDebtSettlements() = debtDao.getAllSettlements()

    suspend fun settlementsForDebt(debtId: String) = debtDao.getSettlementsFor(debtId)

    suspend fun saveDebt(debt: DebtEntity) {
        val clean = com.jlees.mibudget.domain.DebtLedger.sanitized(debt)
        debtDao.upsert(clean.copy(updatedAt = System.currentTimeMillis()))
    }

    /**
     * Records a partial or full clearance on [debtId], subtracting [clearAmountCents] from the remaining amount
     * inside a single transaction. Returns the [com.jlees.mibudget.domain.ClearanceResult] or null if nothing cleared.
     */
    suspend fun clearDebtAmount(
        debtId: String,
        clearAmountCents: Long,
        date: LocalDate = LocalDate.now(),
        note: String = "",
    ): com.jlees.mibudget.domain.ClearanceResult? = db.withTransaction {
        val current = debtDao.get(debtId) ?: return@withTransaction null
        val res = com.jlees.mibudget.domain.DebtLedger.applyClearance(current, clearAmountCents, date, note)
            ?: return@withTransaction null
        debtDao.upsertSettlement(res.settlement)
        debtDao.upsert(res.updatedDebt)
        res
    }

    /**
     * Applies a lump-sum payment across all open entries for ([personKey], [direction]) oldest-first (FIFO)
     * in a single transaction. Returns the [com.jlees.mibudget.domain.FifoClearancePlan] and an Undo callback.
     */
    suspend fun clearPersonFifo(
        personKey: String,
        direction: DebtDirection,
        paymentCents: Long,
        date: LocalDate = LocalDate.now(),
        note: String = "",
    ): Pair<com.jlees.mibudget.domain.FifoClearancePlan, suspend () -> Unit>? = db.withTransaction {
        val entries = debtDao.getAll().filter {
            com.jlees.mibudget.domain.DebtLedger.personKey(it.personName) == personKey && it.direction == direction
        }
        val plan = com.jlees.mibudget.domain.DebtLedger.allocateFifoClearance(entries, paymentCents, date, note)
        if (plan.applied.isEmpty()) return@withTransaction null
        val createdSettlementIds = plan.applied.map { it.settlement.id }
        val affectedDebtIds = plan.applied.map { it.updatedDebt.id }.distinct()
        debtDao.upsertSettlements(plan.applied.map { it.settlement })
        debtDao.upsertAll(plan.applied.map { it.updatedDebt })
        val undo: suspend () -> Unit = {
            db.withTransaction {
                createdSettlementIds.forEach { debtDao.deleteSettlement(it) }
                affectedDebtIds.forEach { id ->
                    val d = debtDao.get(id) ?: return@forEach
                    val remSettlements = debtDao.getSettlementsFor(id)
                    debtDao.upsert(com.jlees.mibudget.domain.DebtLedger.recalculateSettled(d, remSettlements))
                }
            }
        }
        plan to undo
    }

    /**
     * Removes a clearance record (e.g. Undo or deleting a mistaken settlement) and recalculates the debt's
     * `settledCents` authoritatively from remaining settlements so the remaining amount stays exact.
     */
    suspend fun undoDebtClearance(settlementId: String): Boolean = db.withTransaction {
        val s = debtDao.getSettlement(settlementId) ?: return@withTransaction false
        debtDao.deleteSettlement(settlementId)
        val debt = debtDao.get(s.debtId) ?: return@withTransaction true
        val remainingSettlements = debtDao.getSettlementsFor(debt.id)
        val recalculated = com.jlees.mibudget.domain.DebtLedger.recalculateSettled(debt, remainingSettlements)
        debtDao.upsert(recalculated)
        true
    }

    /** Deletes a Borrow/Lend entry and all its clearance history atomically, returning an Undo callback. */
    suspend fun deleteDebt(id: String): (suspend () -> Unit)? = db.withTransaction {
        val existing = debtDao.get(id) ?: return@withTransaction null
        val settlements = debtDao.getSettlementsFor(id)
        debtDao.deleteSettlementsFor(id)
        debtDao.delete(id)
        suspend {
            db.withTransaction {
                debtDao.upsert(existing)
                if (settlements.isNotEmpty()) debtDao.upsertSettlements(settlements)
            }
        }
    }

    /** Registers a person under [direction] so they appear in the Borrows list even before their first entry. */
    suspend fun addDebtPerson(personName: String, direction: DebtDirection): String? {
        val clean = personName.trim()
        val key = com.jlees.mibudget.domain.DebtLedger.personKey(clean)
        if (key.isEmpty()) return null
        val id = com.jlees.mibudget.domain.DebtLedger.interestId(clean, direction)
        val existing = debtDao.getInterest(id)
        if (existing == null) {
            debtDao.upsertInterest(
                DebtPersonInterestEntity(
                    id = id,
                    personKey = key,
                    personName = clean,
                    direction = direction,
                    interestType = DebtInterestType.NONE,
                    interestValue = 0L,
                    startDate = LocalDate.now(),
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
        return id
    }

    /** Deletes a person and ALL their entries, clearances, and interest settings in [direction], returning an Undo callback. */
    suspend fun deleteDebtPerson(personKey: String, direction: DebtDirection): (suspend () -> Unit)? = db.withTransaction {
        val id = "$personKey|${direction.name}"
        val existingRule = debtDao.getInterest(id)
        val matchingDebts = debtDao.getAll().filter {
            com.jlees.mibudget.domain.DebtLedger.personKey(it.personName) == personKey && it.direction == direction
        }
        if (existingRule == null && matchingDebts.isEmpty()) return@withTransaction null
        val matchingSettlements = matchingDebts.flatMap { debtDao.getSettlementsFor(it.id) }
        matchingDebts.forEach {
            debtDao.deleteSettlementsFor(it.id)
            debtDao.delete(it.id)
        }
        debtDao.deleteInterest(id)
        suspend {
            db.withTransaction {
                if (existingRule != null) debtDao.upsertInterest(existingRule)
                if (matchingDebts.isNotEmpty()) debtDao.upsertAll(matchingDebts)
                if (matchingSettlements.isNotEmpty()) debtDao.upsertSettlements(matchingSettlements)
            }
        }
    }

    /** Saves or removes a monthly interest rule for a person in [direction] (keeps person record intact). */
    suspend fun saveDebtPersonInterest(
        personName: String,
        direction: DebtDirection,
        type: DebtInterestType,
        value: Long,
        startDate: LocalDate,
    ) {
        val key = com.jlees.mibudget.domain.DebtLedger.personKey(personName)
        if (key.isEmpty()) return
        val id = com.jlees.mibudget.domain.DebtLedger.interestId(personName, direction)
        val effectiveType = if (value <= 0L) DebtInterestType.NONE else type
        debtDao.upsertInterest(
            DebtPersonInterestEntity(
                id = id,
                personKey = key,
                personName = personName.trim(),
                direction = direction,
                interestType = effectiveType,
                interestValue = if (effectiveType == DebtInterestType.NONE) 0L else value.coerceAtLeast(0L),
                startDate = startDate,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    /**
     * Records an interest payment for a person (attached to [anchorDebtId]) that deducts [amountCents]
     * from their running balance without modifying principal cleared. Returns the created settlement or null.
     */
    suspend fun recordDebtInterestPayment(
        anchorDebtId: String,
        amountCents: Long,
        date: LocalDate = LocalDate.now(),
        note: String = "",
    ): DebtSettlementEntity? = db.withTransaction {
        if (amountCents <= 0L) return@withTransaction null
        debtDao.get(anchorDebtId) ?: return@withTransaction null
        val s = DebtSettlementEntity(
            debtId = anchorDebtId,
            amountCents = amountCents,
            date = date,
            note = note.trim().ifEmpty { "Interest payment" },
            isInterest = true,
        )
        debtDao.upsertSettlement(s)
        s
    }

    suspend fun allDebtInterests() = debtDao.getAllInterests()

    // ---------- Loans (separate section) ----------

    suspend fun loan(id: String) = loanDao.get(id)

    suspend fun allLoans() = loanDao.getAll()

    suspend fun saveLoan(loan: LoanEntity) {
        val clean = com.jlees.mibudget.domain.LoanMath.sanitized(loan)
        loanDao.upsert(clean.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun stepLoanMonthsCleared(id: String, delta: Int): LoanEntity? = db.withTransaction {
        val existing = loanDao.get(id) ?: return@withTransaction null
        val next = (existing.monthsCleared + delta).coerceIn(0, existing.totalTermMonths)
        val updated = existing.copy(monthsCleared = next, updatedAt = System.currentTimeMillis())
        loanDao.upsert(updated)
        updated
    }

    suspend fun deleteLoan(id: String): (suspend () -> Unit)? = db.withTransaction {
        val existing = loanDao.get(id) ?: return@withTransaction null
        loanDao.delete(id)
        suspend { loanDao.upsert(existing) }
    }

    // ---------- Maintenance ----------

    /**
     * "Keep It" on an ended free trial: it's a normal paid subscription now. The trial's end date is
     * kept, so history still knows the trial months were free.
     */
    suspend fun keepAfterTrial(id: String) {
        val s = subscriptionDao.get(id) ?: return
        if (s.status != SubscriptionStatus.TRIAL) return
        subscriptionDao.upsert(s.copy(status = SubscriptionStatus.ACTIVE, updatedAt = System.currentTimeMillis()))
    }

    /** Deletes a receipt photo once nothing refers to it any more (e.g. after deleting its purchase). */
    suspend fun deleteReceiptIfUnused(name: String?) {
        if (name == null) return
        // Two quick EXISTS lookups, not loading every purchase and subscription per photo.
        if (!purchaseDao.usesReceipt(name) && !subscriptionDao.usesReceipt(name)) receipts.delete(name)
    }

    /** Deletes one custom icon photo if nothing in the DB or [keepKeys] still references it. */
    suspend fun deleteIconIfUnused(iconKey: String?, keepKeys: Set<String> = emptySet()) {
        val file = (com.jlees.mibudget.icons.IconRef.parse(iconKey) as? com.jlees.mibudget.icons.IconRef.Image)?.file ?: return
        fun image(key: String?) = (com.jlees.mibudget.icons.IconRef.parse(key) as? com.jlees.mibudget.icons.IconRef.Image)?.file
        val inUse = keepKeys.any { image(it) == file } ||
            purchaseDao.imageIconKeys().any { image(it) == file } ||
            subscriptionDao.imageIconKeys().any { image(it) == file } ||
            paymentMethodDao.getAll().any { image(it.icon) == file } ||
            categoryDao.getAll().any { image(it.icon) == file }
        if (!inUse) paymentIcons.delete(file)
    }

    /**
     * Deletes custom icon pictures nothing uses any more (replaced or deleted items, payment methods). [keepKeys] = icon
     * keys still in use elsewhere (unfinished adds).
     */
    suspend fun cleanupIcons(keepKeys: Set<String> = emptySet(), before: Long = Long.MAX_VALUE) {
        fun image(key: String?) = (com.jlees.mibudget.icons.IconRef.parse(key) as? com.jlees.mibudget.icons.IconRef.Image)?.file
        val referenced = (purchaseDao.imageIconKeys().mapNotNull { image(it) } +
            subscriptionDao.imageIconKeys().mapNotNull { image(it) } +
            paymentMethodDao.getAll().mapNotNull { image(it.icon) } +
            categoryDao.getAll().mapNotNull { image(it.icon) } +
            keepKeys.mapNotNull { image(it) }).toSet()
        paymentIcons.cleanupOrphans(referenced, before)
    }

    /** [keep] = photos still in use elsewhere (e.g. an unfinished add you can resume). */
    suspend fun cleanupReceipts(keep: Set<String> = emptySet(), before: Long = Long.MAX_VALUE) {
        val referenced = (purchaseDao.receiptFiles() + subscriptionDao.receiptFiles()).toSet() + keep
        receipts.cleanupOrphans(referenced, before)
    }

    suspend fun eraseEverything() = db.withTransaction {
        purchaseDao.deleteAll()
        subscriptionDao.deleteAll()
        categoryDao.deleteAll()
        paymentMethodDao.deleteAll()
        periodDao.deleteAll()
        incomeDao.deleteAll()
        debtDao.deleteAllSettlements()
        debtDao.deleteAllInterests()
        debtDao.deleteAll()
        loanDao.deleteAll()
    }.also {
        receipts.cleanupOrphans(emptySet())
        paymentIcons.cleanupOrphans(emptySet())
    }

    // Raw access for backup/import.
    internal val database get() = db

    private companion object {
        /** Stay safely below SQLite's 999 bind-variable limit on Android 8–10 (minSdk 26). */
        const val SQL_CHUNK = 500
    }
}
