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
        .addMigrations(object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE memory_sources ADD COLUMN importedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("""UPDATE memory_sources SET importedAt =
                    COALESCE(CAST(strftime('%s', day, 'utc') AS INTEGER) * 1000, 0) + rowid""")
            }
        })
        .addMigrations(object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE listening_lines (
                    sessionId TEXT NOT NULL, itemKey TEXT NOT NULL, offsetMs INTEGER NOT NULL,
                    text TEXT NOT NULL, status TEXT NOT NULL, PRIMARY KEY(sessionId, itemKey),
                    FOREIGN KEY(sessionId) REFERENCES sessions(id) ON UPDATE NO ACTION ON DELETE NO ACTION)""")
            }
        })
        .addMigrations(object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE listening_lines ADD COLUMN endMs INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE listening_lines ADD COLUMN wordsJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE listening_lines ADD COLUMN rawJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE listening_lines ADD COLUMN model TEXT NOT NULL DEFAULT ''")
                db.execSQL("""CREATE TABLE recognition_tasks (taskId TEXT NOT NULL PRIMARY KEY,
                    sessionId TEXT NOT NULL, model TEXT NOT NULL, optionsJson TEXT NOT NULL,
                    rawJson TEXT NOT NULL, duration INTEGER NOT NULL, inputTokens INTEGER NOT NULL,
                    outputTokens INTEGER NOT NULL, totalTokens INTEGER NOT NULL, finished INTEGER NOT NULL)""")
                db.execSQL("""CREATE TABLE listening_summaries (sessionId TEXT NOT NULL PRIMARY KEY,
                    markdown TEXT NOT NULL, status TEXT NOT NULL, error TEXT NOT NULL)""")
                db.execSQL("""CREATE TABLE imported_audio (sessionId TEXT NOT NULL PRIMARY KEY,
                    name TEXT NOT NULL, format TEXT NOT NULL)""")
            }
        })
        .addMigrations(object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val hasDecoded = db.query("PRAGMA table_info(imported_audio)").use { cursor ->
                    var found = false
                    while (cursor.moveToNext()) if (cursor.getString(cursor.getColumnIndexOrThrow("name")) == "decoded") found = true
                    found
                }
                if (!hasDecoded) db.execSQL("ALTER TABLE imported_audio ADD COLUMN decoded INTEGER NOT NULL DEFAULT 0")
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
    fun save(line: ListeningLine) = dao.saveListeningLine(line)
    fun listeningLines(id: String) = dao.listeningLines(id)
    fun save(task: RecognitionTask) = dao.saveTask(task)
    fun recognitionTasks(id: String) = dao.recognitionTasks(id)
    fun save(summary: ListeningSummary) {
        database.runInTransaction {
            if (dao.listeningLines(summary.sessionId).isNotEmpty()) dao.saveSummary(summary)
        }
    }
    fun summary(id: String) = dao.summary(id)
    fun observeSummary(id: String) = dao.observeSummary(id)
    fun save(audio: ImportedAudio) = dao.saveImport(audio)
    fun importedAudio(id: String) = dao.importedAudio(id)
    fun saveSource(id: String, input: java.io.InputStream) {
        require(java.util.UUID.fromString(id).toString() == id)
        val target = android.util.AtomicFile(File(root, "$id.source"))
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keys.audio)
        cipher.updateAAD(id.encodeToByteArray())
        val output = target.startWrite()
        try {
            output.write(cipher.iv)
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val size = input.read(buffer)
                if (size < 0) break
                cipher.update(buffer, 0, size)?.let { output.write(it) }
            }
            output.write(cipher.doFinal())
            target.finishWrite(output)
        } catch (failure: Exception) { target.failWrite(output); throw failure }
    }
    fun openSource(id: String): java.io.InputStream {
        require(java.util.UUID.fromString(id).toString() == id)
        val input = File(root, "$id.source").inputStream()
        try {
            val iv = input.readNBytes(12)
            require(iv.size == 12) { "原音频文件不完整。" }
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, keys.audio, javax.crypto.spec.GCMParameterSpec(128, iv))
            cipher.updateAAD(id.encodeToByteArray())
            return javax.crypto.CipherInputStream(input, cipher)
        } catch (failure: Exception) { input.close(); throw failure }
    }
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
