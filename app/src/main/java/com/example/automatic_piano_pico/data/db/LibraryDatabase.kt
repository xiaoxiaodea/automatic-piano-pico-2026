package com.example.automatic_piano_pico.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.automatic_piano_pico.data.dao.ConversionJobDao
import com.example.automatic_piano_pico.data.dao.FolderGrantDao
import com.example.automatic_piano_pico.data.dao.PieceDao
import com.example.automatic_piano_pico.data.dao.SourceDao
import com.example.automatic_piano_pico.data.entities.ConversionJobEntity
import com.example.automatic_piano_pico.data.entities.FolderGrantEntity
import com.example.automatic_piano_pico.data.entities.PieceEntity
import com.example.automatic_piano_pico.data.entities.SourceEntity
import com.example.automatic_piano_pico.data.migrations.LibraryMigrations

@Database(
    entities = [
        SourceEntity::class,
        ConversionJobEntity::class,
        PieceEntity::class,
        FolderGrantEntity::class,
    ],
    version = LibraryDatabase.VERSION,
    exportSchema = true,
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao

    abstract fun conversionJobDao(): ConversionJobDao

    abstract fun pieceDao(): PieceDao

    abstract fun folderGrantDao(): FolderGrantDao

    companion object {
        const val VERSION = 1
        const val DATABASE_NAME = "automatic-piano-library.db"

        fun create(context: Context): LibraryDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                LibraryDatabase::class.java,
                DATABASE_NAME,
            ).addMigrations(*LibraryMigrations.ALL)
                .build()
    }
}
