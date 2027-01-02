package fr.timothesandt.pixelyear.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 2 : un moment porte une note globale facultative et plusieurs critères.
 * L'ancien moment visait soit la note globale, soit un seul critère.
 * Ajoute aussi [sleep] aux critères, sauf si ce nom existe déjà, archivé ou non.
 */
internal class Migration1To2(private val sleep: String) : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE `moments_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `date` TEXT NOT NULL,
                `time` TEXT NOT NULL,
                `global_score` INTEGER,
                `reason` TEXT,
                FOREIGN KEY(`date`) REFERENCES `days`(`date`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO moments_new (id, date, time, global_score, reason)
            SELECT id, date, time, CASE WHEN criterion_id IS NULL THEN score END, reason FROM moments
            """.trimIndent(),
        )
        // Mises de côté : la nouvelle table ne peut viser « moments » qu'une fois celle-ci remplacée.
        db.execSQL(
            "CREATE TEMP TABLE old_scores AS " +
                "SELECT id, criterion_id, score FROM moments WHERE criterion_id IS NOT NULL",
        )
        db.execSQL("DROP TABLE moments")
        db.execSQL("ALTER TABLE moments_new RENAME TO moments")
        db.execSQL("CREATE INDEX `index_moments_date_time` ON `moments` (`date`, `time`)")
        db.execSQL(
            """
            CREATE TABLE `moment_scores` (
                `moment_id` INTEGER NOT NULL,
                `criterion_id` INTEGER NOT NULL,
                `score` INTEGER NOT NULL,
                PRIMARY KEY(`moment_id`, `criterion_id`),
                FOREIGN KEY(`moment_id`) REFERENCES `moments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`criterion_id`) REFERENCES `criteria`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_moment_scores_criterion_id` ON `moment_scores` (`criterion_id`)")
        db.execSQL("INSERT INTO moment_scores SELECT id, criterion_id, score FROM old_scores")
        db.execSQL("DROP TABLE old_scores")
        db.execSQL(
            """
            INSERT INTO criteria (name, position, archived)
            SELECT ?, (SELECT COALESCE(MAX(position) + 1, 0) FROM criteria), 0
            WHERE NOT EXISTS (SELECT 1 FROM criteria WHERE LOWER(TRIM(name)) = LOWER(?))
            """.trimIndent(),
            arrayOf<Any>(sleep, sleep),
        )
    }
}

/** Version 3 : une catégorie peut avoir l'heure de son propre rappel. */
internal object Migration2To3 : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE criteria ADD COLUMN reminder_time TEXT")
    }
}

/** Version 4 : distingue les notes automatiques, et retient celles que la personne a effacées. */
internal object Migration3To4 : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE criterion_scores ADD COLUMN automatic INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            """
            CREATE TABLE `automatic_refusals` (
                `date` TEXT NOT NULL,
                `criterion_id` INTEGER NOT NULL,
                PRIMARY KEY(`date`, `criterion_id`),
                FOREIGN KEY(`date`) REFERENCES `days`(`date`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`criterion_id`) REFERENCES `criteria`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_automatic_refusals_criterion_id` ON `automatic_refusals` (`criterion_id`)")
    }
}

