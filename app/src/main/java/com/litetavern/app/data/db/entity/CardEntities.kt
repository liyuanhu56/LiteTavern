package com.litetavern.app.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 角色卡主表：一次导入对应一行，大文本资产以文件路径外置。
 *
 * 基准工作负载为 14MB PNG（10.7MB JSON / 707 条世界书），
 * 字段仅保留提示词组装必需项，其余原始 JSON 落盘不进表。
 */
@Entity(tableName = "cards")
data class CardEntity(
    /** 自增主键 */
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** 卡名（chara JSON 的 data.name） */
    val name: String = "",
    /** 卡片规范（chara_card_v2 / v3） */
    val spec: String = "",
    val specVersion: String = "",
    /** 立绘 WebP 的 filesDir 相对路径，导入时降采样生成 */
    val avatarPath: String = "",
    val description: String = "",
    val personality: String = "",
    val scenario: String = "",
    val firstMes: String = "",
    /** 酒馆助手脚本解包目录（filesDir 相对路径），M3 启用 */
    val scriptDir: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

/**
 * 世界书条目表：一张卡可达 700+ 条，按 cardId 建索引。
 */
@Entity(
    tableName = "card_entries",
    indices = [Index("cardId"), Index(value = ["cardId", "comment"])],
)
data class CardEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long = 0,
    /** 条目名（comment），图鉴浏览与分组依赖此字段 */
    val comment: String = "",
    val content: String = "",
    /** 主关键词，换行分隔（对应 ST keys） */
    val keys: String = "",
    /** 次关键词，换行分隔（对应 ST secondary_keys） */
    val secondaryKeys: String = "",
    /** 常驻条目不走关键词激活 */
    val constant: Boolean = false,
    val enabled: Boolean = true,
    /**
     * 三态生效模式：
     * - 0 自动（导入默认）：蓝灯→开、绿灯→关键词，保持原卡行为；
     * - 1 开：无条件注入（蓝灯进前缀、绿灯也直接沉尾段）；
     * - 2 关键词：命中关键词才注入；
     * - 3 关：完全不进提示词。
     */
    val overrideState: Int = 0,
    /** 插入位置，取值语义对齐 ST position */
    val position: Int = 0,
    /** 深度注入深度（position=4 时生效），沉底排序使用 */
    val depth: Int = 4,
    val sortKey: Int = 0,
)

/**
 * 正则脚本表：展示型与源码型都在此登记，语义对齐 ST regex_scripts。
 */
@Entity(tableName = "card_regex", indices = [Index("cardId")])
data class CardRegexEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long = 0,
    val scriptName: String = "",
    val findRegex: String = "",
    val replaceString: String = "",
    /** 生效位置集合的逗号串：1 用户输入 2 AI 输出 3 斜杠命令 5 世界书 */
    val placement: String = "",
    /** 仅作用于展示层（markdown 渲染前） */
    val markdownOnly: Boolean = false,
    /** 仅作用于提示词层 */
    val promptOnly: Boolean = false,
    val minDepth: Int = -1,
    val maxDepth: Int = -1,
    val sortKey: Int = 0,
)

/**
 * 酒馆助手脚本登记表：脚本原文落 filesDir，表内只存路径与校验和。
 */
@Entity(tableName = "card_scripts", indices = [Index("cardId")])
data class CardScriptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long = 0,
    /** 脚本名（堕天终端 / 对话流 / MVU 框架等） */
    val name: String = "",
    val enabled: Boolean = true,
    /** 解包后 JS 的 filesDir 相对路径 */
    val codePath: String = "",
    /** 解包后内容 SHA-256，宿主启动时校验缓存 */
    val codeSha256: String = "",
    /** 解压后字符数，供宿主决策加载策略 */
    val codeChars: Long = 0,
    val sortKey: Int = 0,
)
