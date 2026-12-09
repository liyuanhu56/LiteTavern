package com.litetavern.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.litetavern.app.data.db.dao.CardDao
import com.litetavern.app.data.db.dao.ChatDao
import com.litetavern.app.data.db.dao.EmbeddingDao
import com.litetavern.app.data.db.dao.PresetDao
import com.litetavern.app.data.db.dao.VariableDao
import com.litetavern.app.data.db.entity.CardEntity
import com.litetavern.app.data.db.entity.CardEntryEntity
import com.litetavern.app.data.db.entity.CardRegexEntity
import com.litetavern.app.data.db.entity.CardScriptEntity
import com.litetavern.app.data.db.entity.ChatEntity
import com.litetavern.app.data.db.entity.ChatVariableEntity
import com.litetavern.app.data.db.entity.EntryEmbeddingEntity
import com.litetavern.app.data.db.entity.MessageEntity
import com.litetavern.app.data.db.entity.PresetEntity
import com.litetavern.app.data.db.entity.PresetEntryEntity

/**
 * 主数据库：主进程与 :core 进程各自打开同一文件，写事务由 SQLite 串行化。
 *
 * M2 起大卡导入迁移到 :core 进程后，通过 ContentProvider 暴露跨进程写入口。
 */
@Database(
    entities = [
        CardEntity::class,
        CardEntryEntity::class,
        CardRegexEntity::class,
        CardScriptEntity::class,
        ChatEntity::class,
        MessageEntity::class,
        ChatVariableEntity::class,
        EntryEmbeddingEntity::class,
        PresetEntity::class,
        PresetEntryEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun cardDao(): CardDao
    abstract fun chatDao(): ChatDao
    abstract fun variableDao(): VariableDao
    abstract fun embeddingDao(): EmbeddingDao
    abstract fun presetDao(): PresetDao

    companion object {

        @Volatile
        private var instance: AppDatabase? = null

        /** 双检索单例，进程内共享同一连接 */
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "litetavern.db",
            )
                // 增量迁移：只加列不清库，已导入的大卡与聊天记录保住
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                // 兜底：遇到未覆盖的结构变更才走破坏式重建
                .fallbackToDestructiveMigration()
                // M3：终端入口在主线程做少量按 id 同步查询（毫秒级），
                // 大卡导入与批处理全部在 :core 进程后台执行，不受此开关影响
                .allowMainThreadQueries()
                .build().also { instance = it }
        }

        /** v2→v3：消息表加续写提示词快照列 */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN promptTail TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v3→v4：世界书条目加三态覆盖位（0=跟随全局） */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE card_entries ADD COLUMN overrideState INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
