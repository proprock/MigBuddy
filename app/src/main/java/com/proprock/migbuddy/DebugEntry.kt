package com.proprock.migbuddy

/** A debug-only screen reachable from the passenger screen; release builds have none. */
data class DebugEntry(val label: String, val open: () -> Unit)