/** Version 5 : les périodes de plusieurs jours. */
internal object Migration4To5 : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE `periods` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `start` TEXT NOT NULL,
                `last_day` TEXT NOT NULL,
                `score` INTEGER,
                `text` TEXT
            )
            """.trimIndent(),
        )
    }
}

/** Version 6 : une période peut noter des critères. La version 5 a déjà été installée : elle reste telle quelle. */
internal object Migration5To6 : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE `period_scores` (
                `period_id` INTEGER NOT NULL,
                `criterion_id` INTEGER NOT NULL,
                `score` INTEGER NOT NULL,
                PRIMARY KEY(`period_id`, `criterion_id`),
                FOREIGN KEY(`period_id`) REFERENCES `periods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`criterion_id`) REFERENCES `criteria`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_period_scores_criterion_id` ON `period_scores` (`criterion_id`)")
    }
}

/** Version 7 : une période peut être marquée d'une étoile. */
internal object Migration6To7 : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `periods` ADD COLUMN `manually_memorable` INTEGER NOT NULL DEFAULT 0")
    }
}

/** Version 8 : les photos d'une journée. */
internal object Migration7To8 : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE `photos` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `date` TEXT NOT NULL,
                `file` TEXT NOT NULL,
                FOREIGN KEY(`date`) REFERENCES `days`(`date`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_photos_date` ON `photos` (`date`)")
        db.execSQL("CREATE UNIQUE INDEX `index_photos_file` ON `photos` (`file`)")
    }
}

/** Version 9 : les photos d'une période. */
internal object Migration8To9 : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE `period_photos` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `period_id` INTEGER NOT NULL,
                `file` TEXT NOT NULL,
                FOREIGN KEY(`period_id`) REFERENCES `periods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX `index_period_photos_period_id` ON `period_photos` (`period_id`)")
        db.execSQL("CREATE UNIQUE INDEX `index_period_photos_file` ON `period_photos` (`file`)")
    }
}

/** Version 10 : des vidéos à côté des photos, avec leur durée. */
internal object Migration9To10 : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `photos` ADD COLUMN `duration_ms` INTEGER")
        db.execSQL("ALTER TABLE `period_photos` ADD COLUMN `duration_ms` INTEGER")
    }
}

/** Version 11 : les tags, ceux des journées et des périodes, et les propositions refusées. */
internal object Migration10To11 : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE `tags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `key` TEXT NOT NULL)")
        db.execSQL("CREATE UNIQUE INDEX `index_tags_key` ON `tags` (`key`)")
        owners.forEach { (owner, column, type, parent) ->
            val link = "FOREIGN KEY(`$column`) REFERENCES $parent ON UPDATE NO ACTION ON DELETE CASCADE"
            // Un refus ne tient pas à sa journée : il ne doit pas en créer une vide.
            val refusalLink = if (owner == "period") ", $link" else ""
            db.execSQL(
                """
                CREATE TABLE `${owner}_tags` (
                    `$column` $type NOT NULL, `tag_id` INTEGER NOT NULL, PRIMARY KEY(`$column`, `tag_id`), $link,
                    FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX `index_${owner}_tags_tag_id` ON `${owner}_tags` (`tag_id`)")
            db.execSQL(
                """
                CREATE TABLE `${owner}_tag_refusals` (
                    `$column` $type NOT NULL, `key` TEXT NOT NULL, `evidence` TEXT NOT NULL,
                    PRIMARY KEY(`$column`, `key`, `evidence`)$refusalLink
                )
                """.trimIndent(),
            )
        }
    }

    private val owners = listOf(
        listOf("day", "date", "TEXT", "`days`(`date`)"),
        listOf("period", "period_id", "INTEGER", "`periods`(`id`)"),
    )
}

/** Version 12 : un moment noté après minuit, mais avant la fin de sa journée. */
internal object Migration11To12 : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `moments` ADD COLUMN `after_midnight` INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * Version 13 : les informations de l'original. Les photos et vidéos déjà là ont été copiées sans elles :
 * elles seules sont à compléter.
 */
internal object Migration12To13 : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE `media_info` (`file` TEXT NOT NULL, `fields` TEXT NOT NULL, PRIMARY KEY(`file`))")
        listOf("photos", "period_photos").forEach { table ->
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `to_complete` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE `$table` SET `to_complete` = 1")
        }
    }
}

/** Version 14 : où en est la recherche des originaux pour les anciennes copies. */
internal object Migration13To14 : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE `media_search` (`file` TEXT NOT NULL, `state` TEXT NOT NULL, `candidates` TEXT NOT NULL, PRIMARY KEY(`file`))")
    }
}

/** Version 15 : pourquoi l'original d'une photo n'a pas été trouvé. */
internal object Migration14To15 : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `media_search` ADD COLUMN `reason` TEXT")
    }
}

/** Version 16 : le lieu des notes, celui des photos et vidéos, les noms donnés à des endroits et les adresses trouvées. */
internal object Migration15To16 : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val noted = "`latitude` REAL, `longitude` REAL, `accuracy` REAL, `source` TEXT NOT NULL"
        db.execSQL(
            "CREATE TABLE `day_places` (`date` TEXT NOT NULL, $noted, PRIMARY KEY(`date`), " +
                "FOREIGN KEY(`date`) REFERENCES `days`(`date`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL(
            "CREATE TABLE `moment_places` (`moment_id` INTEGER NOT NULL, $noted, PRIMARY KEY(`moment_id`), " +
                "FOREIGN KEY(`moment_id`) REFERENCES `moments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL("CREATE TABLE `media_places` (`file` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, PRIMARY KEY(`file`))")
        db.execSQL("CREATE TABLE `place_names` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL)")
        db.execSQL("CREATE TABLE `addresses` (`spot` TEXT NOT NULL, `text` TEXT NOT NULL, `source` TEXT NOT NULL, `found_on` TEXT NOT NULL, PRIMARY KEY(`spot`))")
    }
}

/** Version 17 : les rapports d'année écrits par une IA. */
internal object Migration16To17 : Migration(16, 17) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE `year_reports` (`year` INTEGER NOT NULL, `text` TEXT NOT NULL, `author` TEXT NOT NULL, `written_on` TEXT NOT NULL, " +
                "`edited` INTEGER NOT NULL, PRIMARY KEY(`year`))",
        )
    }
}

/** Version 18 : une photo peut appartenir à un moment de sa journée. */
internal object Migration17To18 : Migration(17, 18) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `photos` ADD COLUMN `moment_id` INTEGER REFERENCES `moments`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL")
        db.execSQL("CREATE INDEX `index_photos_moment_id` ON `photos` (`moment_id`)")
    }
}

