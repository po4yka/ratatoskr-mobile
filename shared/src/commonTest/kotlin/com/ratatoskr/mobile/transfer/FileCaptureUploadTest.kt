package com.ratatoskr.mobile.transfer

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileCaptureUploadTest {
    private val server = FakeFileServer()
    private val source = MemoryArtifactSource()
    private var checkpoint: UploadCheckpoint? = null

    @Test
    fun a_file_goes_in_chunks_and_the_answer_is_its_operation() =
        runTest {
            assertEquals(TransferResult.Success(FILE_OPERATION_ID), send())

            val (declaration, key) = server.opened.single()
            assertEquals("key-1", key)
            assertEquals(FILE_SIZE, declaration.declaredSizeBytes)
            assertEquals("application/pdf", declaration.mediaType)
            assertEquals("sha256", declaration.digest.algorithm)
            assertEquals(listOf(0, 1, 2), server.sentChunks)
            assertEquals(listOf(1_048_576, 1_048_576, 1), source.reads)
        }

    @Test
    fun the_next_attempt_sends_only_what_the_server_misses() =
        runTest {
            server.failChunk = 1 to TransferFailure.Connectivity
            assertEquals(TransferResult.Failure(TransferFailure.Connectivity), send())
            assertEquals(setOf(0), checkpoint?.receivedChunks)
            assertEquals(0, server.finalizeCalls)
            server.failChunk = null

            assertEquals(TransferResult.Success(FILE_OPERATION_ID), send())

            assertEquals(1, server.opened.size)
            assertEquals(listOf(0, 1, 2), server.sentChunks)
        }

    @Test
    fun a_chunk_whose_answer_was_lost_is_not_sent_again() =
        runTest {
            server.failChunk = 1 to TransferFailure.Connectivity
            send()
            server.failChunk = null
            server.stored += 1

            send()

            assertEquals(listOf(0, 2), server.sentChunks)
        }

    @Test
    fun a_lost_acceptance_is_asked_for_again_without_a_new_upload() =
        runTest {
            server.loseFinalizeAnswer = true
            assertEquals(TransferResult.Failure(TransferFailure.Connectivity), send())

            assertEquals(TransferResult.Success(FILE_OPERATION_ID), send())

            assertEquals(1, server.opened.size)
            assertEquals(listOf(0, 1, 2), server.sentChunks)
        }

    @Test
    fun a_session_that_the_server_dropped_starts_again_with_the_same_key_and_file() =
        runTest {
            server.failChunk = 2 to TransferFailure.Connectivity
            send()
            server.failChunk = null
            server.dropSession()

            assertEquals(TransferResult.Success(FILE_OPERATION_ID), send())

            assertEquals(2, server.opened.size)
            assertEquals(server.opened[0], server.opened[1])
        }

    @Test
    fun a_session_that_disappears_on_the_way_waits_for_the_next_attempt() =
        runTest {
            server.beforeChunk = { if (it == 1) server.dropSession() }

            assertEquals(TransferResult.Failure(TransferFailure.SessionUnknown), send())
            assertEquals(1, server.opened.size)
        }

    @Test
    fun a_changed_copy_is_not_sent() =
        runTest {
            server.failChunk = 0 to TransferFailure.Connectivity
            send()
            source.digest = "2".repeat(64)

            assertEquals(TransferResult.Failure(TransferFailure.LocalFile), send())
            assertTrue(server.sentChunks.isEmpty())
        }

    @Test
    fun a_refused_declaration_sends_no_bytes_and_leaves_no_checkpoint() =
        runTest {
            server.failOpen = TransferFailure.StorageFull

            assertEquals(TransferResult.Failure(TransferFailure.StorageFull), send())
            assertNull(checkpoint)
            assertTrue(source.reads.isEmpty())
        }

    @Test
    fun a_stopped_upload_sends_no_finalize() =
        runTest {
            server.beforeChunk = { if (it == 1) throw CancellationException("stopped") }

            assertFailsWith<CancellationException> { send() }
            assertEquals(0, server.finalizeCalls)
        }

    private suspend fun send() =
        FileCaptureUpload(server).send("capture-1", "key-1", source, checkpoint) {
            checkpoint = it
            TransferResult.Success(Unit)
        }
}
