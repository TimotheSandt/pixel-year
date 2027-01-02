package fr.timothesandt.pixelyear.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import fr.timothesandt.pixelyear.R

@Database(
    entities = [
        DayEntity::class,
        CriterionEntity::class,
        CriterionScoreEntity::class,
        MomentEntity::class,
        MomentScoreEntity::class,
        AutomaticRefusalEntity::class,
        PeriodEntity::class,
        PeriodScoreEntity::class,
        PhotoEntity::class,
        PeriodPhotoEntity::class,
        TagEntity::class,
        DayTagEntity::class,
        PeriodTagEntity::class,
        MomentTagEntity::class,
        MediaTagEntity::class,
        DayTagRefusalEntity::class,
        PeriodTagRefusalEntity::class,
        MomentTagRefusalEntity::class,
        MediaTagRefusalEntity::class,
        TagRunEntity::class,
        TagRunDoneEntity::class,
        TagProposalEntity::class,
        MediaInfoEntity::class,
        MediaSearchEntity::class,
        DayPlaceEntity::class,
        MomentPlaceEntity::class,
        MediaPlaceEntity::class,
        PlaceNameEntity::class,
        AddressEntity::class,
        RecapEntity::class,
    ],
    views = [TaggedDayView::class, PeriodMediaTagView::class],
    version = 21,
)
@TypeConverters(Converters::class)
abstract class PixelYearDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao
    abstract fun criterionDao(): CriterionDao
    abstract fun periodDao(): PeriodDao
    abstract fun photoDao(): PhotoDao
    abstract fun mediaInfoDao(): MediaInfoDao
    abstract fun mediaSearchDao(): MediaSearchDao
    abstract fun placeDao(): PlaceDao
    abstract fun tagDao(): TagDao
    abstract fun tagRunDao(): TagRunDao
    abstract fun reportDao(): ReportDao
    abstract fun backupDao(): BackupDao

    companion object {
        /** Ouvre la base du téléphone. À n'appeler qu'une fois par processus. */
        fun open(context: Context): PixelYearDatabase =
            Room.databaseBuilder(context, PixelYearDatabase::class.java, "pixel-year.db")
                .addCallback(defaultCriteria(context))
                .addMigrations(*migrations(context))
                .build()

        internal fun migrations(context: Context): Array<Migration> =
            arrayOf(
                Migration1To2(context.getString(R.string.category_sleep)),
                Migration2To3, Migration3To4, Migration4To5, Migration5To6, Migration6To7, Migration7To8, Migration8To9, Migration9To10,
                Migration10To11, Migration11To12, Migration12To13, Migration13To14, Migration14To15, Migration15To16, Migration16To17, Migration17To18, Migration18To19, Migration19To20, Migration20To21,
            )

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
