package io.nekohasekai.sfa.compose.screen.dashboard

import io.nekohasekai.sfa.constant.Status
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionPresentationStateTest {
    @Test
    fun profileServerWithoutLiveGroupDoesNotLeaveHomeChecking() {
        assertEquals(ConnectionReachability.Unknown, connectionReachability(false, null, false))
        assertEquals(
            ConnectionPresentationState.Connected,
            connectionPresentationState(Status.Started, false),
        )
    }

    @Test
    fun latePositiveSampleConfirmsAccessWithoutReportingFailureAtTheDeadline() {
        assertEquals(ConnectionReachability.Checking, connectionReachability(true, 0, false))
        assertEquals(ConnectionReachability.Unknown, connectionReachability(true, 0, true))
        assertEquals(ConnectionReachability.Reachable, connectionReachability(true, 42, true))
    }

    @Test
    fun lifecycleStatesHaveTruthfulPresentation() {
        assertEquals(ConnectionPresentationState.Disconnected, connectionPresentationState(Status.Stopped, false))
        assertEquals(ConnectionPresentationState.Connecting, connectionPresentationState(Status.Starting, false))
        assertEquals(ConnectionPresentationState.Disconnecting, connectionPresentationState(Status.Stopping, false))
    }

    @Test
    fun startedServiceIsShownAsConnectedWithoutWaitingForAProbe() {
        assertEquals(ConnectionPresentationState.Connected, connectionPresentationState(Status.Started, false))
    }

    @Test
    fun confirmedLifecycleStillShowsServerSwitchInProgress() {
        assertEquals(ConnectionPresentationState.Switching, connectionPresentationState(Status.Started, true))
    }
}
