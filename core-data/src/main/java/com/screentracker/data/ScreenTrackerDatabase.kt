package com.screentracker.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class Converters {
    @TypeConverter fun policyTarget(v: PolicyTarget): String = v.name
    @TypeConverter fun policyTarget(v: String): PolicyTarget = PolicyTarget.valueOf(v)
    @TypeConverter fun policySource(v: PolicySource): String = v.name
    @TypeConverter fun policySource(v: String): PolicySource = PolicySource.valueOf(v)
    @TypeConverter fun widgetLayout(v: WidgetLayout): String = v.name
    @TypeConverter fun widgetLayout(v: String): WidgetLayout = WidgetLayout.valueOf(v)
}

@Database(
    entities = [
        SessionEntity::class,
        UnlockEntity::class,
        AppEntity::class,
        AppGroupEntity::class,
        PolicyEntity::class,
        IngestStateEntity::class,
        WidgetConfigEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class ScreenTrackerDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao
    abstract fun unlocks(): UnlockDao
    abstract fun apps(): AppDao
    abstract fun groups(): AppGroupDao
    abstract fun policies(): PolicyDao
    abstract fun ingestState(): IngestStateDao
    abstract fun widgetConfigs(): WidgetConfigDao

    companion object {
        @Volatile private var instance: ScreenTrackerDatabase? = null

        fun get(context: Context): ScreenTrackerDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ScreenTrackerDatabase::class.java,
                    "screentracker.db",
                ).build().also { instance = it }
            }
    }
}