/**
 * Version 19 : tags des moments, des photos et des vidéos, par qui chaque tag a été posé, et les passages de « Créer tous les tags ».
 * Les tags déjà là sont ceux de la personne.
 */
internal object Migration18To19 : Migration(18, 19) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `tags` ADD COLUMN `run_id` INTEGER")
        listOf("day_tags", "period_tags").forEach { table ->
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `from_text` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `run_id` INTEGER")
        }
        fun link(column: String, parent: String) = "FOREIGN KEY(`$column`) REFERENCES $parent ON UPDATE NO ACTION ON DELETE CASCADE"
        db.execSQL(
            "CREATE TABLE `moment_tags` (`moment_id` INTEGER NOT NULL, `tag_id` INTEGER NOT NULL, `from_text` INTEGER NOT NULL DEFAULT 0, `run_id` INTEGER, " +
                "PRIMARY KEY(`moment_id`, `tag_id`), ${link("moment_id", "`moments`(`id`)")}, ${link("tag_id", "`tags`(`id`)")})",
        )
        db.execSQL("CREATE TABLE `media_tags` (`file` TEXT NOT NULL, `tag_id` INTEGER NOT NULL, `run_id` INTEGER, PRIMARY KEY(`file`, `tag_id`), ${link("tag_id", "`tags`(`id`)")})")
        listOf("moment_tags", "media_tags").forEach { db.execSQL("CREATE INDEX `index_${it}_tag_id` ON `$it` (`tag_id`)") }
        val refusal = "`key` TEXT NOT NULL, `evidence` TEXT NOT NULL"
        db.execSQL(
            "CREATE TABLE `moment_tag_refusals` (`moment_id` INTEGER NOT NULL, $refusal, PRIMARY KEY(`moment_id`, `key`, `evidence`), ${link("moment_id", "`moments`(`id`)")})",
        )
        db.execSQL("CREATE TABLE `media_tag_refusals` (`file` TEXT NOT NULL, $refusal, PRIMARY KEY(`file`, `key`, `evidence`))")
        db.execSQL("CREATE TABLE `tag_runs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `started` TEXT NOT NULL, `with_ai` INTEGER NOT NULL, `finished` INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE `tag_run_done` (`run_id` INTEGER NOT NULL, `target` TEXT NOT NULL, PRIMARY KEY(`run_id`, `target`), ${link("run_id", "`tag_runs`(`id`)")})")
        db.execSQL(
            "CREATE TABLE `tag_proposals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `run_id` INTEGER NOT NULL, `name` TEXT NOT NULL, `key` TEXT NOT NULL, " +
                "`sure` INTEGER NOT NULL, `evidence` TEXT NOT NULL, `date` TEXT, `moment_id` INTEGER, `period_id` INTEGER, `file` TEXT, " +
                "${link("run_id", "`tag_runs`(`id`)")}, ${link("date", "`days`(`date`)")}, ${link("moment_id", "`moments`(`id`)")}, ${link("period_id", "`periods`(`id`)")})",
        )
        listOf("run_id", "date", "moment_id", "period_id", "key").forEach { db.execSQL("CREATE INDEX `index_tag_proposals_$it` ON `tag_proposals` (`$it`)") }
        // Mot pour mot les requêtes de TaggedDayView et PeriodMediaTagView : Room les compare.
        db.execSQL(
            "CREATE VIEW `tagged_days` AS SELECT date, tag_id FROM day_tags " +
                "UNION SELECT moments.date, tag_id FROM moment_tags JOIN moments ON moments.id = moment_id " +
                "UNION SELECT photos.date, tag_id FROM media_tags JOIN photos ON photos.file = media_tags.file",
        )
        db.execSQL("CREATE VIEW `period_media_tags` AS SELECT DISTINCT period_id, tag_id FROM media_tags JOIN period_photos ON period_photos.file = media_tags.file")
    }
}

/** Version 20 : un moment peut être mémorable sans que sa journée le soit. */
internal object Migration19To20 : Migration(19, 20) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `moments` ADD COLUMN `memorable` INTEGER NOT NULL DEFAULT 0")
    }
}

/** Version 21 : un récap peut être celui d'un mois, d'une année ou de tout. Ceux d'année gardent leur texte. */
internal object Migration20To21 : Migration(20, 21) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE `recaps` (`scope` TEXT NOT NULL, `text` TEXT NOT NULL, `author` TEXT NOT NULL, `written_on` TEXT NOT NULL, `edited` INTEGER NOT NULL, PRIMARY KEY(`scope`))")
        db.execSQL("INSERT INTO `recaps` SELECT CAST(`year` AS TEXT), `text`, `author`, `written_on`, `edited` FROM `year_reports`")
        db.execSQL("DROP TABLE `year_reports`")
    }
}
