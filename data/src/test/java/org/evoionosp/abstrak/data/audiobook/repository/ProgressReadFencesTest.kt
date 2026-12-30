package org.evoionosp.abstrak.data.audiobook.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressReadFencesTest {
    @Test
    fun `a book absence fences older replies but not later reads or other books`() {
        val fences = ProgressReadFences()
        fences.started(1L)
        fences.started(2L)
        fences.absent("dune", 2L)
        assertTrue(fences.rejects("dune", 1L))
        assertFalse(fences.rejects("dune", 2L))
        assertFalse(fences.rejects("emma", 1L))
    }

    @Test
    fun `a bulk absence fences unknown books but not the records it contains`() {
        val fences = ProgressReadFences()
        fences.started(1L)
        fences.started(2L)
        fences.bulkAbsence(setOf("emma"), 2L)
        assertTrue(fences.rejects("dune", 1L))
        assertFalse(fences.rejects("emma", 1L))
        assertFalse(fences.rejects("dune", 3L))
    }

    @Test
    fun `fences remain until the last older read ends then are discarded`() {
        val fences = ProgressReadFences()
        fences.started(1L)
        fences.started(2L)
        fences.absent("dune", 2L)
        fences.bulkAbsence(emptySet(), 2L)
        fences.finished(2L)
        assertTrue(fences.rejects("dune", 1L))
        assertTrue(fences.rejects("emma", 1L))
        fences.finished(1L)
        assertFalse(fences.rejects("dune", 1L))
        assertFalse(fences.rejects("emma", 1L))
    }

    @Test
    fun `an absence with no older reads retains no fence`() {
        val fences = ProgressReadFences()
        fences.started(2L)
        fences.absent("dune", 2L)
        fences.bulkAbsence(emptySet(), 2L)
        assertFalse(fences.rejects("dune", 1L))
        assertFalse(fences.rejects("emma", 1L))
    }

    @Test
    fun `an earlier absence cannot weaken a later one`() {
        val fences = ProgressReadFences()
        fences.started(1L)
        fences.started(2L)
        fences.started(3L)
        fences.absent("dune", 3L)
        fences.absent("dune", 2L)
        assertTrue(fences.rejects("dune", 2L))
    }

    @Test
    fun `the bulk observation keeps its own copy of the present ids`() {
        val fences = ProgressReadFences()
        fences.started(1L)
        fences.started(2L)
        val present = mutableSetOf("emma")
        fences.bulkAbsence(present, 2L)
        present.clear()
        assertFalse(fences.rejects("emma", 1L))
        assertTrue(fences.rejects("dune", 1L))
    }
}
