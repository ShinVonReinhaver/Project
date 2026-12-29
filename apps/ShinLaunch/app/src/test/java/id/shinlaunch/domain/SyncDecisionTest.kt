package id.shinlaunch.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncDecisionTest {
    @Test
    fun firstCloudBackupUploadsWhenNoRemoteFileExists() {
        assertEquals(SyncDecision.UPLOAD, SyncMath.decide(null, 0L, 0L, 0L))
    }

    @Test
    fun firstSyncWithExistingCloudFileRequiresUserChoice() {
        assertEquals(SyncDecision.CONFLICT, SyncMath.decide(100L, 0L, 0L, 0L))
    }

    @Test
    fun cloudOnlyChangesRequireDownloadConfirmation() {
        assertEquals(SyncDecision.DOWNLOAD, SyncMath.decide(200L, 100L, 100L, 100L))
    }

    @Test
    fun localOnlyChangesUpload() {
        assertEquals(SyncDecision.UPLOAD, SyncMath.decide(100L, 100L, 201L, 200L))
    }

    @Test
    fun simultaneousChangesRequireConflictResolution() {
        assertEquals(SyncDecision.CONFLICT, SyncMath.decide(201L, 100L, 201L, 200L))
    }

    @Test
    fun unchangedDataDoesNothing() {
        assertEquals(SyncDecision.NOTHING, SyncMath.decide(100L, 100L, 200L, 200L))
    }

    @Test
    fun invalidRfc3339TimestampFallsBackToZero() {
        assertEquals(0L, SyncMath.parseRfc3339("not-a-timestamp"))
    }
}
