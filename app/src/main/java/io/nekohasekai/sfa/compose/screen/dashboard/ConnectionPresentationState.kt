package io.nekohasekai.sfa.compose.screen.dashboard

import io.nekohasekai.sfa.constant.Status

/** What the Home screen can truthfully say about a local VPN session. */
enum class ConnectionPresentationState {
    Disconnected,
    Connecting,
    Connected,
    Switching,
    Disconnecting,
}

/** URL tests are supplementary evidence, separate from the VPN lifecycle. */
enum class ConnectionReachability {
    Unknown,
    Checking,
    Reachable,
}

internal fun connectionReachability(
    canProbe: Boolean,
    delayMillis: Int?,
    timedOut: Boolean,
): ConnectionReachability = when {
    !canProbe -> ConnectionReachability.Unknown
    (delayMillis ?: 0) > 0 -> ConnectionReachability.Reachable
    timedOut -> ConnectionReachability.Unknown
    else -> ConnectionReachability.Checking
}

internal fun connectionPresentationState(
    serviceStatus: Status,
    isSwitchingServer: Boolean,
): ConnectionPresentationState = when (serviceStatus) {
    Status.Stopped -> ConnectionPresentationState.Disconnected
    Status.Starting -> ConnectionPresentationState.Connecting
    Status.Stopping -> ConnectionPresentationState.Disconnecting
    Status.Started -> if (isSwitchingServer) ConnectionPresentationState.Switching else ConnectionPresentationState.Connected
}
