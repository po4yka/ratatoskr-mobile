package com.ratatoskr.mobile.transfer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class UploadPlanTest {
    @Test
    fun declaration_derives_exact_chunk_lengths() {
        val plan = assertIs<TransferResult.Success<UploadPlan>>(UploadPlan.create(100_000, 65_536)).value

        assertEquals(2, plan.chunkCount)
        assertEquals(65_536, plan.chunkLength(0))
        assertEquals(34_464, plan.chunkLength(1))
        assertEquals(null, plan.chunkLength(2))
    }

    @Test
    fun sizes_that_the_contract_excludes_have_no_plan() {
        listOf(0L to 65_536, 1L to 65_535, 1L to 16_777_217, 655_360_001L to 65_536).forEach { (size, chunk) ->
            assertEquals(
                TransferFailure.InvalidDeclaration,
                assertIs<TransferResult.Failure>(UploadPlan.create(size, chunk)).reason,
            )
        }
    }
}
