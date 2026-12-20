package com.mcbot.fabricclient;

/** A verified removal invalidates cached route geometry even if the player did not move. */
final class IronExposureBreakRevision {
    private long revision;

    long value() {
        return revision;
    }

    long recordVerifiedRemoval() {
        if (revision < Long.MAX_VALUE) {
            revision++;
        }
        return revision;
    }

    boolean changedSince(long observedRevision) {
        return observedRevision != revision;
    }
}
