package com.nikunj.gemmabuilder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HfMtpNameTest {
    @Test
    fun mtpRepositoriesKeepTheirFilesApart() {
        assertEquals("Qwen3.5-4B-Q4_0-MTP.gguf", hfLocalName("unsloth/Qwen3.5-4B-MTP-GGUF", "Qwen3.5-4B-Q4_0.gguf"))
        assertEquals("Qwen3.5-4B-Q4_0.gguf", hfLocalName("unsloth/Qwen3.5-4B-GGUF", "Qwen3.5-4B-Q4_0.gguf"))
        assertEquals("model-mtp.gguf", hfLocalName("someone/model-MTP-GGUF", "sub/model-mtp.gguf"))
    }

    @Test
    fun separateDraftersAreNotOfferedAsModels() {
        assertTrue(isDrafterFile("mtp-gemma-4-E2B-it.gguf"))
        assertTrue(isDrafterFile("MTP/mtp-gemma-4-E2B-it-Q8_0.gguf"))
        assertFalse(isDrafterFile("Ternary-Bonsai-2.5-27B-PTQ1_0-mtp.gguf"))
    }
}
