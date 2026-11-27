package com.bedtimeguardian.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlanEntity::class,
        ManagedAppEntity::class,
        PlanDaySnapshotEntity::class,
        LockSessionEntity::class,
        InterceptEventEntity::class,
        ReminderEventEntity::class,
        HealthCheckEntity::class,
        TamperEventEntity::class,
        HeartbeatEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun planDao(): PlanDao
    abstract fun managedAppDao(): ManagedAppDao
    abstract fun snapshotDao(): SnapshotDao
    abstract fun sessionDao(): SessionDao
    abstract fun interceptDao(): InterceptDao
    abstract fun reminderDao(): ReminderDao
    abstract fun healthCheckDao(): HealthCheckDao
    abstract fun tamperEventDao(): TamperEventDao
    abstract fun heartbeatDao(): HeartbeatDao

    companion object {
        const val DATABASE_NAME = "bedtime_guardian.db"

        /** 为受管应用增加可选的自定义时段。 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE managed_app ADD COLUMN startMinuteOfDay INTEGER")
                db.execSQL("ALTER TABLE managed_app ADD COLUMN endMinuteOfDay INTEGER")
            }
        }

        /** 产品调整：取消白名单与临时放行，删除对应表。 */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS whitelist_app")
                db.execSQL("DROP TABLE IF EXISTS allow_event")
            }
        }

        /** 计划支持“每天重复 / 仅一次”。 */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE plan ADD COLUMN repeatMode INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE plan ADD COLUMN singleDate TEXT")
            }
        }

        fun build(context: Context, name: String = DATABASE_NAME): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()

        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}
