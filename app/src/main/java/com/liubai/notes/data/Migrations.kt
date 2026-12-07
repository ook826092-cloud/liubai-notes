package com.liubai.notes.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 1 → 2：加附件表。`notes` / `folders` 一列没动，老笔记原样留着。
 *
 * **不许用 `fallbackToDestructiveMigration`**——那会把用户写的笔记整个清掉。
 * 建表语句和 Room 自己生成的一模一样（含反引号和 NOT NULL），否则打开数据库时结构校验会不过。
 * in-memory 库不跑迁移，所以这段只能上真机验。
 */
val MIGRATION_1_2 =
    object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `attachments` (
                    `id` TEXT NOT NULL,
                    `noteId` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `size` INTEGER NOT NULL,
                    `refType` TEXT NOT NULL,
                    `refValue` TEXT NOT NULL,
                    `mime` TEXT NOT NULL,
                    `width` INTEGER NOT NULL,
                    `height` INTEGER NOT NULL,
                    `durationMs` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_attachments_noteId` ON `attachments` (`noteId`)")
        }
    }
