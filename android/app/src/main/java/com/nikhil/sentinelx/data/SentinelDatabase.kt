package com.nikhil.sentinelx.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.nikhil.sentinelx.util.VaultCrypto
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Defers every expensive part of opening the encrypted vault to the first real
 * database access, which Room always performs off the main thread.
 *
 * Nothing here touches the filesystem, the Keystore or the native library until
 * [writableDatabase] / [readableDatabase] is first asked for. [databaseName] and
 * [close] deliberately avoid triggering initialisation — Room queries the name
 * eagerly, and closing a database that was never opened must stay a no-op.
 */
private class DeferredEncryptedOpenHelper(
    private val appContext: android.content.Context,
    private val dbName: String,
    private val configuration: SupportSQLiteOpenHelper.Configuration
) : SupportSQLiteOpenHelper {

    @Volatile
    private var delegate: SupportSQLiteOpenHelper? = null

    @Volatile
    private var walEnabled = false

    private fun open(): SupportSQLiteOpenHelper =
        delegate ?: synchronized(this) {
            delegate ?: run {
                VaultCrypto.ensureLibrary()
                // Must complete before SQLCipher opens the file.
                VaultCrypto.migratePlaintextIfNeeded(appContext, dbName)
                // SupportOpenHelperFactory zeroes the passphrase array after use,
                // so it gets a freshly derived copy.
                SupportOpenHelperFactory(VaultCrypto.passphraseBytes(appContext))
                    .create(configuration)
                    .also {
                        it.setWriteAheadLoggingEnabled(walEnabled)
                        delegate = it
                    }
            }
        }

    override val databaseName: String? get() = configuration.name

    override fun setWriteAheadLoggingEnabled(enabled: Boolean) {
        // ⚠️ Must NOT trigger open(). Room calls this eagerly inside build() —
        // on the main thread, in the ViewModel constructor — so opening here
        // would run the native-library load, the Keystore unseal and (on the
        // upgrade launch) the entire plaintext→SQLCipher table copy on the main
        // thread: an ANR on exactly the launch this class exists to protect.
        // Cache the flag; open() applies it when the delegate is really created.
        walEnabled = enabled
        delegate?.setWriteAheadLoggingEnabled(enabled)
    }

    override val writableDatabase get() = open().writableDatabase
    override val readableDatabase get() = open().readableDatabase

    override fun close() {
        delegate?.close()
    }
}

@Database(
    entities = [
        ArtifactEntity::class,
        LoginEntity::class,
        ProphecyEntity::class,
        TransactionEntity::class,
        ChronicleEntity::class,
        AccountEntity::class,
        CashEntryEntity::class,
        FolderEntity::class,
        BankTxnEntity::class,
        BillEntity::class
    ],
    version = 14,
    // Schemas land in app/schemas/ (see kapt args in build.gradle.kts) and must be
    // committed — they are the baseline every future migration is validated against.
    exportSchema = true
)
abstract class SentinelDatabase : RoomDatabase() {

    abstract fun artifactDao(): ArtifactDao
    abstract fun loginDao(): LoginDao
    abstract fun prophecyDao(): ProphecyDao
    abstract fun ledgerDao(): LedgerDao
    abstract fun chronicleDao(): ChronicleDao
    abstract fun accountDao(): AccountDao
    abstract fun cashBookDao(): CashBookDao
    abstract fun folderDao(): FolderDao
    abstract fun bankTxnDao(): BankTxnDao
    abstract fun billDao(): BillDao

