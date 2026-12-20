package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "build_records")
data class BuildRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectName: String,
    val repoFullName: String,
    val branch: String,
    val projectType: String,
    val signingMode: String,
    val buildVariant: String,
    val fileCount: Int,
    val runId: Long?,
    val status: String,
    val conclusion: String?,
    val htmlUrl: String?,
    val artifactId: Long?,
    val artifactName: String?,
    val localApkPath: String?,
    val apkSizeBytes: Long?,
    val apkSha256: String?,
    val errorMessage: String?,
    val createdAt: Long,
    val updatedAt: Long
)

@Dao
interface BuildRecordDao {
    @Query("SELECT * FROM build_records ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BuildRecordEntity>>

    @Query("SELECT * FROM build_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BuildRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: BuildRecordEntity): Long

    @Query(
        """
        UPDATE build_records SET
            runId = :runId,
            status = :status,
            conclusion = :conclusion,
            htmlUrl = :htmlUrl,
            artifactId = :artifactId,
            artifactName = :artifactName,
            errorMessage = :errorMessage,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateStatus(
        id: Long,
        runId: Long?,
        status: String,
        conclusion: String?,
        htmlUrl: String?,
        artifactId: Long?,
        artifactName: String?,
        errorMessage: String?,
        updatedAt: Long
    )

    @Query(
        """
        UPDATE build_records SET
            localApkPath = :localApkPath,
            apkSizeBytes = :apkSizeBytes,
            apkSha256 = :apkSha256,
            updatedAt = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateDownloadedApk(
        id: Long,
        localApkPath: String,
        apkSizeBytes: Long,
        apkSha256: String,
        updatedAt: Long
    )

    @Query("DELETE FROM build_records WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Database(entities = [BuildRecordEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun buildRecordDao(): BuildRecordDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "apkforge_builds.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
