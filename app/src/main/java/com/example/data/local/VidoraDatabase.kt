package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class VidoraTypeConverters {
    @TypeConverter
    fun fromStatus(status: DownloadStatus): String = status.name

    @TypeConverter
    fun toStatus(value: String): DownloadStatus =
        runCatching { DownloadStatus.valueOf(value) }.getOrDefault(DownloadStatus.FAILED)
}

@Database(
    entities = [VideoDownloadEntity::class],
    version = 2,
    exportSchema = false,
)
@TypeConverters(VidoraTypeConverters::class)
abstract class VidoraDatabase : RoomDatabase() {
    abstract fun videoDownloadDao(): VideoDownloadDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE video_downloads ADD COLUMN storagePath TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    """
                    UPDATE video_downloads
                    SET storagePath = COALESCE(localFilePath, localUri, '')
                    WHERE storagePath = ''
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_video_downloads_status ON video_downloads(status)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_video_downloads_resolution ON video_downloads(resolution)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_video_downloads_completedAt ON video_downloads(completedAt)",
                )
            }
        }

        @Volatile
        private var instance: VidoraDatabase? = null

        fun getInstance(context: Context): VidoraDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    VidoraDatabase::class.java,
                    "vidora_database.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