    companion object {

        @Volatile
        private var INSTANCE: SentinelDatabase? = null

        private const val DB_NAME = "sentinel_vault.db"

        fun getDatabase(context: Context): SentinelDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE?.let { return it }

                val app = context.applicationContext

                val instance = Room.databaseBuilder(
                    app,
                    SentinelDatabase::class.java,
                    DB_NAME
                )
                    // 🔐 All reads and writes go through SQLCipher (AES-256).
                    //
                    // Wrapped in DeferredEncryptedOpenHelper so that loading
                    // libsqlcipher.so, unsealing the Keystore passphrase and running
                    // the one-time plaintext migration all happen on the FIRST actual
                    // database open — which Room performs on a background thread —
                    // rather than here in the VaultViewModel constructor on the main
                    // thread. On a large vault that migration is a full table copy and
                    // could otherwise ANR on first launch after upgrade.
                    .openHelperFactory { configuration ->
                        DeferredEncryptedOpenHelper(app, DB_NAME, configuration)
                    }
                    // ── Safe migrations ──────────────────────────────────────
                    // All paths from any old version up to version 6 are covered.
                    // fallbackToDestructiveMigration() is REMOVED — a failed
                    // migration must surface as an error, never as a silent wipe.
                    //
                    // NOTE ON PATH SELECTION: Room does NOT pick the shortest path.
                    // findMigrationPath() walks the registered target versions
                    // downward and takes the LARGEST jump available, so from v1 it
                    // uses MIGRATION_1_6 directly — MIGRATION_1_2..MIGRATION_4_5 are
                    // never executed on an upgrade path that has a direct jump.
                    // That makes directJumpTo6() the only code that actually runs
                    // for v1..v4 users, so it has to be correct on its own.
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        // Direct jump migrations — Room uses these if a user skipped versions.
                        // Deliberately still targeting 6, not 7 or 8: Room chains X→6 then
                        // 6→7→8, and re-pointing four working migrations at a new version
                        // to save two tiny steps would be risk with nothing bought.
                        MIGRATION_1_6,
                        MIGRATION_2_6,
                        MIGRATION_3_6,
                        MIGRATION_4_6
                    )
                    .build()
                INSTANCE = instance
                instance
            }
        }

        // ─────────────────────────────────────────────────────────────────────
        //  HOW TO ADD FUTURE MIGRATIONS
        //
        //  When you change any entity (add/remove column, rename table, etc.):
        //
        //  1. Bump version in @Database above (e.g. 6 → 7)
        //  2. Write MIGRATION_6_7 below following the same pattern
        //  3. Add MIGRATION_6_7 to addMigrations() above
        //
        //  SQLite rules:
        //  • ADD a nullable column    → ALTER TABLE tbl ADD COLUMN col TYPE
        //  • ADD a non-null column    → ALTER TABLE, or recreate table (see MIGRATION_5_6)
        //  • REMOVE / RENAME column  → Must recreate table (SQLite doesn't support DROP/RENAME COLUMN)
        //  • ADD a new table         → CREATE TABLE IF NOT EXISTS ...
        //  • ADD an index            → CREATE UNIQUE INDEX IF NOT EXISTS ...
        // ─────────────────────────────────────────────────────────────────────

        // ── v1 → v2 ──────────────────────────────────────────────────────────
        // Added: sigil column to prophecies, timestamp column to prophecies
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // sigil was added to ProphecyEntity
                db.execSQL("ALTER TABLE prophecies ADD COLUMN sigil TEXT NOT NULL DEFAULT 'GENERAL'")
                db.execSQL("ALTER TABLE prophecies ADD COLUMN timestamp INTEGER NOT NULL DEFAULT 0")
            }
        }

        // ── v2 → v3 ──────────────────────────────────────────────────────────
        // Added: chronicles table
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS chronicles (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        year TEXT NOT NULL,
                        authority TEXT NOT NULL,
                        pages TEXT NOT NULL,
                        frontImageUri TEXT,
                        timestamp INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_chronicles_title ON chronicles(title)")
            }
        }

        // ── v3 → v4 ──────────────────────────────────────────────────────────
        // Added: extra label columns (label4–6), backImageUri, timestamp to artifacts
        //        isSettled to ledger, category to ledger
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Artifact extra fields
                db.execSQL("ALTER TABLE artifacts ADD COLUMN label4 TEXT")
                db.execSQL("ALTER TABLE artifacts ADD COLUMN label5 TEXT")
                db.execSQL("ALTER TABLE artifacts ADD COLUMN label6 TEXT")
                db.execSQL("ALTER TABLE artifacts ADD COLUMN backImageUri TEXT")
                db.execSQL("ALTER TABLE artifacts ADD COLUMN timestamp INTEGER NOT NULL DEFAULT 0")

                // Ledger extras
                db.execSQL("ALTER TABLE ledger ADD COLUMN isSettled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE ledger ADD COLUMN category TEXT NOT NULL DEFAULT 'MISC'")
            }
        }

        // ── v4 → v5 ──────────────────────────────────────────────────────────
        // Added: billImageUris to ledger (nullable, simple ALTER TABLE)
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ledger ADD COLUMN billImageUris TEXT")
            }
        }

        // ── v5 → v6 ──────────────────────────────────────────────────────────
        // Added: accounts table
        // Changed: ledger — added non-null accountId column + updated unique index
        //
        // WHY TABLE RECREATION FOR LEDGER:
        // SQLite cannot add a NOT NULL column without a default via ALTER TABLE.
        // accountId is non-null in TransactionEntity, so we must:
        //   1. Copy ledger to a temp table
        //   2. Drop old ledger
        //   3. Create new ledger with accountId (defaulting existing rows to 0)
        //   4. Copy data back
        //   5. Drop temp table
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {

                // ── Step 1: Create accounts table ──────────────────────────
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS accounts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        colorHex TEXT NOT NULL,
                        sigilType TEXT NOT NULL,
                        timestamp INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_accounts_name ON accounts(name)")

                // ── Step 2: Recreate ledger with accountId ─────────────────
                // Copy existing data to a temp table first. The defensive DROP
                // guards against a leftover ledger_backup from an earlier attempt.
                db.execSQL("DROP TABLE IF EXISTS ledger_backup")
                db.execSQL("""
                    CREATE TABLE ledger_backup AS SELECT * FROM ledger
                """.trimIndent())

                // Drop old ledger and its index
                db.execSQL("DROP TABLE ledger")

                // Create the new ledger with the correct v6 schema
                db.execSQL(CREATE_LEDGER_V6)

                // Restore existing transactions — accountId defaults to 0
                // (these rows are orphaned but at least not lost)
                db.execSQL("""
                    INSERT INTO ledger (id, accountId, title, amount, isIncoming, category, timestamp, isSettled, billImageUris)
                    SELECT id, 0, title, amount, isIncoming, category, timestamp, isSettled, billImageUris
                    FROM ledger_backup
                """.trimIndent())

                // Create the new unique index matching TransactionEntity
                db.execSQL("""
                    CREATE UNIQUE INDEX IF NOT EXISTS index_ledger_accountId_title_amount_timestamp
                    ON ledger(accountId, title, amount, timestamp)
                """.trimIndent())

                // Drop the temp backup table
                db.execSQL("DROP TABLE ledger_backup")
            }
        }

        // ── v6 → v7 ──────────────────────────────────────────────────────────
        // Added: the cash_book table (daily cash handover / balance sheet).
        //
        // Purely additive — one new table and two plain indices, no change to any
        // existing table. That is the safest migration shape there is: nothing is
        // copied, nothing is rebuilt, and an interruption leaves every existing row
        // exactly where it was.
        //
        // Note there is NO unique index. See CashEntryEntity for why: restore clears
        // the table first, so a unique index would guard nothing, while two identical
        // cash entries are legitimate and REPLACE would silently merge them.
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(CREATE_CASH_BOOK_V7)
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cash_book_entryDate` ON `cash_book` (`entryDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cash_book_book` ON `cash_book` (`book`)")
            }
        }

        // ── v7 → v8 ──────────────────────────────────────────────────────────
        // The notes upgrade: type (TEXT/CHECKLIST), pin, archive, per-note lock,
        // colour, checklist JSON and folder — all on the existing prophecies table.
        //
        // Purely additive ALTERs, every column nullable or defaulted, so nothing is
        // copied or rebuilt and existing notes read back unchanged (type arrives
        // null, which noteType() treats as TEXT). The title unique index is
        // deliberately untouched: it is the note's merge identity on both apps.
        //
        // The booleans carry DEFAULT 0 in SQL because the entity declares
        // @ColumnInfo(defaultValue = "0") — Room validates the default as part of
        // the schema, so the ALTER and the annotation must agree.
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                safeAlter(db, "ALTER TABLE prophecies ADD COLUMN type TEXT")
                safeAlter(db, "ALTER TABLE prophecies ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
                safeAlter(db, "ALTER TABLE prophecies ADD COLUMN isArchived INTEGER NOT NULL DEFAULT 0")
                safeAlter(db, "ALTER TABLE prophecies ADD COLUMN isLocked INTEGER NOT NULL DEFAULT 0")
                safeAlter(db, "ALTER TABLE prophecies ADD COLUMN colorHex TEXT")
                safeAlter(db, "ALTER TABLE prophecies ADD COLUMN checkItems TEXT")
                safeAlter(db, "ALTER TABLE prophecies ADD COLUMN folder TEXT")
            }
        }

        // ── v8 → v9 ──────────────────────────────────────────────────────────
        // Real note folders: the note_folders table (name, colour, glyph, lock,
        // passcode gate). Purely additive — one new table and its unique name index,
        // nothing existing is touched. Notes keep joining by folder *name*, so no
        // column on prophecies changes either; pre-v9 folder strings simply become
        // implicit folders until the user customises one.
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(CREATE_NOTE_FOLDERS_V9)
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_note_folders_name` ON `note_folders` (`name`)")
            }
        }

        // ── v9 → v10 ─────────────────────────────────────────────────────────
        // The bank book: transactions imported from bank statements. Purely
        // additive — one new table, its unique dedup index and two plain
        // indices; nothing existing is touched. The (book, fingerprint) UNIQUE
        // index is load-bearing: every insert is REPLACE, and that pair is what
        // "already imported" means (and the merge identity in VaultMerge on
        // both apps).
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(CREATE_BANK_TXNS_V10)
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_bank_txns_book_fingerprint` ON `bank_txns` (`book`, `fingerprint`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bank_txns_txnDate` ON `bank_txns` (`txnDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bank_txns_book` ON `bank_txns` (`book`)")
            }
        }

        // ── v10 → v11 ────────────────────────────────────────────────────────
        // Bills (electricity / Wi-Fi / phone / …) plus the OTP-only flag on
        // logins. Purely additive: one new table with two plain indices — NO
        // unique index, deliberately (two identical bills are legitimate; see
        // BillEntity) — and one defaulted column on `logins`.
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(CREATE_BILLS_V11)
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bills_dueDate` ON `bills` (`dueDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bills_billType` ON `bills` (`billType`)")
                safeAlter(db, "ALTER TABLE logins ADD COLUMN isOtpOnly INTEGER NOT NULL DEFAULT 0")
            }
        }

        // ── v11 → v12 (Sentinel Cloud) ───────────────────────────────────────
        // The cloud sync id on the eight synced tables. Nullable TEXT, no default
        // (matches `val uid: String? = null`); null until the first sync assigns one.
        // A fresh install never runs this — Sentinel Cloud starts at v12 — but a
        // database carried over from a SentinelX-era build would.
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("logins", "artifacts", "chronicles", "prophecies",
                        "note_folders", "accounts", "ledger", "bills")) {
                    safeAlter(db, "ALTER TABLE `$table` ADD COLUMN `uid` TEXT")
                }
            }
        }

        // ── v12 → v13 ────────────────────────────────────────────────────────
        // One nullable column: `bills.details`, the per-type fields (units, plan, whose
        // number…), how often the bill comes and how it is paid. See BillDetails.kt.
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                safeAlter(db, "ALTER TABLE `bills` ADD COLUMN `details` TEXT")
            }
        }

        // ── v13 → v14 ────────────────────────────────────────────────────────
        // A note's title only has to be its own within its folder, so the unique index on
        // the title goes. Nothing replaces it: with REPLACE inserts, a unique index here
        // does not refuse a duplicate, it deletes the other note. See ProphecyEntity.
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_prophecies_title`")
            }
        }

        /**
         * The v11 bills schema — must match the `createSql` Room exports into
         * `app/schemas/…/11.json` character for character (see CREATE_CASH_BOOK_V7
         * for why). If [BillEntity] changes, rebuild and re-copy — never edit
         * by hand.
         */
        private const val CREATE_BILLS_V11 =
            "CREATE TABLE IF NOT EXISTS `bills` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`billType` TEXT NOT NULL, " +
                "`provider` TEXT NOT NULL, " +
                "`refNo` TEXT, " +
                "`amount` REAL NOT NULL, " +
                "`dueDate` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, " +
                "`paidDate` INTEGER, " +
                "`billImageUris` TEXT, " +
                "`notes` TEXT, " +
                "`timestamp` INTEGER NOT NULL)"

        /**
         * The v10 bank_txns schema — must match the `createSql` Room exports into
         * `app/schemas/…/10.json` character for character (see CREATE_CASH_BOOK_V7
         * for why). If [BankTxnEntity] changes, rebuild and re-copy — never edit
         * by hand.
         */
        private const val CREATE_BANK_TXNS_V10 =
            "CREATE TABLE IF NOT EXISTS `bank_txns` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`book` TEXT NOT NULL, " +
                "`txnDate` INTEGER NOT NULL, " +
                "`narration` TEXT NOT NULL, " +
                "`amount` REAL NOT NULL, " +
                "`direction` TEXT NOT NULL, " +
                "`balance` REAL, " +
                "`mode` TEXT, " +
                "`channel` TEXT, " +
                "`reference` TEXT, " +
                "`party` TEXT, " +
                "`remark` TEXT, " +
                "`bankName` TEXT, " +
                "`category` TEXT NOT NULL, " +
                "`fingerprint` TEXT NOT NULL, " +
                "`timestamp` INTEGER NOT NULL)"

        /**
         * The v9 note_folders schema — must match the `createSql` Room exports into
         * `app/schemas/…/9.json` character for character (see CREATE_CASH_BOOK_V7 for
         * why). If [FolderEntity] changes, rebuild and re-copy — do not edit by hand.
         */
        private const val CREATE_NOTE_FOLDERS_V9 =
            "CREATE TABLE IF NOT EXISTS `note_folders` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`colorHex` TEXT, " +
                "`glyph` TEXT, " +
                "`isLocked` INTEGER NOT NULL DEFAULT 0, " +
                "`passcodeHash` TEXT, " +
                "`passcodeSalt` TEXT, " +
                "`timestamp` INTEGER NOT NULL)"

        // ─────────────────────────────────────────────────────────────────────
        //  DIRECT JUMP MIGRATIONS
        //  Users who skipped multiple versions (e.g. installed v1, updated to v6)
        //  get a single clean migration to v6 rather than running 5 steps.
        //  Each creates all tables from scratch using IF NOT EXISTS — safe to
        //  run even if some tables already exist from a partial upgrade.
        // ─────────────────────────────────────────────────────────────────────

        val MIGRATION_1_6 = directJumpTo6(1)
        val MIGRATION_2_6 = directJumpTo6(2)
        val MIGRATION_3_6 = directJumpTo6(3)
        val MIGRATION_4_6 = directJumpTo6(4)

        /**
         * Creates all v6 tables and columns that may be missing.
         * Uses IF NOT EXISTS / try-catch on ALTER TABLE so it's safe to run
         * on a DB that's partially migrated.
         */
        private fun directJumpTo6(fromVersion: Int) = object : Migration(fromVersion, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {

                // ── Ensure all tables exist ────────────────────────────────
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS logins (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        siteName TEXT NOT NULL,
                        username TEXT NOT NULL,
                        password TEXT NOT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_logins_siteName_username ON logins(siteName, username)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS artifacts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        type TEXT NOT NULL,
                        label1 TEXT NOT NULL,
                        label2 TEXT NOT NULL,
                        label3 TEXT NOT NULL,
                        label4 TEXT,
                        label5 TEXT,
                        label6 TEXT,
                        secret TEXT NOT NULL,
                        frontImageUri TEXT,
                        backImageUri TEXT,
                        timestamp INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_artifacts_label1_label2 ON artifacts(label1, label2)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS prophecies (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        content TEXT NOT NULL,
                        sigil TEXT NOT NULL DEFAULT 'GENERAL',
                        timestamp INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_prophecies_title ON prophecies(title)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS chronicles (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        year TEXT NOT NULL,
                        authority TEXT NOT NULL,
                        pages TEXT NOT NULL,
                        frontImageUri TEXT,
                        timestamp INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_chronicles_title ON chronicles(title)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS accounts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        colorHex TEXT NOT NULL,
                        sigilType TEXT NOT NULL,
                        timestamp INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_accounts_name ON accounts(name)")

                // ── Ledger ─────────────────────────────────────────────────
                //
                // BUG FIXED HERE. The previous version did:
                //     CREATE TABLE ledger_backup AS SELECT * FROM ledger
                //     ...
                //     INSERT INTO ledger (...) SELECT ..., category, ..., isSettled,
                //                                     billImageUris FROM ledger_backup
                //
                // but `category`/`isSettled` only arrive in MIGRATION_3_4 and
                // `billImageUris` in MIGRATION_4_5. On a v1/v2/v3 database those
                // columns do not exist, so ledger_backup does not have them either
                // and SQLite threw "no such column: category" while PREPARING the
                // statement — i.e. it failed even when the ledger was empty. v4 hit
                // the same thing on billImageUris. Since Room prefers the direct
                // jump, this was the only path v1..v4 users took: guaranteed crash
                // on open, with no destructive fallback to save them.
                //
                // Fix: bring the OLD table up to a known column set BEFORE copying
                // it, so the INSERT..SELECT below can rely on every column existing.

                if (!tableExists(db, "ledger")) {
                    // Nothing to preserve — just create the v6 shape.
                    db.execSQL(CREATE_LEDGER_V6)
                } else {
                    // Backfill the columns a pre-v5 ledger is missing. safeAlter
                    // swallows "duplicate column" when they are already present.
                    safeAlter(db, "ALTER TABLE ledger ADD COLUMN category TEXT NOT NULL DEFAULT 'MISC'")
                    safeAlter(db, "ALTER TABLE ledger ADD COLUMN isSettled INTEGER NOT NULL DEFAULT 0")
                    safeAlter(db, "ALTER TABLE ledger ADD COLUMN billImageUris TEXT")

                    if (!columnExists(db, "ledger", "accountId")) {
                        // accountId is NOT NULL, which SQLite cannot ALTER in, so
                        // the table has to be rebuilt.
                        db.execSQL("DROP TABLE IF EXISTS ledger_backup")
                        db.execSQL("CREATE TABLE ledger_backup AS SELECT * FROM ledger")
                        db.execSQL("DROP TABLE ledger")
                        db.execSQL(CREATE_LEDGER_V6)
                        // Existing rows are orphaned onto accountId = 0 rather than lost.
                        db.execSQL("""
                            INSERT OR IGNORE INTO ledger (id, accountId, title, amount, isIncoming, category, timestamp, isSettled, billImageUris)
                            SELECT id, 0, title, amount, isIncoming, category, timestamp, isSettled, billImageUris
                            FROM ledger_backup
                        """.trimIndent())
                        db.execSQL("DROP TABLE IF EXISTS ledger_backup")
                    }
                }

                // Ensure the correct unique index exists on ledger
                db.execSQL("""
                    CREATE UNIQUE INDEX IF NOT EXISTS index_ledger_accountId_title_amount_timestamp
                    ON ledger(accountId, title, amount, timestamp)
                """.trimIndent())

                // ── Add any missing optional columns safely ────────────────
                safeAlter(db, "ALTER TABLE artifacts ADD COLUMN label4 TEXT")
                safeAlter(db, "ALTER TABLE artifacts ADD COLUMN label5 TEXT")
                safeAlter(db, "ALTER TABLE artifacts ADD COLUMN label6 TEXT")
                safeAlter(db, "ALTER TABLE artifacts ADD COLUMN backImageUri TEXT")
                safeAlter(db, "ALTER TABLE artifacts ADD COLUMN timestamp INTEGER NOT NULL DEFAULT 0")
                safeAlter(db, "ALTER TABLE prophecies ADD COLUMN sigil TEXT NOT NULL DEFAULT 'GENERAL'")
                safeAlter(db, "ALTER TABLE prophecies ADD COLUMN timestamp INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * Runs an ALTER TABLE statement and silently ignores it if the column
         * already exists. SQLite throws when you try to add a column that's there.
         */
        private fun safeAlter(db: SupportSQLiteDatabase, sql: String) {
            try { db.execSQL(sql) } catch (_: Exception) { /* column already exists — safe to ignore */ }
        }

        /** The v6 ledger schema. Single source of truth so the rebuild paths can't drift. */
        private const val CREATE_LEDGER_V6 = """
            CREATE TABLE IF NOT EXISTS ledger (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                accountId INTEGER NOT NULL DEFAULT 0,
                title TEXT NOT NULL,
                amount REAL NOT NULL,
                isIncoming INTEGER NOT NULL,
                category TEXT NOT NULL DEFAULT 'MISC',
                timestamp INTEGER NOT NULL,
                isSettled INTEGER NOT NULL DEFAULT 0,
                billImageUris TEXT
            )
        """

        /**
         * The v7 cash_book schema — copied **verbatim** from the `createSql` Room
         * exported into `app/schemas/…/7.json`.
         *
         * Deliberately character-for-character identical rather than hand-written.
         * Room validates the live schema against the entity on open, and a mismatch is
         * a hard "Migration didn't properly handle" crash on launch, not a warning.
         *
         * Note there are no DEFAULT clauses even though the Kotlin properties have
         * defaults: defaults live in the constructor, not the column, and the table is
         * created empty so nothing would ever use them. Adding them would make this
         * string differ from the one Room checks against for no gain.
         *
         * If [CashEntryEntity] ever changes, regenerate and re-copy — do not edit by hand.
         */
        private const val CREATE_CASH_BOOK_V7 =
            "CREATE TABLE IF NOT EXISTS `cash_book` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`book` TEXT NOT NULL, " +
                "`entryDate` INTEGER NOT NULL, " +
                "`direction` TEXT NOT NULL, " +
                "`slot` TEXT NOT NULL, " +
                "`amount` REAL NOT NULL, " +
                "`denominations` TEXT, " +
                "`particulars` TEXT NOT NULL, " +
                "`countedBy` TEXT NOT NULL, " +
                "`verifiedBy` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, " +
                "`slipImageUris` TEXT, " +
                "`notes` TEXT, " +
                "`timestamp` INTEGER NOT NULL)"

        /** True if [table] exists. PRAGMA on a missing table returns an empty cursor, not an error. */
        private fun tableExists(db: SupportSQLiteDatabase, table: String): Boolean =
            db.query("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf<Any>(table))
                .use { it.moveToFirst() }

        /** True if [table] has a column named [column]. */
        private fun columnExists(db: SupportSQLiteDatabase, table: String, column: String): Boolean =
            db.query("PRAGMA table_info($table)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                if (nameIdx < 0) return false
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameIdx) == column) return true
                }
                false
            }
    }
}