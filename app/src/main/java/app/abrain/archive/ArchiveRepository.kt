package app.abrain.archive

import android.content.Context
import androidx.room.Room
import java.io.File
import java.io.IOException
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

class ArchiveRepository private constructor(context: Context) {
    private val root = File(context.noBackupFilesDir, "archive").ensureDirectory()

    init {
        System.loadLibrary("sqlcipher")
    }

    private val keys = ArchiveKeys(root)
    private val files = EncryptedAudioFiles(File(root, "audio").ensureDirectory(), keys.audio)
    private val dao = Room.databaseBuilder(context, ArchiveDatabase::class.java, "archive.db")
        .openHelperFactory(SupportOpenHelperFactory(keys.database))
        .build()
        .archive()

    init {
        files.recover({ id -> dao.segments(id).mapTo(mutableSetOf()) { it.sequence } }) { segment ->
            if (dao.session(segment.sessionId) != null) dao.insertSegment(segment)
        }
        dao.markInterrupted()
    }

    fun start(id: String) = dao.insertSession(Session(id, System.currentTimeMillis()))

    fun state(id: String, status: String, reason: String? = null) = dao.setState(id, status, reason)

    fun seal(segment: Segment, pcm: ByteArray) {
        files.seal(segment, pcm)
        dao.insertSegment(segment)
    }

    fun sessions() = dao.summaries()
    fun segments(id: String) = dao.segments(id)
    fun read(segment: Segment) = files.read(segment)

    companion object {
        private var instance: ArchiveRepository? = null

        @Synchronized
        fun get(context: Context): ArchiveRepository =
            instance ?: ArchiveRepository(context.applicationContext).also { instance = it }
    }
}

private fun File.ensureDirectory(): File {
    if (!mkdirs() && !isDirectory) throw IOException("无法创建录音档案")
    return this
}
