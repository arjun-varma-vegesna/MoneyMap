package com.jlees.mibudget.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.LocalDate

class Converters {
    @TypeConverter
    fun dateToLong(date: LocalDate?): Long? = date?.toEpochDay()

    @TypeConverter
    fun longToDate(value: Long?): LocalDate? = value?.let(LocalDate::ofEpochDay)
}

@Database(
    entities = [
        CategoryEntity::class, PurchaseEntity::class, SubscriptionEntity::class, PaymentMethodEntity::class,
        SubscriptionPeriodEntity::class, IncomeEntity::class, DebtEntity::class, DebtSettlementEntity::class,
    ],
    version = 8,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun purchaseDao(): PurchaseDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun paymentMethodDao(): PaymentMethodDao
    abstract fun subscriptionPeriodDao(): SubscriptionPeriodDao
    abstract fun incomeDao(): IncomeDao
    abstract fun debtDao(): DebtDao

    companion object {
        /** Adds dedicated tables for Income (`incomes`) and Borrows/Lends (`debts`, `debt_settlements`). */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `incomes` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `amountCents` INTEGER NOT NULL,
                        `date` INTEGER NOT NULL,
                        `category` TEXT NOT NULL,
                        `frequency` TEXT NOT NULL,
                        `paymentMethod` TEXT NOT NULL,
                        `paymentMethodId` TEXT,
                        `note` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_incomes_date` ON `incomes` (`date`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `debts` (
                        `id` TEXT NOT NULL,
                        `personName` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `amountCents` INTEGER NOT NULL,
                        `settledCents` INTEGER NOT NULL,
                        `reason` TEXT NOT NULL,
                        `customReason` TEXT NOT NULL,
                        `date` INTEGER NOT NULL,
                        `dueDate` INTEGER,
                        `note` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_debts_direction` ON `debts` (`direction`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_debts_personName` ON `debts` (`personName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_debts_date` ON `debts` (`date`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `debt_settlements` (
                        `id` TEXT NOT NULL,
                        `debtId` TEXT NOT NULL,
                        `amountCents` INTEGER NOT NULL,
                        `date` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_debt_settlements_debtId` ON `debt_settlements` (`debtId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_debt_settlements_date` ON `debt_settlements` (`date`)")
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "mi-budget.db")
                // mi. Budget started at version 7; explicit migrations keep existing databases intact.
                .addMigrations(MIGRATION_7_8)
                .build()
    }
}
