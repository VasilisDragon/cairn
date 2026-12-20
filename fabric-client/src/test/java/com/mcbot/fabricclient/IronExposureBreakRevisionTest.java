package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class IronExposureBreakRevisionTest {
    @Test
    void everyVerifiedRemovalAdvancesOneSharedRevision() {
        IronExposureBreakRevision revision = new IronExposureBreakRevision();

        assertEquals(0L, revision.value());
        assertEquals(1L, revision.recordVerifiedRemoval());
        assertEquals(2L, revision.recordVerifiedRemoval());
        assertTrue(revision.changedSince(1L));
        assertFalse(revision.changedSince(2L));
    }
}
