package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.Bill
import com.example.data.model.Subscription
import com.example.data.model.SubscriptionPayment
import com.example.data.model.BillPayment
import com.example.data.model.Expense
import com.example.data.model.DetectedTransaction

@Database(entities = [Bill::class, Subscription::class, SubscriptionPayment::class, BillPayment::class, Expense::class, DetectedTransaction::class], version = 11, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun billDao(): BillDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun subscriptionPaymentDao(): SubscriptionPaymentDao
    abstract fun billPaymentDao(): BillPaymentDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun detectedTransactionDao(): DetectedTransactionDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE bills ADD COLUMN status TEXT NOT NULL DEFAULT 'Active'")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `expenses` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`title` TEXT NOT NULL, " +
                    "`amount` REAL NOT NULL, " +
                    "`date` INTEGER NOT NULL, " +
                    "`monthYear` TEXT NOT NULL, " +
                    "`category` TEXT NOT NULL, " +
                    "`notes` TEXT NOT NULL DEFAULT '')"
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `detected_transactions` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`rawSender` TEXT NOT NULL, " +
                    "`rawMessage` TEXT NOT NULL, " +
                    "`amount` REAL NOT NULL, " +
                    "`currency` TEXT NOT NULL DEFAULT 'USD', " +
                    "`merchantOrPayee` TEXT NOT NULL, " +
                    "`accountOrCard` TEXT NOT NULL DEFAULT '', " +
                    "`timestamp` INTEGER NOT NULL, " +
                    "`transactionType` TEXT NOT NULL DEFAULT 'DEBIT', " +
                    "`matchedType` TEXT NOT NULL DEFAULT 'EXPENSE', " +
                    "`matchedTargetId` INTEGER, " +
                    "`matchedTargetName` TEXT, " +
                    "`confidence` REAL NOT NULL DEFAULT 1.0, " +
                    "`status` TEXT NOT NULL DEFAULT 'PENDING')"
                )
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE detected_transactions ADD COLUMN inferredCategory TEXT NOT NULL DEFAULT 'Other'")
            }
        }

        fun setTestDatabase(testDb: AppDatabase?) {
            INSTANCE = testDb
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "bill_sub_tracker_db"
                )
                .addMigrations(MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
                .fallbackToDestructiveMigration()
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
