package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LinkedAccountEntity::class,
        VirtualNodeEntity::class,
        FileChunkEntity::class,
        TransferJobEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class OmniDriveDatabase : RoomDatabase() {
    abstract fun dao(): OmniDriveDao

    companion object {
        @Volatile
        private var instance: OmniDriveDatabase? = null

        fun getInstance(context: Context): OmniDriveDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    OmniDriveDatabase::class.java,
                    "omnidrive_pool_cache.db",
                ).build().also { instance = it }
            }
        }
    }
}
