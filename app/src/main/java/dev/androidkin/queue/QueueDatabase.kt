package dev.androidkin.queue

import androidx.room.*
import kotlinx.coroutines.flow.Flow

object Stage {
    const val QUEUED = "Queued"
    const val ACTIVE = "Downloading"
    const val PAUSING = "Pausing"
    const val PAUSED = "Paused"
    const val UNPACK = "Extracting"
    const val PUBLISH = "Saving"
    const val HOST = "Open host"
    const val MIRROR = "Choose host"
    const val POLICY = "Choose extraction"
    const val COLLISION = "Name conflict"
    const val FOLDER = "Choose folder"
    const val ERROR = "Needs attention"
    const val CANCEL = "Cancel requested"
    const val CANCELED = "Canceled"
    const val READY = "Ready"

    fun isHistory(stage: String): Boolean = stage == READY || stage == CANCELED
}

@Entity(tableName = "jobs", indices = [Index(value = ["key"], unique = true)])
data class Job(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    val title: String,
    val console: String,
    val source: String,
    val release: String,
    val parts: String,
    val folder: String,
    val policy: String = "Automatic",
    val stage: String = Stage.QUEUED,
    val message: String = "",
    val part: Int = 0,
    val url: String = "",
    val browserUrl: String = "",
    val agent: String = "",
    val referer: String = "",
    val validator: String = "",
    val filename: String = "",
    val bytes: Long = 0,
    val total: Long = -1,
    val container: String = "",
    val selectedHost: String = "",
    val missing: String = "[]",
)

@Entity(tableName = "folders")
data class ConsoleFolder(
    @PrimaryKey val slug: String,
    val name: String,
    val uri: String,
    val policy: String,
)

@Dao
abstract class Jobs {
    @Query("SELECT * FROM jobs ORDER BY id DESC") abstract fun observe(): Flow<List<Job>>

    @Query("SELECT * FROM jobs ORDER BY id") abstract fun list(): List<Job>

    @Query("SELECT * FROM jobs WHERE id=:id") abstract fun get(id: Long): Job?

    @Query("SELECT * FROM jobs WHERE \u0060key\u0060=:key") abstract fun byKey(key: String): Job?

    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract fun insert(job: Job): Long

    @Update abstract fun update(job: Job)

    @Query("DELETE FROM jobs WHERE stage IN ('${Stage.READY}', '${Stage.CANCELED}')")
    abstract fun clearHistory()

    @Query("UPDATE jobs SET stage=:state, message=:msg WHERE id=:id")
    abstract fun stage(id: Long, state: String, msg: String)

    @Query("UPDATE jobs SET bytes=:bytes,total=:total WHERE id=:id")
    abstract fun progress(id: Long, bytes: Long, total: Long)

    @Query("UPDATE jobs SET validator=:tag,filename=:name WHERE id=:id")
    abstract fun headers(id: Long, tag: String, name: String)

    @Query("SELECT * FROM jobs WHERE stage='Queued' ORDER BY id LIMIT 1") abstract fun next(): Job?

    @Query(
        "SELECT count(*) FROM jobs WHERE stage IN ('Downloading','Pausing','Extracting','Saving')"
    )
    abstract fun active(): Int

    @Query(
        """
        UPDATE jobs SET stage=CASE WHEN stage='Pausing' THEN 'Paused' ELSE 'Queued' END
        WHERE stage IN ('Downloading','Pausing','Extracting','Saving')
    """
    )
    abstract fun recover()

    @Query("SELECT * FROM folders ORDER BY name") abstract fun folders(): Flow<List<ConsoleFolder>>

    @Query("SELECT * FROM folders WHERE slug=:slug")
    abstract fun folder(slug: String): ConsoleFolder?

    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract fun save(folder: ConsoleFolder)

    @Transaction
    open fun enqueue(job: Job): Long {
        val old = byKey(job.key)
        if (old == null) return insert(job)
        if (old.stage == Stage.CANCELED) update(job.copy(id = old.id))
        return old.id
    }

    @Transaction
    open fun claimNext(): Job? {
        if (active() != 0) return null
        return next()?.copy(stage = Stage.ACTIVE, message = "")?.also(::update)
    }
}

@Database(entities = [Job::class, ConsoleFolder::class], version = 1, exportSchema = false)
abstract class QueueDatabase : RoomDatabase() {
    abstract fun jobs(): Jobs
}
