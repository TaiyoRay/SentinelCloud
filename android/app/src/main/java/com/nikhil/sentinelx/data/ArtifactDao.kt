package com.nikhil.sentinelx.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ArtifactDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertArtifact(artifact: ArtifactEntity)

    @Update
    suspend fun updateArtifact(artifact: ArtifactEntity)

    @Query("SELECT * FROM artifacts ORDER BY id DESC")
    fun getAllArtifacts(): Flow<List<ArtifactEntity>>

    @Query("SELECT * FROM artifacts")
    fun getAllArtifactsSync(): List<ArtifactEntity>

    /**
     * Finds an artifact colliding on the unique (label1, label2) index.
     *
     * insertArtifact uses OnConflictStrategy.REPLACE, which is DELETE+INSERT — so
     * saving a NEW artifact whose name and ID number match an existing one silently
     * destroys the original, images and all. The UI calls this first so it can ask
     * instead of quietly overwriting.
     */
    @Query("SELECT * FROM artifacts WHERE label1 = :label1 AND label2 = :label2 LIMIT 1")
    suspend fun findByLabels(label1: String, label2: String): ArtifactEntity?

    @Query("DELETE FROM artifacts")
    fun deleteAllSync()

    /** Sentinel Cloud's sync writer: removes the rows it is about to rewrite or drop. */
    @Query("DELETE FROM artifacts WHERE id IN (:ids)")
    fun deleteByIdsSync(ids: List<Int>)

    @Delete
    suspend fun deleteArtifact(artifact: ArtifactEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun importArtifactsSync(artifacts: List<ArtifactEntity>)
}