package com.luminesway.infinityclinic.sync

/**
 * Why a sync stopped. Everything uploaded before it is kept, so the next one picks up from there.
 * In `core` (same package as the sync engine) because desktops report the last one to the server ([NodeTelemetry], A12).
 */
enum class SyncError {
    NETWORK, LOCAL_SESSION, REMOTE_SESSION, WRONG_PASSWORD, REJECTED,
    /** R-23: the remote server is plain http:// outside this computer (see isAllowedServerUrl); nothing is sent. */
    INSECURE,
    /** A06, R-12: the server needs a newer app (426); nothing more is sent. */
    CLIENT_OUTDATED,
}
