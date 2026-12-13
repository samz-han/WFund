package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.remote.CloudAuthState
import com.example.data.remote.FirestoreConstants
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.AdminAuthManager
import com.example.util.SecurityCryptoHelper
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityUpgradeLaunchTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AppDatabase.resetInstanceForTesting()
        context.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.deleteDatabase("amanah_circle.db")
    }

    @After
    fun tearDown() {
        AppDatabase.resetInstanceForTesting()
        context.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.deleteDatabase("amanah_circle.db")
    }

    @Test
    fun existingV3DatabaseAndTurn9PrefsUpgradeAndLaunchCleanly() {
        // Seed existing v3 database (simulating an app upgrade from previous build)
        val now = System.currentTimeMillis()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name("amanah_circle.db")
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fullName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `cnic` TEXT, `joiningDate` INTEGER NOT NULL, `monthlyContribution` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `documentScanUri` TEXT, `remarks` TEXT, `exitDate` INTEGER, `dueFromMonth` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contributions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, `amountDue` INTEGER NOT NULL, `amountPaid` INTEGER NOT NULL, `paymentDate` INTEGER, `paymentMethod` TEXT NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `isSettled` INTEGER NOT NULL DEFAULT 0)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_contributions_memberId_yearMonth` ON `contributions` (`memberId`, `yearMonth`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `loanAmount` INTEGER NOT NULL, `loanDate` INTEGER NOT NULL, `loanReason` TEXT, `monthlyInstallment` INTEGER NOT NULL, `repaymentDurationMonths` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `totalRepaid` INTEGER NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `memberId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `repaymentDate` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `remarks` TEXT, `forYearMonth` TEXT NOT NULL DEFAULT '')")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `memberId` INTEGER, `paymentMethod` TEXT NOT NULL, `description` TEXT NOT NULL, `remarks` TEXT, `referenceId` INTEGER, `linkedContributionIds` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `treasury` (`id` INTEGER NOT NULL, `cashBalance` INTEGER NOT NULL, `bankBalance` INTEGER NOT NULL, `isInitialized` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contribution_rates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `effectiveFromMonth` TEXT NOT NULL, `amount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")

                        db.execSQL("INSERT INTO `members` (`id`, `fullName`, `phoneNumber`, `joiningDate`, `monthlyContribution`, `isActive`, `dueFromMonth`) VALUES (1, 'Existing Member', '03001234567', $now, 2000, 1, '2026-02')")
                        db.execSQL("INSERT INTO `treasury` (`id`, `cashBalance`, `bankBalance`, `isInitialized`) VALUES (1, 50000, 25000, 1)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        helper.writableDatabase.close()

        // Seed Turn 9 credentials with optional Quick PIN lock enabled
        context.getSharedPreferences("amanah_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean(AdminAuthManager.KEY_CREDENTIALS_SET, true)
            .putString(AdminAuthManager.KEY_EMAIL, FirestoreConstants.SUPER_ADMIN_EMAIL)
            .putString(AdminAuthManager.KEY_PASSWORD_HASH, SecurityCryptoHelper.hashPbkdf2("pass1234"))
            .putString(AdminAuthManager.KEY_PIN_HASH, SecurityCryptoHelper.hashPbkdf2("1234"))
            .putString(AdminAuthManager.KEY_RECOVERY_HASH, SecurityCryptoHelper.hashPbkdf2("ABCD1234EFGH"))
            .putBoolean(AdminAuthManager.KEY_QUICK_PIN_ENABLED, true)
            .commit()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("google_sign_in_btn").fetchSemanticsNodes().isNotEmpty()
            }

            // Simulate Google Sign-In returning authorized Super Admin
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[AmanahViewModel::class.java]
                vm.setCloudAuthStateForTesting(
                    CloudAuthState.Authorized(
                        uid = "uid_super_admin",
                        email = FirestoreConstants.SUPER_ADMIN_EMAIL,
                        displayName = "Super Admin",
                        isSuperAdmin = true
                    )
                )
            }

            // Quick PIN gate renders cleanly
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("quick_pin_unlock_screen").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Welfare Fund").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("keypad_1").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_2").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_3").performScrollTo().performClick()
            composeRule.onNodeWithTag("keypad_4").performScrollTo().performClick()

            // Dashboard renders cleanly with migrated balances
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithTag("bottom_nav_bar").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("bottom_nav_bar").assertIsDisplayed()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText("Rs. 75,000").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Rs. 75,000").assertIsDisplayed()
        }
    }

    @Test
    fun emptyV3DatabaseMigratesToV4CleanlyWithoutCrash() {
        val dbName = "empty_v3_migration.db"
        context.deleteDatabase(dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fullName` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `cnic` TEXT, `joiningDate` INTEGER NOT NULL, `monthlyContribution` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `documentScanUri` TEXT, `remarks` TEXT, `exitDate` INTEGER, `dueFromMonth` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contributions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, `amountDue` INTEGER NOT NULL, `amountPaid` INTEGER NOT NULL, `paymentDate` INTEGER, `paymentMethod` TEXT NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT, `isSettled` INTEGER NOT NULL DEFAULT 0)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_contributions_memberId_yearMonth` ON `contributions` (`memberId`, `yearMonth`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `memberId` INTEGER NOT NULL, `loanAmount` INTEGER NOT NULL, `loanDate` INTEGER NOT NULL, `loanReason` TEXT, `monthlyInstallment` INTEGER NOT NULL, `repaymentDurationMonths` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `totalRepaid` INTEGER NOT NULL, `status` TEXT NOT NULL, `remarks` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `memberId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `repaymentDate` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `remarks` TEXT, `forYearMonth` TEXT NOT NULL DEFAULT '')")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` INTEGER NOT NULL, `memberId` INTEGER, `paymentMethod` TEXT NOT NULL, `description` TEXT NOT NULL, `remarks` TEXT, `referenceId` INTEGER, `linkedContributionIds` TEXT)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `treasury` (`id` INTEGER NOT NULL, `cashBalance` INTEGER NOT NULL, `bankBalance` INTEGER NOT NULL, `isInitialized` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `contribution_rates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `effectiveFromMonth` TEXT NOT NULL, `amount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        helper.writableDatabase.close()

        val migrated = androidx.room.Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()
        try {
            val repo = com.example.data.repository.AmanahRepository(migrated)
            kotlinx.coroutines.runBlocking {
                repo.ensureMonthlyContributionsExist(com.example.util.DateUtils.getCurrentYearMonth())
            }
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }
}
