package fr.timothesandt.pixelyear.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import fr.timothesandt.pixelyear.R

@Database(
    entities = [DayEntity::class, CriterionEntity::class, CriterionScoreEntity::class, MomentEntity::class],
    version = 1,
)
@TypeConverters(Converters::class)
abstract class PixelYearDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao
    abstract fun criterionDao(): CriterionDao
    abstract fun backupDao(): BackupDao

    companion object {
        /** Ouvre la base du téléphone. À n'appeler qu'une fois par processus. */
        fun open(context: Context): PixelYearDatabase =
            Room.databaseBuilder(context, PixelYearDatabase::class.java, "pixel-year.db")
                .addCallback(defaultCriteria(context))
                .build()

        /** Crée les critères de départ, seulement à la création de la base. */
        internal fun defaultCriteria(context: Context) = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                context.resources.getStringArray(R.array.default_criteria).forEachIndexed { position, name ->
                    db.execSQL(
                        "INSERT INTO criteria (name, position, archived) VALUES (?, ?, 0)",
                        arrayOf<Any>(name, position),
                    )
                }
            }
        }
    }
}
