package com.qbit.app

import android.app.Application
import androidx.room.Room
import com.qbit.app.data.SettingsRepository
import com.qbit.app.data.db.AppDatabase
import com.qbit.app.engine.DownloadEngine

class QbitApp : Application() {
    lateinit var database: AppDatabase
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var engine: DownloadEngine
        private set

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(this, AppDatabase::class.java, "qbit.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .build()
        settings = SettingsRepository(this)
        engine = DownloadEngine(this, database.downloadDao(), settings)
        engine.onAppStart()
    }
}
