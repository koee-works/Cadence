package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.EventLogDao
import com.example.data.local.dao.ProfileDao
import com.example.data.local.dao.RoutineDao
import com.example.data.local.dao.SyncTombstoneDao
import com.example.data.local.dao.TagDao
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.ProfileEntity
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.RoutineTagCrossRef
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.SyncEntityType
import com.example.data.local.entity.SyncTombstoneEntity
import com.example.data.local.entity.TagEntity

class CadenceTypeConverters {
    @TypeConverter
    fun fromScheduleRuleType(value: ScheduleRuleType): String = value.name

    @TypeConverter
    fun toScheduleRuleType(value: String): ScheduleRuleType =
        ScheduleRuleType.entries.firstOrNull { it.name == value } ?: ScheduleRuleType.AFTER_COMPLETION

    @TypeConverter
    fun fromAlertQuality(value: AlertQuality): String = value.name

    @TypeConverter
    fun toAlertQuality(value: String): AlertQuality =
        AlertQuality.entries.firstOrNull { it.name == value } ?: AlertQuality.STANDARD_NOTIFICATION

    @TypeConverter
    fun fromSyncEntityType(value: SyncEntityType): String = value.name

    @TypeConverter
    fun toSyncEntityType(value: String): SyncEntityType =
        SyncEntityType.entries.firstOrNull { it.name == value } ?: SyncEntityType.ROUTINE
}

@Database(
    entities = [
        ProfileEntity::class,
        RoutineEntity::class,
        TagEntity::class,
        RoutineTagCrossRef::class,
        EventLogEntity::class,
        SyncTombstoneEntity::class,
    ],
    version = 7,
    exportSchema = false,
)
@TypeConverters(CadenceTypeConverters::class)
abstract class CadenceDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun routineDao(): RoutineDao
    abstract fun tagDao(): TagDao
    abstract fun eventLogDao(): EventLogDao
    abstract fun syncTombstoneDao(): SyncTombstoneDao

    companion object {
        @Volatile
        private var INSTANCE: CadenceDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `profiles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `iconKey` TEXT NOT NULL,
                        `colorArgb` INTEGER NOT NULL,
                        `packKey` TEXT,
                        `createdAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `profiles` (`id`, `name`, `iconKey`, `colorArgb`, `packKey`, `createdAtMillis`)
                    SELECT 1, 'Personal', 'schedule', 4281031502, NULL, 0
                    WHERE EXISTS (SELECT 1 FROM `routines`)
                       OR EXISTS (SELECT 1 FROM `tags`)
                       OR EXISTS (SELECT 1 FROM `event_logs`)
                    """.trimIndent(),
                )
                db.execSQL("ALTER TABLE `routines` ADD COLUMN `profileId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_routines_profileId` ON `routines` (`profileId`)")
                db.execSQL("ALTER TABLE `tags` ADD COLUMN `profileId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tags_profileId` ON `tags` (`profileId`)")
                db.execSQL("ALTER TABLE `event_logs` ADD COLUMN `profileId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_event_logs_profileId` ON `event_logs` (`profileId`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `routines` ADD COLUMN `alertQuality` TEXT NOT NULL DEFAULT 'STANDARD_NOTIFICATION'",
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val uuidExpr =
                    "lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || " +
                        "substr(hex(randomblob(2)), 2) || '-' || " +
                        "substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' || " +
                        "hex(randomblob(6)))"

                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `updatedAtMillis` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `profiles` SET `syncUuid` = $uuidExpr, `updatedAtMillis` = `createdAtMillis`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_profiles_syncUuid` ON `profiles` (`syncUuid`)")

                db.execSQL("ALTER TABLE `routines` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `routines` ADD COLUMN `updatedAtMillis` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE `routines` SET `syncUuid` = $uuidExpr, " +
                        "`updatedAtMillis` = COALESCE(`lastLoggedAtMillis`, `createdAtMillis`)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_routines_syncUuid` ON `routines` (`syncUuid`)")

                db.execSQL("ALTER TABLE `tags` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `tags` ADD COLUMN `updatedAtMillis` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `tags` SET `syncUuid` = $uuidExpr, `updatedAtMillis` = 0")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_syncUuid` ON `tags` (`syncUuid`)")

                db.execSQL("ALTER TABLE `event_logs` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `event_logs` ADD COLUMN `updatedAtMillis` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `event_logs` SET `syncUuid` = $uuidExpr, `updatedAtMillis` = `loggedAtMillis`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_event_logs_syncUuid` ON `event_logs` (`syncUuid`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_tombstones` (
                        `syncUuid` TEXT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `deletedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`syncUuid`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `isShared` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `ownerUid` TEXT")
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `inviteCode` TEXT")
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `memberUidsCsv` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `memberNamesJson` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `event_logs` ADD COLUMN `loggedByUid` TEXT")
                db.execSQL("ALTER TABLE `event_logs` ADD COLUMN `loggedByName` TEXT")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `inviteExpiresAtMillis` INTEGER")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `routines` ADD COLUMN `setTimesJson` TEXT")
            }
        }

        fun getInstance(context: Context): CadenceDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CadenceDatabase::class.java,
                    "cadence_routine_db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
