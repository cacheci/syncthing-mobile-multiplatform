package moe.https.syncthing.core

import kotlin.time.Instant

data class SyncthingFolder(
    val id: String,
    val label: String?,
    val group: String,
    val path: String,
    val type: String,
    val paused: Boolean,
    val fsWatcherEnabled: Boolean,
    val rescanIntervalSeconds: Int,
    val pullOrder: NewFolderConfiguration.PullOrder,
    val blockIndexing: Boolean,
    val versioning: NewFolderConfiguration.Versioning,
    val versioningSupported: Boolean,
    val versioningFsPath: String,
    val versioningCleanoutDays: Int,
    val versioningKeep: Int,
    val versioningCleanupIntervalSeconds: Int,
    val versioningExternalCommand: String,
    val ignorePatterns: List<String>,
    val ignoreError: String?,
    val devices: List<FolderDeviceConfiguration>,
    val state: String,
    val localFiles: Long,
    val localBytes: Long,
    val needFiles: Long,
    val needBytes: Long,
    val pullErrors: Long,
    val lastScanAt: Instant? = null,
    val sharedDeviceNames: List<String> = emptyList(),
)

data class SyncthingPendingFolder(
    val id: String,
    val name: String,
    val sourceDeviceId: String,
    val sourceName: String,
    val detectedAt: String?,
)

data class FolderDeviceConfiguration(
    val deviceId: String,
    val encryptionPassword: String,
    val remoteFolderState: RemoteFolderState = RemoteFolderState.UNKNOWN,
)

enum class RemoteFolderState {
    UNKNOWN,
    NOT_SHARING,
    PAUSED,
    VALID,
}

data class NewFolderConfiguration(
    val folderId: String,
    val label: String,
    val group: String,
    val path: String,
    val versioning: Versioning,
    val updateVersioning: Boolean,
    val versioningFsPath: String,
    val versioningCleanoutDays: Int,
    val versioningKeep: Int,
    val versioningCleanupIntervalSeconds: Int,
    val versioningExternalCommand: String,
    val ignorePatterns: List<String>,
    val updateIgnorePatterns: Boolean,
    val fsWatcherEnabled: Boolean,
    val rescanIntervalSeconds: Int,
    val pullOrder: PullOrder,
    val blockIndexing: Boolean,
    val type: Type,
    val devices: List<FolderDeviceConfiguration>,
    val availableDeviceIds: Set<String>,
) {
    enum class Versioning {
        NONE, TRASHCAN, SIMPLE, STAGGERED, EXTERNAL,
    }

    enum class Type {
        SEND_RECEIVE,
        RECEIVE_ONLY,
        SEND_ONLY,
        RECEIVE_ENCRYPTED,
    }

    enum class PullOrder {
        RANDOM, ALPHABETIC, SMALLEST_FIRST, LARGEST_FIRST, OLDEST_FIRST, NEWEST_FIRST,
    }
}

data class FoldersSnapshot(
    val folders: List<SyncthingFolder>,
    val pendingFolders: List<SyncthingPendingFolder>,
)

fun defaultFolderPath(folderId: String): String =
    "~/syncfolders/${encodeFolderIdForPath(folderId)}"

fun encodeFolderIdForPath(folderId: String): String = buildString {
    folderId.forEach { character ->
        if (
            character in 'A'..'Z' ||
            character in 'a'..'z' ||
            character in '0'..'9' ||
            character == '_' ||
            character == '-'
        ) {
            append(character)
        } else {
            append("=u")
            append(character.code.toString(16).uppercase().padStart(4, '0'))
        }
    }
}

fun parseFolderLastScan(value: String?): Instant? =
    value?.takeIf(String::isNotBlank)?.let {
        runCatching { Instant.parse(it) }.getOrNull()
    }?.takeIf { it > Instant.fromEpochSeconds(0) }

fun resolveFolderSharedDeviceNames(
    devices: List<FolderDeviceConfiguration>,
    deviceNames: Map<String, String?>,
    localDeviceId: String,
): List<String> = devices
    .filterNot { it.deviceId == localDeviceId }
    .map { device -> deviceNames[device.deviceId]?.takeIf(String::isNotBlank) ?: device.deviceId }
