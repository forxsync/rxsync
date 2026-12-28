package org.rxsync.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Корутинная область на всё время жизни процесса: долгие операции (синхронизация,
 * архивирование), которые должны доработать, даже если экран закрыт.
 * [SupervisorJob] не даёт ошибке одной задачи отменить остальные.
 */
val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
