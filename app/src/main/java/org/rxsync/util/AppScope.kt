package org.rxsync.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
