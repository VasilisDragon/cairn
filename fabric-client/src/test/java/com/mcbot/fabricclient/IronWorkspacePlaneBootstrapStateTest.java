package com.mcbot.fabricclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class IronWorkspacePlaneBootstrapStateTest {
    @Test
    void permitsOneComputationAndOnePhysicalAttemptPerWorkspaceSessionAndEpoch() {
        IronWorkspacePlaneBootstrapState state = new IronWorkspacePlaneBootstrapState();
        IronWorkspacePlaneBootstrapState.Key key = key("workspace-a", 7L, 3);

        assertTrue(state.beginComputation(key));
        assertFalse(state.beginComputation(key("workspace-a", 7L, 3)));
        assertTrue(state.recordDuplicateSuppression(key));
        assertFalse(state.recordDuplicateSuppression(key));
        assertTrue(state.beginPhysicalAttempt(key));
        assertFalse(state.beginPhysicalAttempt(key("workspace-a", 6L, 3)));
        assertFalse(state.beginPhysicalAttempt(key));
        assertEquals(IronWorkspacePlaneBootstrapState.Admission.COMPUTATION_USED,
            state.computationAdmission(key));
        assertEquals(IronWorkspacePlaneBootstrapState.Admission.ATTEMPT_USED,
            state.physicalAttemptAdmission(key));
    }

    @Test
    void newWorkspaceSessionOrEpochReceivesAFreshAllowance() {
        IronWorkspacePlaneBootstrapState state = new IronWorkspacePlaneBootstrapState();
        assertTrue(state.beginComputation(key("workspace-a", 7L, 3)));
        assertTrue(state.beginComputation(key("workspace-a", 7L, 4)));
        assertTrue(state.recordDuplicateSuppression(key("workspace-a", 7L, 4)));
        assertTrue(state.beginPhysicalAttempt(key("workspace-a", 7L, 4)));
        assertTrue(state.beginComputation(key("workspace-a", 8L, 4)));
        assertTrue(state.beginComputation(key("workspace-b", 8L, 4)));
    }

    @Test
    void workBaselineIsScopedToWorkspaceSessionAndEpoch() {
        IronWorkspacePlaneBootstrapState state = new IronWorkspacePlaneBootstrapState();
        IronWorkspacePlaneBootstrapState.Key epochThree = key("workspace-a", 7L, 3);

        assertTrue(state.observeWorkBaseline(epochThree, 12, 40));
        assertFalse(state.workOccurredSinceBaseline(epochThree, 12, 40));
        assertTrue(state.workOccurredSinceBaseline(epochThree, 13, 40));
        assertTrue(state.workOccurredSinceBaseline(epochThree, 12, 41));

        IronWorkspacePlaneBootstrapState.Key epochFour = key("workspace-a", 7L, 4);
        assertTrue(state.observeWorkBaseline(epochFour, 13, 0));
        assertFalse(state.workOccurredSinceBaseline(epochFour, 13, 0),
            "lanes retained from an earlier epoch are the new epoch baseline");
        assertTrue(state.workOccurredSinceBaseline(epochFour, 14, 0));
    }

    @Test
    void invalidWorkObservationCannotResetAConsumedBaseline() {
        IronWorkspacePlaneBootstrapState state = new IronWorkspacePlaneBootstrapState();
        IronWorkspacePlaneBootstrapState.Key key = key("workspace-a", 7L, 3);
        assertTrue(state.observeWorkBaseline(key, 4, 0));
        assertFalse(state.observeWorkBaseline(key, -1, 0));
        assertTrue(state.workOccurredSinceBaseline(key, 5, 0));
    }

    @Test
    void invalidIdentityFailsClosedAndRequiresComputationBeforeAttempt() {
        IronWorkspacePlaneBootstrapState state = new IronWorkspacePlaneBootstrapState();
        assertFalse(state.beginComputation(key("", 1L, 1)));
        assertFalse(state.beginComputation(key("workspace", -1L, 1)));
        assertFalse(state.beginComputation(key("workspace", 1L, 0)));
        assertFalse(state.beginPhysicalAttempt(key("workspace", 1L, 1)));
        assertEquals(IronWorkspacePlaneBootstrapState.Admission.INVALID,
            state.physicalAttemptAdmission(key("workspace", 1L, 1)));

        assertTrue(state.beginComputation(key("workspace", 1L, 1)));
        assertFalse(state.beginComputation(key("", 1L, 1)));
        assertFalse(state.beginComputation(key("workspace", 1L, 1)),
            "an invalid observation must not clear and reopen a consumed allowance");
    }

    private static IronWorkspacePlaneBootstrapState.Key key(String id, long session, int epoch) {
        return new IronWorkspacePlaneBootstrapState.Key(id, session, epoch);
    }
}
