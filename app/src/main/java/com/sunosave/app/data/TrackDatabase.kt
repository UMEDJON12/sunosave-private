package com.sunosave.app.data

import android.content.Context
import android.net.Uri
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.sunosave.app.TrackEntity
import kotlinx.coroutines.flow.Flow
import java.io.File

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<TrackEntity>>

    @Insert
    suspend fun insert(track: TrackEntity): Long

    @Delete
    suspend fun delete(track: TrackEntity)

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun findById(id: Long): TrackEntity?

    @Query("SELECT COUNT(*) FROM tracks WHERE coverPath = :path AND id != :id")
    suspend fun countOtherCoverReferences(path: String, id: Long): Int
}

@Database(entities = [TrackEntity::class], version = 1, exportSchema = false)
abstract class SunoDatabase : RoomDatabase() {
    abstract fun tracks(): TrackDao

    companion object {
        @Volatile
        private var instance: SunoDatabase? = null

        fun get(context: Context): SunoDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SunoDatabase::class.java,
                    "sunosave.db",
                ).build().also { instance = it }
            }
    }
}

data class DeleteResult(
    val filesDeleted: Boolean,
)

class TrackRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dao = SunoDatabase.get(appContext).tracks()

    val tracks: Flow<List<TrackEntity>> = dao.observeAll()

    suspend fun insert(track: TrackEntity): Long = dao.insert(track)

    suspend fun find(id: Long): TrackEntity? = dao.findById(id)

    suspend fun delete(track: TrackEntity, deleteFiles: Boolean): DeleteResult {
        var allFilesDeleted = true
        if (deleteFiles) {
            if (!deleteUri(track.audioUri)) allFilesDeleted = false
            track.txtUri?.let { if (!deleteUri(it)) allFilesDeleted = false }
            track.coverPath?.let { path ->
                val otherReferences = runCatching { dao.countOtherCoverReferences(path, track.id) }
                    .getOrDefault(1)
                if (otherReferences == 0) {
                    val cover = File(path)
                    if (cover.exists() && !cover.delete()) allFilesDeleted = false
                }
            }
        }
        dao.delete(track)
        return DeleteResult(filesDeleted = !deleteFiles || allFilesDeleted)
    }

    private fun deleteUri(value: String): Boolean {
        val uri = Uri.parse(value)
        return runCatching {
            when (uri.scheme) {
                "content" -> appContext.contentResolver.delete(uri, null, null) > 0
                "file" -> uri.path?.let { File(it).delete() } ?: true
                else -> true
            }
        }.getOrDefault(false)
    }
}
