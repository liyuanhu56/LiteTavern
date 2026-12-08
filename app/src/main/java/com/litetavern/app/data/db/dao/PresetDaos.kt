package com.litetavern.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.litetavern.app.data.db.entity.PresetEntity
import com.litetavern.app.data.db.entity.PresetEntryEntity
import kotlinx.coroutines.flow.Flow

/** 预设读写。 */
@Dao
interface PresetDao {

    @Insert
    fun insertPreset(preset: PresetEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertEntries(entries: List<PresetEntryEntity>)

    @Query("SELECT * FROM presets ORDER BY createdAt DESC")
    fun observePresets(): Flow<List<PresetEntity>>

    @Query("SELECT * FROM preset_entries WHERE presetId = :presetId ORDER BY sortKey")
    fun entriesForPreset(presetId: Long): List<PresetEntryEntity>
}
