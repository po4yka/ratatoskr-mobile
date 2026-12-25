package com.ratatoskr.mobile.transfer

import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

class FileStagedArtifactSourceTest {
    private val directory: File = Files.createTempDirectory("ratatoskr-source").toFile()
    private val file = File(directory, "artifact-1").apply { writeBytes("abc".encodeToByteArray()) }
    private val source = FileStagedArtifactSource(file, "application/pdf")

    @AfterTest
    fun deleteFiles() {
        directory.deleteRecursively()
    }

    @Test
    fun metadata_is_measured_from_the_bytes() =
        runTest {
            assertEquals(
                TransferResult.Success(
                    StagedArtifactMetadata(
                        3,
                        "application/pdf",
                        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                    ),
                ),
                source.metadata(),
            )
        }

    @Test
    fun a_piece_is_read_at_its_offset() =
        runTest {
            assertContentEquals(
                "bc".encodeToByteArray(),
                assertIs<TransferResult.Success<ByteArray>>(source.read(1, 2)).value,
            )
        }

    @Test
    fun a_short_or_missing_copy_is_a_local_failure() =
        runTest {
            assertEquals(TransferResult.Failure(TransferFailure.LocalFile), source.read(1, 3))
            file.delete()
            assertEquals(TransferResult.Failure(TransferFailure.LocalFile), source.metadata())
        }
}
