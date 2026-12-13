package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.ContributionEntity
import com.example.data.model.ContributionRateEntity
import com.example.data.model.LoanEntity
import com.example.data.model.LoanRepaymentEntity
import com.example.data.model.MemberEntity
import com.example.data.model.TransactionEntity
import com.example.data.model.TreasuryEntity

@Database(
    entities = [
        MemberEntity::class,
        ContributionEntity::class,
        LoanEntity::class,
        LoanRepaymentEntity::class,
        TransactionEntity::class,
        TreasuryEntity::class,
        ContributionRateEntity::class
    ],
    version = AppDatabase.CURRENT_VERSION,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun memberDao(): MemberDao
    abstract fun contributionDao(): ContributionDao
    abstract fun loanDao(): LoanDao
    abstract fun loanRepaymentDao(): LoanRepaymentDao
    abstract fun transactionDao(): TransactionDao
    abstract fun treasuryDao(): TreasuryDao
    abstract fun contributionRateDao(): ContributionRateDao

    companion object {
        const val CURRENT_VERSION = 6

        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `contribution_rates` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`effectiveFromMonth` TEXT NOT NULL, " +
                    "`amount` INTEGER NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("ALTER TABLE `members` ADD COLUMN `exitDate` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `contributions` ADD COLUMN `isSettled` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `loan_repayments` ADD COLUMN `forYearMonth` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "UPDATE `loan_repayments` SET `forYearMonth` = COALESCE(strftime('%Y-%m', `repaymentDate` / 1000, 'unixepoch', 'localtime'), '') WHERE `forYearMonth` = ''"
                )
                db.execSQL("ALTER TABLE `members` ADD COLUMN `dueFromMonth` TEXT DEFAULT NULL")
                db.execSQL(
                    "UPDATE `members` SET `dueFromMonth` = strftime('%Y-%m', `joiningDate` / 1000, 'unixepoch', 'localtime', 'start of month', '+1 month') WHERE `dueFromMonth` IS NULL"
                )
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `linkedContributionIds` TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `loans` ADD COLUMN `isSettledOnExit` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE `loans` SET `isSettledOnExit` = 1
                    WHERE `remarks` IN ('Settled against contributions on member exit', 'Shortfall settled on member exit')
                       OR `id` IN (SELECT `referenceId` FROM `transactions` WHERE `type` = 'LOAN_SETTLED' AND `referenceId` IS NOT NULL)
                       OR `id` IN (SELECT `loanId` FROM `loan_repayments` WHERE `remarks` LIKE '%member exit%')
                    """.trimIndent()
                )
                val nowMillis = System.currentTimeMillis()
                db.execSQL(
                    """
                    INSERT INTO `contribution_rates` (`effectiveFromMonth`, `amount`, `createdAt`)
                    SELECT '0000-01', `monthlyContribution`, ?
                    FROM `members`
                    WHERE `monthlyContribution` > 0
                      AND NOT EXISTS (SELECT 1 FROM `contribution_rates`)
                    GROUP BY `monthlyContribution`
                    ORDER BY COUNT(*) DESC, SUM(CASE WHEN `isActive` = 1 THEN 1 ELSE 0 END) DESC, `monthlyContribution` DESC
                    LIMIT 1
                    """.trimIndent(),
                    arrayOf<Any>(nowMillis)
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `loans` ADD COLUMN `documentScanUri` TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `createdByEmail` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `updatedByEmail` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `updatedAtMillis` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `loans` ADD COLUMN `committeeApprovalStatus` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `loans` ADD COLUMN `approvedByCommittee` TEXT DEFAULT NULL")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "amanah_circle.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6
                    )
                    .build()
                INSTANCE = instance
                instance
            }
        }

        @androidx.annotation.VisibleForTesting
        internal fun resetInstanceForTesting() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }
    }
}
