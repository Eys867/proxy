package com.freedpi.proxy.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        SubscriptionSourceEntity::class,
        MirrorMetricEntity::class,
        ProxyNodeEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(JsonConverters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun subscriptionSourceDao(): SubscriptionSourceDao

    abstract fun mirrorMetricDao(): MirrorMetricDao

    abstract fun proxyNodeDao(): ProxyNodeDao

    companion object {
        const val NAME = "freedpi.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: build(context.applicationContext).also { instance = it }
            }

        private fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .fallbackToDestructiveMigration()
                .build()
    }
}
