package com.jlees.mibudget.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder, name COLLATE NOCASE")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder, name COLLATE NOCASE")
    suspend fun getAll(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun get(id: String): CategoryEntity?

    @Upsert
    suspend fun upsert(category: CategoryEntity)

    @Upsert
    suspend fun upsertAll(categories: List<CategoryEntity>)

    @Query("UPDATE categories SET parentId = :newParent WHERE parentId = :oldParent")
    suspend fun reparentChildren(oldParent: String, newParent: String?)

    @Query("SELECT id FROM categories WHERE parentId = :parentId")
    suspend fun idsWithParent(parentId: String): List<String>

    @Query("UPDATE categories SET parentId = :parentId WHERE id IN (:ids)")
    suspend fun setParentForIds(ids: List<String>, parentId: String?)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM categories")
    suspend fun deleteAll()
}

@Dao
interface PurchaseDao {
    @Query("SELECT * FROM purchases WHERE deletedAt IS NULL ORDER BY date DESC, createdAt DESC")
    fun observeAll(): Flow<List<PurchaseEntity>>

    @Query("SELECT * FROM purchases WHERE deletedAt IS NULL ORDER BY date DESC, createdAt DESC")
    suspend fun getAll(): List<PurchaseEntity>

    @Query("SELECT * FROM purchases ORDER BY date DESC, createdAt DESC")
    suspend fun getAllIncludingDeleted(): List<PurchaseEntity>

    @Query("SELECT * FROM purchases WHERE id = :id")
    suspend fun get(id: String): PurchaseEntity?

    @Query("SELECT * FROM purchases WHERE id = :id AND deletedAt IS NULL")
    suspend fun getActive(id: String): PurchaseEntity?

    @Query("SELECT id FROM purchases WHERE categoryId = :categoryId")
    suspend fun idsWithCategory(categoryId: String): List<String>

    @Query("SELECT id FROM purchases WHERE paymentMethodId = :methodId")
    suspend fun idsWithPaymentMethod(methodId: String): List<String>

    @Query("UPDATE purchases SET categoryId = :categoryId WHERE id IN (:ids)")
    suspend fun setCategoryForIds(ids: List<String>, categoryId: String?)

    @Query("UPDATE purchases SET paymentMethodId = :methodId WHERE id IN (:ids)")
    suspend fun setPaymentMethodForIds(ids: List<String>, methodId: String?)

    @Query("DELETE FROM purchases WHERE id = :id AND deletedAt IS NOT NULL")
    suspend fun deleteIfTrashed(id: String): Int

    @Query("DELETE FROM purchases WHERE id IN (:ids) AND deletedAt IS NOT NULL")
    suspend fun deleteManyIfTrashed(ids: List<String>): Int

    @Upsert
    suspend fun upsert(purchase: PurchaseEntity)

    @Upsert
    suspend fun upsertAll(purchases: List<PurchaseEntity>)

    @Delete
    suspend fun delete(purchase: PurchaseEntity)

    @Query("UPDATE purchases SET categoryId = :newCategory WHERE categoryId = :oldCategory")
    suspend fun reassignCategory(oldCategory: String, newCategory: String?)

    @Query("UPDATE purchases SET categoryId = :categoryId, updatedAt = :now WHERE id IN (:ids)")
    suspend fun setCategory(ids: List<String>, categoryId: String?, now: Long)

    @Query("SELECT * FROM purchases WHERE subscriptionId = :subscriptionId AND deletedAt IS NULL ORDER BY date")
    suspend fun getForSubscription(subscriptionId: String): List<PurchaseEntity>

    @Delete
    suspend fun deleteMany(purchases: List<PurchaseEntity>)

    @Query("SELECT COUNT(*) FROM purchases WHERE subscriptionId = :subscriptionId AND date = :date AND deletedAt IS NULL")
    suspend fun countForSubscription(subscriptionId: String, date: LocalDate): Int

    @Query("SELECT EXISTS(SELECT 1 FROM purchases WHERE receiptFile = :name)")
    suspend fun usesReceipt(name: String): Boolean

