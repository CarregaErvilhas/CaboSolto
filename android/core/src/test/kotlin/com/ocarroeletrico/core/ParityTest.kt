package com.ocarroeletrico.core

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Compares missions() with volta.js on the same files. scripts/parity.mjs writes the
 * expected lines to core/build/parity/; without them the test is skipped.
 */
class ParityTest {
    private fun flat(s: String) = s.replace("\n", "\\n").replace("\r", "\\r")

    @Test fun `same places as volta js`() {
        val dir = File("build/parity")
        assumeTrue("run scripts/parity.mjs first", File(dir, "expected.txt").exists())
        val got = missions(File(dir, "sites.json").readText(), File(dir, "confirm.json").readText())
            .map { listOf(it.id, it.name ?: "", it.city ?: "", it.photo, it.maybe, it.asks.joinToString(",") { a -> "${a.id}:${a.text.size}:${a.lead}:${flat(a.hints.joinToString("|") { h -> h.pt + "/" + h.en })}" }, linksFor(it.id, false).page, linksFor(it.id, true).photo).joinToString("\t") }
        assertEquals(File(dir, "expected.txt").readLines(), got)
    }
}
