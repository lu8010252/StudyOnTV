package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class LocalStoreAnalyticsTest {

    @Test
    fun inSpacedScopeMatchesWrongOnlyAndAllSemantics() {
        // spacedScope = "all" (wrongOnly = false): every studied question is in scope
        assertTrue(LocalStore.inSpacedScope(wrongOnly = false, lastCorrect = 1, answered = 5, correct = 5))
        assertTrue(LocalStore.inSpacedScope(wrongOnly = false, lastCorrect = -1, answered = 0, correct = 0))

        // spacedScope = "wrong_only" (wrongOnly = true):
        // Never missed (lastCorrect = 1, answered == correct) => excluded
        assertFalse(LocalStore.inSpacedScope(wrongOnly = true, lastCorrect = 1, answered = 5, correct = 5))
        // Unanswered flashcard-only without wrong => excluded
        assertFalse(LocalStore.inSpacedScope(wrongOnly = true, lastCorrect = -1, answered = 0, correct = 0))
        // Last answer was wrong => included
        assertTrue(LocalStore.inSpacedScope(wrongOnly = true, lastCorrect = 0, answered = 1, correct = 0))
        // Currently right, but has historical wrong (answered > correct) => included
        assertTrue(LocalStore.inSpacedScope(wrongOnly = true, lastCorrect = 1, answered = 3, correct = 2))
    }

    @Test
    fun resolveTimeZoneAndStartOfDayRespectPerChildZone() {
        val shanghai = LocalStore.resolveTimeZone("Asia/Shanghai")
        val newYork = LocalStore.resolveTimeZone("America/New_York")
        assertEquals("Asia/Shanghai", shanghai.id)
        assertEquals("America/New_York", newYork.id)

        // Invalid timezone falls back to device default rather than silently shifting to GMT
        assertEquals(TimeZone.getDefault().id, LocalStore.resolveTimeZone("Invalid/Zone_XYZ").id)
        assertEquals("UTC", LocalStore.resolveTimeZone("UTC").id)

        // 2026-06-15T18:00:00Z: Shanghai is 2026-06-16 02:00, New York is 2026-06-15 14:00
        val instantMs = 1781546400000L
        val shanghaiStart = LocalStore.startOfDayMillis(instantMs, shanghai)
        val nyStart = LocalStore.startOfDayMillis(instantMs, newYork)
        assertNotEquals(shanghaiStart, nyStart)
        // Shanghai midnight (2026-06-16 00:00+08 = 2026-06-15 16:00Z) is 12h after NY midnight (2026-06-15 00:00-04 = 2026-06-15 04:00Z)
        assertEquals(12L * 3600_000L, shanghaiStart - nyStart)
    }

    @Test
    fun questionOrderNewFirstPrioritizesUnansweredAndRespectsSpacedWrongOnly() {
        val nowMs = 1_700_000_000_000L
        val sql = buildQuestionOrderSql(
            nowMs = nowMs,
            spaced = true,
            spacedWrongOnly = true,
            sortBy = "random",
            wrongFirst = false,
            coverageFirst = true,
            newFirst = true
        )
        val newTier = "CASE WHEN COALESCE(stats.answered,0)=0 AND COALESCE(stats.presented,0)=0 THEN 0 WHEN COALESCE(stats.answered,0)=0 THEN 1 ELSE 2 END"
        val coverageTier = "CASE WHEN COALESCE(stats.correct,0)=0 THEN 0 ELSE 1 END"
        val spacedWrongDue = "progress.due_at<=$nowMs AND (stats.last_correct=0 OR COALESCE(stats.answered,0)>COALESCE(stats.correct,0))"

        val newIdx = sql.indexOf(newTier)
        val covIdx = sql.indexOf(coverageTier)
        val dueIdx = sql.indexOf(spacedWrongDue)
        assertTrue("newFirst tier missing: $sql", newIdx == 0)
        assertTrue("coverageFirst must follow newFirst: $sql", covIdx > newIdx)
        assertTrue("spaced wrong_only due clause must follow newFirst/coverageFirst: $sql", dueIdx > covIdx)

        val allSpaced = buildQuestionOrderSql(
            nowMs = nowMs,
            spaced = true,
            spacedWrongOnly = false,
            sortBy = "random",
            wrongFirst = false,
            coverageFirst = false,
            newFirst = false
        )
        assertTrue("spaced all mode should not restrict due_at to missed questions: $allSpaced", allSpaced.contains("CASE WHEN progress.due_at<=$nowMs THEN 0"))
        assertFalse(allSpaced.contains("COALESCE(stats.answered,0)>COALESCE(stats.correct,0)"))
    }
}
