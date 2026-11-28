package app.abrain.archive

import java.io.File
import java.util.UUID
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EncryptedAudioFilesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun roundTripAndRejectTamperedPcm() {
        val dir = temporary.newFolder()
        val archive = EncryptedAudioFiles(dir, SecretKeySpec(ByteArray(32), "AES"))
        val segment = Segment(UUID.randomUUID().toString(), 0, 550, 80_000)
        val pcm = ByteArray(160_000) { it.toByte() }
        archive.seal(segment, pcm)
        assertArrayEquals(pcm, archive.read(segment))

        val file = dir.listFiles()!!.single()
        val bytes = file.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertThrows(Exception::class.java) { archive.read(segment) }
    }

    @Test
    fun recoveryAttachesOnlyValidUnindexedChunks() {
        val dir = temporary.newFolder()
        val archive = EncryptedAudioFiles(dir, SecretKeySpec(ByteArray(32), "AES"))
        val segment = Segment(UUID.randomUUID().toString(), 0, 0, 80)
        val orphan = segment.copy(sequence = 1, startMs = 5)
        archive.seal(segment, ByteArray(160))
        archive.seal(orphan, ByteArray(160))
        File(dir, "${segment.sessionId}_2.pcm").writeBytes(ByteArray(200))
        val partial = File(dir, "${segment.sessionId}_3.pcm.part").apply { writeText("unfinished") }
        val indexed = mutableSetOf(0)
        val restored = mutableListOf<Segment>()
        repeat(2) {
            archive.recover({ indexed }) { restored.add(it); indexed.add(it.sequence) }
        }
        assertEquals(listOf(orphan), restored)
        assertFalse(partial.exists())
    }
}
