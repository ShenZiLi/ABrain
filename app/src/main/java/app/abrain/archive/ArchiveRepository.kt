package app.abrain.archive

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.abrain.memory.MemoryRepository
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
    private val database = Room.databaseBuilder(context, ArchiveDatabase::class.java, "archive.db")
        .openHelperFactory(SupportOpenHelperFactory(keys.database))
        .addMigrations(object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN kind TEXT NOT NULL DEFAULT 'listening'")
                db.execSQL(
                    """CREATE TABLE voice_lines (
                      sessionId TEXT NOT NULL, ordinal INTEGER NOT NULL, speaker TEXT NOT NULL,
                      text TEXT NOT NULL, interrupted INTEGER NOT NULL,
                      PRIMARY KEY (sessionId, ordinal),
                      FOREIGN KEY (sessionId) REFERENCES sessions(id) ON UPDATE NO ACTION ON DELETE NO ACTION
                    )""",
                )
            }
        })
        .addMigrations(object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE memory_sources (
                    id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, day TEXT NOT NULL, raw TEXT NOT NULL)""")
                db.execSQL("""CREATE TABLE memory_dimensions (
                    id TEXT NOT NULL PRIMARY KEY, profile TEXT NOT NULL, name TEXT NOT NULL,
                    mode TEXT NOT NULL, rulesMode TEXT NOT NULL, criteria TEXT NOT NULL)""")
                db.execSQL("""CREATE UNIQUE INDEX index_memory_dimensions_profile_name
                    ON memory_dimensions (profile, name)""")
                db.execSQL("""CREATE TABLE memory_revisions (
                    dimensionId TEXT NOT NULL, layer INTEGER NOT NULL, day TEXT NOT NULL,
                    version INTEGER NOT NULL, markdown TEXT NOT NULL, sourceRefs TEXT NOT NULL,
                    savedAt INTEGER NOT NULL, PRIMARY KEY (dimensionId, layer, day, version),
                    FOREIGN KEY (dimensionId) REFERENCES memory_dimensions(id)
                    ON UPDATE NO ACTION ON DELETE NO ACTION)""")
            }
        })
        .build()
    private val dao = database.archive()
    internal val memories = MemoryRepository(database)

    init {
        files.recover({ id -> dao.segments(id).mapTo(mutableSetOf()) { it.sequence } }) { segment ->
            if (dao.session(segment.sessionId) != null) dao.insertSegment(segment)
        }
        dao.markInterrupted()
    }

    fun start(id: String, kind: String = "listening") =
        dao.insertSession(Session(id, System.currentTimeMillis(), kind = kind))

    fun state(id: String, status: String, reason: String? = null) = dao.setState(id, status, reason)

    fun seal(segment: Segment, pcm: ByteArray) {
        files.seal(segment, pcm)
        dao.insertSegment(segment)
    }

    fun sessions() = dao.summaries()
    fun save(line: VoiceLine) = dao.insertVoiceLine(line)
    fun voiceLines(id: String) = dao.voiceLines(id)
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
