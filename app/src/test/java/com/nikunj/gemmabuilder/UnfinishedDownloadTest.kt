package com.nikunj.gemmabuilder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnfinishedDownloadTest {
    @Test
    fun onlyPartFilesAreListedBiggestFirstWithTheirModelWhenKnown() {
        val known = MODEL_CATALOG.first { !it.hidden }
        val items = unfinishedDownloads(
            listOf("finished.gguf" to 900L, "${known.fileName}.part" to 10L, "orphan.gguf.part" to 500L, "x.syscache.ab" to 1L)
        ) { name -> MODEL_CATALOG.firstOrNull { it.fileName == name } }
        assertEquals(listOf("orphan.gguf", known.fileName), items.map { it.fileName })
        assertNull(items[0].model)
        assertEquals(known.id, items[1].model?.id)
    }
}