    @Query("SELECT receiptFile FROM purchases WHERE receiptFile IS NOT NULL")
    suspend fun receiptFiles(): List<String>

    @Query("SELECT brandKey FROM purchases WHERE brandKey LIKE 'image:%'")
    suspend fun imageIconKeys(): List<String>

    /** Most recent category used for this merchant — powers "smart" category suggestions. */
    @Query(
        "SELECT categoryId FROM purchases WHERE merchant = :merchant COLLATE NOCASE AND deletedAt IS NULL " +
            "AND categoryId IS NOT NULL ORDER BY date DESC LIMIT 1"
    )
    suspend fun lastCategoryForMerchant(merchant: String): String?

    /** Payment method you used last time at this merchant — pre-selected on new purchases. */
    @Query(
        "SELECT paymentMethodId FROM purchases WHERE merchant = :merchant COLLATE NOCASE AND deletedAt IS NULL " +
            "AND paymentMethodId IS NOT NULL ORDER BY date DESC LIMIT 1"
    )
    suspend fun lastPaymentMethodForMerchant(merchant: String): String?

    @Query("SELECT DISTINCT merchant FROM purchases WHERE deletedAt IS NULL ORDER BY merchant COLLATE NOCASE")
    fun observeMerchants(): Flow<List<String>>

    @Query("DELETE FROM purchases")
    suspend fun deleteAll()

