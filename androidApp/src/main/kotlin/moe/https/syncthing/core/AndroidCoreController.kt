package moe.https.syncthing.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.StateFlow

class AndroidCoreController(
    context: Context,
    private val coreRuntime: CoreRuntime,
) : CoreController {
    private val applicationContext = context.applicationContext

    override val snapshot: StateFlow<CoreSnapshot> = coreRuntime.snapshot

    override val operationMessages = coreRuntime.operationMessages

    override fun consumeOperationMessage(message: PendingMessage<String>): Boolean =
        coreRuntime.consumeOperationMessage(message)

    override fun startCore() {
        val intent = Intent(applicationContext, SyncthingCoreService::class.java)
            .setAction(SyncthingCoreService.ACTION_START)
        ContextCompat.startForegroundService(applicationContext, intent)
    }

    override fun stopCore() {
        val intent = Intent(applicationContext, SyncthingCoreService::class.java)
            .setAction(SyncthingCoreService.ACTION_STOP)
        applicationContext.startService(intent)
    }

    override suspend fun selectCore(coreId: String) {
        coreRuntime.selectCore(coreId)
    }

    override suspend fun deleteCore(coreId: String) {
        coreRuntime.deleteCore(coreId)
    }

    override suspend fun importCore(sourceUri: String) {
        coreRuntime.importCore(Uri.parse(sourceUri))
    }
}
