package com.tunebridge.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [MigrationTrackEntity::class],
    version = 2,
    exportSchema = false
)
abstract class MigrationDatabase : RoomDatabase() {
    abstract fun migrationDao(): MigrationDao

    companion object {
        @Volatile
        private var instance: MigrationDatabase? = null

        fun getInstance(context: Context): MigrationDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MigrationDatabase::class.java,
                    "tunebridge_migration.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
        }
    }
}
