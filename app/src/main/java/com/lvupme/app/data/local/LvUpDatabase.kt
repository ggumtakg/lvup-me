package com.lvupme.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SubjectEntity::class,
        CurriculumUnitEntity::class,
        LearningCardEntity::class,
        QuizQuestionEntity::class,
        ReviewStateEntity::class,
        AttemptLogEntity::class,
        ExamSessionEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class LvUpDatabase : RoomDatabase() {
    abstract fun subjectDao(): SubjectDao
    abstract fun curriculumDao(): CurriculumDao
    abstract fun cardDao(): CardDao
    abstract fun quizDao(): QuizDao
    abstract fun reviewDao(): ReviewDao
    abstract fun attemptDao(): AttemptDao
    abstract fun examDao(): ExamDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE exam_sessions ADD COLUMN wrongItemsJson TEXT NOT NULL DEFAULT '[]'"
                )
            }
        }

        @Volatile
        private var INSTANCE: LvUpDatabase? = null

        fun getInstance(context: Context): LvUpDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LvUpDatabase::class.java,
                    "lvupme.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
