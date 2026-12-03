package com.nikunj.gemmabuilder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedVisionFileTest {
    private val plain = MODEL_CATALOG.first { it.id == "qwen3.5-4b-gguf" }
    private val mtp = MODEL_CATALOG.first { it.id == "qwen3.5-4b-mtp-gguf" }

    @Test
    fun theTwoQwenDownloadsKeepSeparateFiles() {
        assertEquals(plain.sourceFileName.substringAfterLast('/'), mtp.sourceFileName)
        assertEquals(MODEL_CATALOG.size, MODEL_CATALOG.map { it.fileName }.toSet().size)
    }

    @Test
    fun photoSupportStaysWhileTheOtherModelIsKept() {
        assertTrue(sharesVisionFile(mtp) { it.id == plain.id })
        assertTrue(sharesVisionFile(plain) { it.id == mtp.id })
        assertFalse(sharesVisionFile(mtp) { false })
        assertFalse(sharesVisionFile(MODEL_CATALOG.first { it.id == "gemma-3-1b-gguf" }) { true })
    }
}