    // Recently Deleted: rows stay (receipts and icons still count as used) until purged.
    @Query("SELECT * FROM purchases WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<PurchaseEntity>>

    @Query("UPDATE purchases SET deletedAt = :now WHERE id IN (:ids)")
    suspend fun trash(ids: List<String>, now: Long)

    @Query("UPDATE purchases SET deletedAt = NULL WHERE id IN (:ids)")
    suspend fun untrash(ids: List<String>)

    @Query("SELECT * FROM purchases WHERE deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun trashedBefore(before: Long): List<PurchaseEntity>
}

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions WHERE deletedAt IS NULL ORDER BY nextDueDate, name COLLATE NOCASE")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions WHERE deletedAt IS NULL ORDER BY nextDueDate, name COLLATE NOCASE")
    suspend fun getAll(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions ORDER BY nextDueDate, name COLLATE NOCASE")
    suspend fun getAllIncludingDeleted(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions WHERE id = :id")
    suspend fun get(id: String): SubscriptionEntity?

    @Query("SELECT * FROM subscriptions WHERE id = :id AND deletedAt IS NULL")
    suspend fun getActive(id: String): SubscriptionEntity?

    @Query("SELECT id FROM subscriptions WHERE categoryId = :categoryId")
    suspend fun idsWithCategory(categoryId: String): List<String>

    @Query("SELECT id FROM subscriptions WHERE paymentMethodId = :methodId")
    suspend fun idsWithPaymentMethod(methodId: String): List<String>

    @Query("UPDATE subscriptions SET categoryId = :categoryId WHERE id IN (:ids)")
    suspend fun setCategoryForIds(ids: List<String>, categoryId: String?)

    @Query("UPDATE subscriptions SET paymentMethodId = :methodId WHERE id IN (:ids)")
    suspend fun setPaymentMethodForIds(ids: List<String>, methodId: String?)

    @Query("DELETE FROM subscriptions WHERE id = :id AND deletedAt IS NOT NULL")
    suspend fun deleteIfTrashed(id: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM subscriptions WHERE receiptFile = :name)")
    suspend fun usesReceipt(name: String): Boolean

    @Query("SELECT receiptFile FROM subscriptions WHERE receiptFile IS NOT NULL")
    suspend fun receiptFiles(): List<String>

    @Query("SELECT brandKey FROM subscriptions WHERE brandKey LIKE 'image:%'")
    suspend fun imageIconKeys(): List<String>

    @Upsert
    suspend fun upsert(subscription: SubscriptionEntity)

    @Upsert
    suspend fun upsertAll(subscriptions: List<SubscriptionEntity>)

    @Delete
    suspend fun delete(subscription: SubscriptionEntity)

    @Query("UPDATE subscriptions SET categoryId = :newCategory WHERE categoryId = :oldCategory")
    suspend fun reassignCategory(oldCategory: String, newCategory: String?)

    @Query("DELETE FROM subscriptions")
    suspend fun deleteAll()


    @Query("SELECT * FROM subscriptions WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<SubscriptionEntity>>

    @Query("UPDATE subscriptions SET deletedAt = :now WHERE id = :id")
    suspend fun trash(id: String, now: Long)

    @Query("UPDATE subscriptions SET deletedAt = NULL WHERE id IN (:ids)")
    suspend fun untrash(ids: List<String>)

    @Query("SELECT * FROM subscriptions WHERE deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun trashedBefore(before: Long): List<SubscriptionEntity>
}

@Dao
interface PaymentMethodDao {
    @Query("SELECT * FROM payment_methods ORDER BY archived, sortOrder, name COLLATE NOCASE")
    fun observeAll(): Flow<List<PaymentMethodEntity>>

    @Query("SELECT * FROM payment_methods ORDER BY archived, sortOrder, name COLLATE NOCASE")
    suspend fun getAll(): List<PaymentMethodEntity>

    @Query("SELECT * FROM payment_methods WHERE id = :id")
    suspend fun get(id: String): PaymentMethodEntity?

    @Upsert
    suspend fun upsert(method: PaymentMethodEntity)

    @Upsert
    suspend fun upsertAll(methods: List<PaymentMethodEntity>)

    @Query("DELETE FROM payment_methods WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE purchases SET paymentMethodId = NULL WHERE paymentMethodId = :id")
    suspend fun unlinkPurchases(id: String)

    @Query("UPDATE subscriptions SET paymentMethodId = NULL WHERE paymentMethodId = :id")
    suspend fun unlinkSubscriptions(id: String)

    /** Keep the name snapshot on linked items in sync after a rename. */
    @Query("UPDATE purchases SET paymentMethod = :name WHERE paymentMethodId = :id")
    suspend fun renameOnPurchases(id: String, name: String)

    @Query("UPDATE subscriptions SET paymentMethod = :name WHERE paymentMethodId = :id")
    suspend fun renameOnSubscriptions(id: String, name: String)

    @Query("UPDATE incomes SET paymentMethodId = NULL WHERE paymentMethodId = :id")
    suspend fun unlinkIncomes(id: String)

    @Query("UPDATE incomes SET paymentMethod = :name WHERE paymentMethodId = :id")
    suspend fun renameOnIncomes(id: String, name: String)

    @Query("DELETE FROM payment_methods")
    suspend fun deleteAll()
}

@Dao
interface SubscriptionPeriodDao {
    @Query("SELECT * FROM subscription_periods ORDER BY startDate")
    fun observeAll(): Flow<List<SubscriptionPeriodEntity>>

    @Query("SELECT * FROM subscription_periods ORDER BY startDate")
    suspend fun getAll(): List<SubscriptionPeriodEntity>

    @Query("SELECT * FROM subscription_periods WHERE subscriptionId = :subscriptionId ORDER BY startDate")
    suspend fun getFor(subscriptionId: String): List<SubscriptionPeriodEntity>

    @Upsert
    suspend fun upsertAll(periods: List<SubscriptionPeriodEntity>)

    @Query("DELETE FROM subscription_periods WHERE subscriptionId = :subscriptionId")
    suspend fun deleteFor(subscriptionId: String)

    @Query("DELETE FROM subscription_periods")
    suspend fun deleteAll()
}

@Dao
interface IncomeDao {
    @Query("SELECT * FROM incomes ORDER BY date DESC, createdAt DESC")
    fun observeAll(): Flow<List<IncomeEntity>>

    @Query("SELECT * FROM incomes ORDER BY date DESC, createdAt DESC")
    suspend fun getAll(): List<IncomeEntity>

    @Query("SELECT * FROM incomes WHERE id = :id")
    suspend fun get(id: String): IncomeEntity?

    @Query("SELECT DISTINCT title FROM incomes ORDER BY title COLLATE NOCASE")
    fun observeTitles(): Flow<List<String>>

    @Query("SELECT id FROM incomes WHERE paymentMethodId = :methodId")
    suspend fun idsWithPaymentMethod(methodId: String): List<String>

    @Query("UPDATE incomes SET paymentMethodId = :methodId WHERE id IN (:ids)")
    suspend fun setPaymentMethodForIds(ids: List<String>, methodId: String?)

    @Upsert
    suspend fun upsert(income: IncomeEntity)

    @Upsert
    suspend fun upsertAll(incomes: List<IncomeEntity>)

    @Query("DELETE FROM incomes WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM incomes")
    suspend fun deleteAll()
}

@Dao
interface DebtDao {
    @Query("SELECT * FROM debts ORDER BY CASE WHEN settledCents >= amountCents THEN 1 ELSE 0 END, date DESC, createdAt DESC")
    fun observeAll(): Flow<List<DebtEntity>>

    @Query("SELECT * FROM debts ORDER BY date DESC, createdAt DESC")
    suspend fun getAll(): List<DebtEntity>

    @Query("SELECT * FROM debts WHERE id = :id")
    suspend fun get(id: String): DebtEntity?

    @Query("SELECT DISTINCT personName FROM debts ORDER BY personName COLLATE NOCASE")
    fun observePeople(): Flow<List<String>>

    @Upsert
    suspend fun upsert(debt: DebtEntity)

    @Upsert
    suspend fun upsertAll(debts: List<DebtEntity>)

    @Query("DELETE FROM debts WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM debts")
    suspend fun deleteAll()

    // ---- Settlement / clearance history ----

    @Query("SELECT * FROM debt_settlements ORDER BY date DESC, createdAt DESC")
    fun observeAllSettlements(): Flow<List<DebtSettlementEntity>>

    @Query("SELECT * FROM debt_settlements ORDER BY date DESC, createdAt DESC")
    suspend fun getAllSettlements(): List<DebtSettlementEntity>

    @Query("SELECT * FROM debt_settlements WHERE debtId = :debtId ORDER BY date DESC, createdAt DESC")
    suspend fun getSettlementsFor(debtId: String): List<DebtSettlementEntity>

    @Query("SELECT * FROM debt_settlements WHERE id = :id")
    suspend fun getSettlement(id: String): DebtSettlementEntity?

    @Upsert
    suspend fun upsertSettlement(settlement: DebtSettlementEntity)

    @Upsert
    suspend fun upsertSettlements(settlements: List<DebtSettlementEntity>)

    @Query("DELETE FROM debt_settlements WHERE id = :id")
    suspend fun deleteSettlement(id: String)

    @Query("DELETE FROM debt_settlements WHERE debtId = :debtId")
    suspend fun deleteSettlementsFor(debtId: String)

    @Query("DELETE FROM debt_settlements")
    suspend fun deleteAllSettlements()

    // ---- Per-person monthly interest rules ----

    @Query("SELECT * FROM debt_person_interest")
    fun observeAllInterests(): Flow<List<DebtPersonInterestEntity>>

    @Query("SELECT * FROM debt_person_interest")
    suspend fun getAllInterests(): List<DebtPersonInterestEntity>

    @Query("SELECT * FROM debt_person_interest WHERE id = :id")
    suspend fun getInterest(id: String): DebtPersonInterestEntity?

    @Upsert
    suspend fun upsertInterest(interest: DebtPersonInterestEntity)

    @Upsert
    suspend fun upsertInterests(interests: List<DebtPersonInterestEntity>)

    @Query("DELETE FROM debt_person_interest WHERE id = :id")
    suspend fun deleteInterest(id: String)

    @Query("DELETE FROM debt_person_interest")
    suspend fun deleteAllInterests()
}

@Dao
interface LoanDao {
    @Query("SELECT * FROM loans ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loans ORDER BY createdAt DESC")
    suspend fun getAll(): List<LoanEntity>

    @Query("SELECT * FROM loans WHERE id = :id")
    suspend fun get(id: String): LoanEntity?

    @Upsert
    suspend fun upsert(loan: LoanEntity)

    @Upsert
    suspend fun upsertAll(loans: List<LoanEntity>)

    @Query("DELETE FROM loans WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM loans")
    suspend fun deleteAll()
}
