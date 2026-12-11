package moe.https.syncthing.core

import at.favre.lib.crypto.bcrypt.BCrypt
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

internal class SyncthingRestClient(
    private val apiKey: String,
    private val baseUrl: () -> String = { DEFAULT_BASE_URL },
    private val openGuiConnection: (URL) -> HttpURLConnection = {
        it.openConnection() as HttpURLConnection
    },
    private val unixSocketPath: () -> String? = { null },
    private val onHttpError: (SyncthingRestException) -> Unit = {},
) {
    fun webLoginToken(): String? = try {
        request("/rest/auth/logintoken", "POST").getString("token")
    } catch (error: SyncthingRestException) {
        if (error.responseCode != 404) throw error
        null
    }

    fun ping(): Boolean = runCatching {
        pingChecked()
    }.getOrDefault(false)

    fun pingChecked(): Boolean {
        val response = request("/rest/system/ping").optString("ping")
        if (response != "pong") {
            throw LocalizedIOException(CoreMessage(CoreMessageKey.REST_PING_INVALID, response.takeIf(String::isNotBlank) ?: CoreMessage(CoreMessageKey.REST_PING_MISSING)))
        }
        return true
    }

    fun status(): RestStatus {
        val json = request("/rest/system/status")
        return RestStatus(
            uptimeSeconds = json.optLongOrNull("uptime"),
            allocatedBytes = json.optLongOrNull("alloc"),
            systemBytes = json.optLongOrNull("sys"),
            goroutines = json.optIntOrNull("goroutines"),
            myId = json.optString("myID").takeIf(String::isNotBlank),
            discoveryEnabled = json.optBoolean("discoveryEnabled", false),
            discoveryStatus = parseDiscoveryStatus(json.optJSONObject("discoveryStatus")),
            listenAddresses = parseListenAddresses(json.optJSONObject("connectionServiceStatus")),
        )
    }

    fun deviceName(deviceId: String): String? {
        val encodedDeviceId = encodePathSegment(deviceId)
        return request("/rest/config/devices/$encodedDeviceId")
            .optString("name")
            .takeIf(String::isNotBlank)
    }

    fun connectionTotals(): RestConnectionTotals {
        val response = request("/rest/system/connections")
        val total = response.optJSONObject("total")
        val connections = response.optJSONObject("connections")
        return RestConnectionTotals(
            receivedBytes = total?.optLongOrNull("inBytesTotal"),
            sentBytes = total?.optLongOrNull("outBytesTotal"),
            connectedDeviceIds = buildSet {
                val ids = connections?.keys() ?: return@buildSet
                while (ids.hasNext()) {
                    val id = ids.next()
                    if (connections.optJSONObject(id)?.optBoolean("connected") == true) add(id)
                }
            },
        )
    }

    fun completion(): RestCompletion {
        val response = request("/rest/db/completion")
        return RestCompletion(
            globalBytes = response.optLongOrNull("globalBytes"),
            percentage = response.optDouble("completion", Double.NaN)
                .takeIf(Double::isFinite)?.toInt()?.coerceIn(0, 100),
        )
    }

    fun remoteCompletion(deviceId: String): Int? =
        request("/rest/db/completion?device=${encodePathSegment(deviceId)}")
            .optDouble("completion", Double.NaN)
            .takeIf(Double::isFinite)?.toInt()?.coerceIn(0, 100)

    fun discoveryCache(): Map<String, List<String>> {
        val json = request("/rest/system/discovery")
        return buildMap {
            val keys = json.keys()
            while (keys.hasNext()) {
                val deviceId = keys.next()
                val addresses = readStringArray(json.optJSONArray(deviceId))
                if (addresses.isNotEmpty()) {
                    put(deviceId, addresses)
                }
            }
        }
    }

    fun configuredDevices(): List<RestDevice> {
        val array = requestArray("/rest/config/devices")
        return buildList {
            repeat(array.length()) { index ->
                val json = array.optJSONObject(index) ?: return@repeat
                val id = json.optString("deviceID").takeIf(String::isNotBlank) ?: return@repeat
                val addresses = json.optJSONArray("addresses")?.let { addressArray ->
                    buildList {
                        repeat(addressArray.length()) { addressIndex ->
                            addressArray.optString(addressIndex)
                                .takeIf(String::isNotBlank)
                                ?.let(::add)
                        }
                    }
                }.orEmpty()
                add(
                    RestDevice(
                        id = id,
                        name = json.optString("name").takeIf(String::isNotBlank),
                        addresses = addresses,
                        paused = json.optBoolean("paused", false),
                        group = json.optString("group"),
                        introducer = json.optBoolean("introducer", false),
                        autoAcceptFolders = json.optBoolean("autoAcceptFolders", false),
                        compression = when (json.optString("compression")) {
                            "always" -> NewDeviceConfiguration.Compression.ALL
                            "never" -> NewDeviceConfiguration.Compression.OFF
                            else -> NewDeviceConfiguration.Compression.METADATA
                        },
                        numConnections = json.optInt("numConnections", 0),
                        maxSendKiBPerSecond = json.optInt("maxSendKbps", 0),
                        maxReceiveKiBPerSecond = json.optInt("maxRecvKbps", 0),
                        untrusted = json.optBoolean("untrusted", false),
                    ),
                )
            }
        }
    }

    fun pendingDevices(): List<SyncthingPendingDevice> {
        val json = request("/rest/cluster/pending/devices")
        return buildList {
            val deviceIds = json.keys()
            while (deviceIds.hasNext()) {
                val deviceId = deviceIds.next()
                val pendingDevice = json.optJSONObject(deviceId) ?: continue
                add(
                    SyncthingPendingDevice(
                        id = deviceId,
                        name = pendingDevice.optString("name").takeIf(String::isNotBlank),
                        address = pendingDevice.optString("address").takeIf(String::isNotBlank),
                        detectedAt = pendingDevice.optString("time").takeIf(String::isNotBlank),
                    ),
                )
            }
        }.sortedByDescending { it.detectedAt.orEmpty() }
    }

    fun pendingFolders(): List<SyncthingPendingFolder> {
        val json = request("/rest/cluster/pending/folders")
        val deviceNames = configuredDevices().associate { device ->
            device.id to (device.name ?: device.id)
        }
        return buildList {
            val folderIds = json.keys()
            while (folderIds.hasNext()) {
                val folderId = folderIds.next()
                val offeredBy = json.optJSONObject(folderId)
                    ?.optJSONObject("offeredBy")
                    ?: continue
                val sourceDeviceIds = offeredBy.keys()
                while (sourceDeviceIds.hasNext()) {
                    val sourceDeviceId = sourceDeviceIds.next()
                    val offer = offeredBy.optJSONObject(sourceDeviceId) ?: continue
                    add(
                        SyncthingPendingFolder(
                            id = folderId,
                            name = offer.optString("label").ifBlank { folderId },
                            sourceDeviceId = sourceDeviceId,
                            sourceName = deviceNames[sourceDeviceId] ?: sourceDeviceId,
                            detectedAt = offer.optString("time").takeIf(String::isNotBlank),
                        ),
                    )
                }
            }
        }.sortedByDescending { it.detectedAt.orEmpty() }
    }

    fun deviceLastSeen(): Map<String, String> {
        val json = request("/rest/stats/device")
        return buildMap {
            val ids = json.keys()
            while (ids.hasNext()) {
                val id = ids.next()
                val lastSeen = json.optJSONObject(id)?.optString("lastSeen")
                if (!lastSeen.isNullOrBlank()) put(id, lastSeen)
            }
        }
    }

    fun folderLastScan(): Map<String, String> {
        val json = request("/rest/stats/folder")
        return buildMap {
            val ids = json.keys()
            while (ids.hasNext()) {
                val id = ids.next()
                val lastScan = json.optJSONObject(id)?.optString("lastScan")
                if (!lastScan.isNullOrBlank()) put(id, lastScan)
            }
        }
    }

    fun rescanFolder(folderId: String) {
        require(folderId.isNotBlank())
        requestFolderScan("/rest/db/scan?folder=${encodePathSegment(folderId)}")
    }

    fun rescanAllFolders() {
        requestFolderScan("/rest/db/scan")
    }

    private fun requestFolderScan(path: String) {
        try {
            // The endpoint returns only after the scan finishes.
            requestBody(
                path = path,
                method = "POST",
                readTimeoutMillis = SCAN_TIMEOUT_MILLIS,
            )
        } catch (error: SocketTimeoutException) {
            throw LocalizedIOException(CoreMessage(CoreMessageKey.FOLDER_SCAN_TIMEOUT), error)
        }
    }

    fun configuredFolders(): List<RestFolder> {
        val array = requestArray("/rest/config/folders")
        return buildList {
            repeat(array.length()) { index ->
                val json = array.optJSONObject(index) ?: return@repeat
                val id = json.optString("id").takeIf(String::isNotBlank) ?: return@repeat
                add(
                    RestFolder(
                        id = id,
                        label = json.optString("label").takeIf(String::isNotBlank),
                        group = json.optString("group"),
                        path = json.optString("path"),
                        type = json.optString("type", "sendreceive"),
                        paused = json.optBoolean("paused", false),
                        fsWatcherEnabled = json.optBoolean("fsWatcherEnabled", true),
                        rescanIntervalSeconds = json.optInt("rescanIntervalS", 3600),
                        pullOrder = parsePullOrder(json.optString("order", "random")),
                        blockIndexing = json.optBoolean("blockIndexing", true),
                        versioning = parseVersioning(json.optJSONObject("versioning")),
                        devices = parseFolderDevices(json.optJSONArray("devices")),
                    ),
                )
            }
        }
    }

    fun addFolder(configuration: NewFolderConfiguration) {
        val folder = request("/rest/config/defaults/folder")
        applyFolderConfiguration(folder, configuration)
        folder
            .put("path", configuration.path)
            .put("ignorePerms", true)
            .put("syncOwnership", false)
            .put("sendOwnership", false)
            .put("syncXattrs", false)
            .put("sendXattrs", false)
        requestBody(
            path = "/rest/config/folders",
            method = "POST",
            body = folder.toString(),
        )
    }

    fun updateFolder(configuration: NewFolderConfiguration) {
        val encodedFolderId = encodePathSegment(configuration.folderId)
        val folder = request("/rest/config/folders/$encodedFolderId")
        applyFolderConfiguration(folder, configuration)
        folder.put("path", configuration.path)
        requestBody(
            path = "/rest/config/folders/$encodedFolderId",
            method = "PUT",
            body = folder.toString(),
        )
    }

    fun deleteFolder(folderId: String) {
        val encodedFolderId = encodePathSegment(folderId)
        request("/rest/config/folders/$encodedFolderId", method = "DELETE")
    }

    fun setFolderPaused(folderId: String, paused: Boolean) {
        val encodedFolderId = encodePathSegment(folderId)
        val path = "/rest/config/folders/$encodedFolderId"
        val folder = request(path)
        folder.put("paused", paused)
        requestBody(path = path, method = "PUT", body = folder.toString())
    }

    fun pauseAllFolders() {
        setAllFoldersPaused(true)
    }

    fun resumeAllFolders() {
        setAllFoldersPaused(false)
    }

    private fun setAllFoldersPaused(paused: Boolean) {
        // Preserve every Core configuration field when replacing the folder list.
        val path = "/rest/config/folders"
        val folders = requestArray(path)
        repeat(folders.length()) { index ->
            folders.getJSONObject(index).put("paused", paused)
        }
        requestBody(path = path, method = "PUT", body = folders.toString())
    }

    fun folderStatus(folderId: String): RestFolderStatus {
        val encodedFolderId = URLEncoder.encode(folderId, Charsets.UTF_8.name())
        val json = request("/rest/db/status?folder=$encodedFolderId")
        return RestFolderStatus(
            state = json.optString("state"),
            localFiles = json.optLong("localFiles", 0L),
            localBytes = json.optLong("localBytes", 0L),
            needFiles = json.optLong("needFiles", 0L),
            needBytes = json.optLong("needBytes", 0L),
            pullErrors = json.optLong("pullErrors", 0L),
        )
    }

    fun remoteFolderState(folderId: String, deviceId: String): RemoteFolderState {
        val encodedFolderId = encodePathSegment(folderId)
        val encodedDeviceId = encodePathSegment(deviceId)
        return when (
            request("/rest/db/completion?folder=$encodedFolderId&device=$encodedDeviceId")
                .optString("remoteState")
        ) {
            "valid" -> RemoteFolderState.VALID
            "notSharing" -> RemoteFolderState.NOT_SHARING
            "paused" -> RemoteFolderState.PAUSED
            else -> RemoteFolderState.UNKNOWN
        }
    }

    fun recentChanges(limit: Int = RECENT_CHANGES_LIMIT): List<RestRecentChange> {
        val safeLimit = limit.coerceIn(1, RECENT_CHANGES_LIMIT)
        val events = requestArray("/rest/events/disk?limit=$safeLimit&timeout=0")
        return buildList {
            for (index in events.length() - 1 downTo 0) {
                val event = events.optJSONObject(index) ?: continue
                val data = event.optJSONObject("data") ?: continue
                val source = when (event.optString("type")) {
                    "LocalChangeDetected" -> SyncthingRecentChange.Source.LOCAL
                    "RemoteChangeDetected" -> SyncthingRecentChange.Source.REMOTE
                    else -> continue
                }
                add(
                    RestRecentChange(
                        id = event.optLong("id", 0L),
                        time = event.optString("time"),
                        source = source,
                        action = data.optString("action"),
                        itemType = data.optString("type"),
                        folderId = data.optString("folder"),
                        folderLabel = data.optString("label").takeIf(String::isNotBlank),
                        path = data.optString("path"),
                        modifiedBy = data.optString("modifiedBy").takeIf(String::isNotBlank),
                    ),
                )
            }
        }
    }

    fun folderIgnores(folderId: String): RestFolderIgnores {
        val encodedFolderId = URLEncoder.encode(folderId, Charsets.UTF_8.name())
        val response = request("/rest/db/ignores?folder=$encodedFolderId")
        val ignores = response.optJSONArray("ignore")
        val errorValue = response.opt("error")
        return RestFolderIgnores(
            patterns = if (ignores == null) {
                emptyList()
            } else {
                buildList {
                    repeat(ignores.length()) { index ->
                        add(ignores.optString(index))
                    }
                }
            },
            error = if (errorValue == null || errorValue == JSONObject.NULL) {
                null
            } else {
                errorValue.toString().takeIf(String::isNotBlank)
            },
        )
    }

    fun updateFolderIgnores(folderId: String, ignorePatterns: List<String>) {
        val encodedFolderId = URLEncoder.encode(folderId, Charsets.UTF_8.name())
        requestBody(
            path = "/rest/db/ignores?folder=$encodedFolderId",
            method = "POST",
            body = JSONObject()
                .put("ignore", ignorePatterns.toJsonArray())
                .toString(),
        )
    }

    fun connections(): Map<String, RestConnection> {
        val json = request("/rest/system/connections")
        val connections = json.optJSONObject("connections") ?: return emptyMap()
        return buildMap {
            val keys = connections.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val connection = connections.optJSONObject(id) ?: continue
                put(
                    id,
                    RestConnection(
                        connected = connection.optBoolean("connected", false),
                        address = connection.optString("address").takeIf(String::isNotBlank),
                        clientVersion = connection.optString("clientVersion")
                            .takeIf(String::isNotBlank),
                        lastConnectionAt = connection.optString("at")
                            .takeIf { it.isNotBlank() },
                        type = connection.optString("type").takeIf(String::isNotBlank),
                        isLocal = connection.optBoolean("isLocal", false),
                    ),
                )
            }
        }
    }

    fun addDevice(configuration: NewDeviceConfiguration) {
        val device = request("/rest/config/defaults/device")
        val addressArray = JSONArray()
        configuration.addresses.forEach(addressArray::put)
        device.put("deviceID", configuration.deviceId)
        device.put("name", configuration.name.ifBlank { configuration.deviceId })
        device.put("group", configuration.group)
        device.put("introducer", configuration.introducer)
        device.put("autoAcceptFolders", configuration.autoAcceptFolders)
        device.put(
            "compression",
            when (configuration.compression) {
                NewDeviceConfiguration.Compression.ALL -> "always"
                NewDeviceConfiguration.Compression.METADATA -> "metadata"
                NewDeviceConfiguration.Compression.OFF -> "never"
            },
        )
        device.put("numConnections", configuration.numConnections)
        device.put("maxSendKbps", configuration.maxSendKiBPerSecond)
        device.put("maxRecvKbps", configuration.maxReceiveKiBPerSecond)
        device.put("untrusted", configuration.untrusted)
        if (configuration.addresses.isNotEmpty()) {
            device.put("addresses", addressArray)
        }
        requestBody(
            path = "/rest/config/devices",
            method = "POST",
            body = device.toString(),
        )
    }

    fun updateDevice(configuration: NewDeviceConfiguration) {
        val device = request("/rest/config/devices/${configuration.deviceId}")
        val addresses = JSONArray()
        configuration.addresses.forEach(addresses::put)
        device.put("name", configuration.name.ifBlank { configuration.deviceId })
        device.put("group", configuration.group)
        device.put("addresses", addresses)
        device.put("introducer", configuration.introducer)
        device.put("autoAcceptFolders", configuration.autoAcceptFolders)
        device.put("compression", when (configuration.compression) {
            NewDeviceConfiguration.Compression.ALL -> "always"
            NewDeviceConfiguration.Compression.METADATA -> "metadata"
            NewDeviceConfiguration.Compression.OFF -> "never"
        })
        device.put("numConnections", configuration.numConnections)
        device.put("maxSendKbps", configuration.maxSendKiBPerSecond)
        device.put("maxRecvKbps", configuration.maxReceiveKiBPerSecond)
        device.put("untrusted", configuration.untrusted)
        requestBody("/rest/config/devices/${configuration.deviceId}", method = "PUT", body = device.toString())
    }

    fun deleteDevice(deviceId: String) {
        val encodedDeviceId = encodePathSegment(deviceId)
        request("/rest/config/devices/$encodedDeviceId", method = "DELETE")
    }

    fun setDevicePaused(deviceId: String, paused: Boolean) {
        val encodedDeviceId = encodePathSegment(deviceId)
        val path = "/rest/config/devices/$encodedDeviceId"
        val device = request(path)
        device.put("paused", paused)
        requestBody(path = path, method = "PUT", body = device.toString())
    }

    fun pauseAllDevices() {
        requestBody(path = "/rest/system/pause", method = "POST")
    }

    fun resumeAllDevices() {
        requestBody(path = "/rest/system/resume", method = "POST")
    }

    fun dismissPendingDevice(deviceId: String) {
        val encodedDeviceId = encodePathSegment(deviceId)
        request("/rest/cluster/pending/devices?device=$encodedDeviceId", method = "DELETE")
    }

    fun ignorePendingDevice(device: SyncthingPendingDevice) {
        val configuration = request("/rest/config")
        val ignoredDevices = configuration.optJSONArray("remoteIgnoredDevices") ?: JSONArray().also {
            configuration.put("remoteIgnoredDevices", it)
        }
        val alreadyIgnored = (0 until ignoredDevices.length()).any { index ->
            ignoredDevices.optJSONObject(index)?.optString("deviceID") == device.id
        }
        if (alreadyIgnored) {
            dismissPendingDevice(device.id)
            return
        }
        ignoredDevices.put(
            JSONObject()
                .put("deviceID", device.id)
                .put("name", device.name.orEmpty())
                .put("address", device.address.orEmpty())
                .put("time", Instant.now().toString()),
        )
        requestBody(
            path = "/rest/config",
            method = "PUT",
            body = configuration.toString(),
        )
    }

    fun dismissPendingFolder(folder: SyncthingPendingFolder) {
        val encodedFolderId = encodePathSegment(folder.id)
        val encodedSourceDeviceId = encodePathSegment(folder.sourceDeviceId)
        request(
            "/rest/cluster/pending/folders?folder=$encodedFolderId&device=$encodedSourceDeviceId",
            method = "DELETE",
        )
    }

    fun ignorePendingFolder(folder: SyncthingPendingFolder) {
        val encodedSourceDeviceId = encodePathSegment(folder.sourceDeviceId)
        val device = request("/rest/config/devices/$encodedSourceDeviceId")
        val ignoredFolders = device.optJSONArray("ignoredFolders") ?: JSONArray().also {
            device.put("ignoredFolders", it)
        }
        val alreadyIgnored = (0 until ignoredFolders.length()).any { index ->
            ignoredFolders.optJSONObject(index)?.optString("id") == folder.id
        }
        if (alreadyIgnored) {
            dismissPendingFolder(folder)
            return
        }
        ignoredFolders.put(
            JSONObject()
                .put("id", folder.id)
                .put("label", folder.name)
                .put("time", Instant.now().toString()),
        )
        requestBody(
            path = "/rest/config/devices/$encodedSourceDeviceId",
            method = "PUT",
            body = device.toString(),
        )
    }

    fun ignoredItems(): IgnoredItemsSnapshot {
        val configuration = request("/rest/config")
        val ignoredDevices = configuration.optJSONArray("remoteIgnoredDevices") ?: JSONArray()
        val devices = configuration.optJSONArray("devices") ?: JSONArray()
        return IgnoredItemsSnapshot(
            devices = buildList {
                repeat(ignoredDevices.length()) { index ->
                    val device = ignoredDevices.getJSONObject(index)
                    add(
                        SyncthingIgnoredDevice(
                            id = device.getString("deviceID"),
                            name = device.optString("name").takeIf(String::isNotBlank),
                            address = device.optString("address").takeIf(String::isNotBlank),
                        ),
                    )
                }
            },
            folders = buildList {
                repeat(devices.length()) { index ->
                    val device = devices.getJSONObject(index)
                    val ignoredFolders = device.optJSONArray("ignoredFolders") ?: return@repeat
                    repeat(ignoredFolders.length()) { folderIndex ->
                        val folder = ignoredFolders.getJSONObject(folderIndex)
                        add(
                            SyncthingIgnoredFolder(
                                id = folder.getString("id"),
                                label = folder.optString("label").takeIf(String::isNotBlank),
                                deviceId = device.getString("deviceID"),
                                deviceName = device.optString("name").takeIf(String::isNotBlank),
                            ),
                        )
                    }
                }
            },
        )
    }

    fun unignoreDevice(deviceId: String) {
        val configuration = request("/rest/config")
        val ignoredDevices = configuration.optJSONArray("remoteIgnoredDevices") ?: return
        val remaining = JSONArray()
        repeat(ignoredDevices.length()) { index ->
            val device = ignoredDevices.getJSONObject(index)
            if (device.getString("deviceID") != deviceId) remaining.put(device)
        }
        configuration.put("remoteIgnoredDevices", remaining)
        requestBody(path = "/rest/config", method = "PUT", body = configuration.toString())
    }

    fun unignoreFolder(folderId: String, deviceId: String) {
        val path = "/rest/config/devices/${encodePathSegment(deviceId)}"
        val device = request(path)
        val ignoredFolders = device.optJSONArray("ignoredFolders") ?: return
        val remaining = JSONArray()
        repeat(ignoredFolders.length()) { index ->
            val folder = ignoredFolders.getJSONObject(index)
            if (folder.getString("id") != folderId) remaining.put(folder)
        }
        device.put("ignoredFolders", remaining)
        requestBody(path = path, method = "PUT", body = device.toString())
    }

    fun setting(localDeviceId: String): SettingConfiguration {
        val options = request("/rest/config/options")
        val gui = request("/rest/config/gui")
        val localDevice = request("/rest/config/devices/$localDeviceId")
        val minHomeDiskFree = options.optJSONObject("minHomeDiskFree")
        val (guiListenAddress, guiPort) = parseGuiAddress(gui.optString("address"))
        val guiPasswordConfigured = gui.optString("password").isNotBlank()

        return SettingConfiguration(
            deviceName = localDevice.optString("name").ifBlank { "Syncthing" },
            minHomeDiskFree = minHomeDiskFree?.optDouble("value", 1.0) ?: 1.0,
            minHomeDiskFreeUnit = SettingConfiguration.DiskSpaceUnit.entries
                .firstOrNull { it.apiValue == minHomeDiskFree?.optString("unit") }
                ?: SettingConfiguration.DiskSpaceUnit.PERCENT,
            usageReportingEnabled = options.optInt("urAccepted", 0) > 0,
            usageReportingVersion = maxOf(
                options.optInt("urAccepted", 0),
                options.optInt("urSeen", 0),
                1,
            ),
            guiListenAddress = guiListenAddress,
            guiPort = guiPort,
            guiAuthenticationEnabled = gui.optString("user").isNotBlank() || guiPasswordConfigured,
            guiUser = gui.optString("user"),
            guiPasswordConfigured = guiPasswordConfigured,
            guiTheme = SettingConfiguration.GuiTheme.entries
                .firstOrNull { it.apiValue == gui.optString("theme") }
                ?: SettingConfiguration.GuiTheme.DEFAULT,
            guiUseTls = gui.optBoolean("useTLS", false),
            listenAddresses = readStringArray(options.optJSONArray("listenAddresses")),
            maxSendKiBPerSecond = options.optInt("maxSendKbps", 0),
            maxReceiveKiBPerSecond = options.optInt("maxRecvKbps", 0),
            reconnectionIntervalSeconds = options.optInt("reconnectionIntervalS", 60),
            limitBandwidthInLan = options.optBoolean("limitBandwidthInLan", false),
            globalDiscoveryEnabled = options.optBoolean("globalAnnounceEnabled", true),
            globalDiscoveryServers = readStringArray(options.optJSONArray("globalAnnounceServers")),
            localDiscoveryEnabled = options.optBoolean("localAnnounceEnabled", true),
            localDiscoveryPort = options.optInt("localAnnouncePort", 21027),
            localDiscoveryMulticastAddress = options.optString(
                "localAnnounceMCAddr",
                "[ff12::8384]:21027",
            ),
            announceLanAddresses = options.optBoolean("announceLANAddresses", true),
            natEnabled = options.optBoolean("natEnabled", true),
            relaysEnabled = options.optBoolean("relaysEnabled", true),
            alwaysLocalNetworks = readStringArray(options.optJSONArray("alwaysLocalNets")),
            connectionLimitEnough = options.optInt("connectionLimitEnough", 0),
            connectionLimitMax = options.optInt("connectionLimitMax", 0),
        )
    }

    fun updateSetting(
        configuration: SettingConfiguration,
        localDeviceId: String,
        managedGuiPassword: String,
        previous: SettingConfiguration? = null,
        updateAuthentication: Boolean = true,
    ): SettingSaveResult {
        // Read each changed section immediately before writing, preserving unrelated core values.
        val changedOptions = buildSet {
            if (previous == null || configuration.minHomeDiskFree != previous.minHomeDiskFree ||
                configuration.minHomeDiskFreeUnit != previous.minHomeDiskFreeUnit) add("minHomeDiskFree")
            if (previous == null || configuration.usageReportingEnabled != previous.usageReportingEnabled ||
                configuration.usageReportingVersion != previous.usageReportingVersion) add("urAccepted")
            if (previous == null || configuration.listenAddresses != previous.listenAddresses) add("listenAddresses")
            if (previous == null || configuration.maxSendKiBPerSecond != previous.maxSendKiBPerSecond) add("maxSendKbps")
            if (previous == null || configuration.maxReceiveKiBPerSecond != previous.maxReceiveKiBPerSecond) add("maxRecvKbps")
            if (previous == null || configuration.reconnectionIntervalSeconds != previous.reconnectionIntervalSeconds) add("reconnectionIntervalS")
            if (previous == null || configuration.limitBandwidthInLan != previous.limitBandwidthInLan) add("limitBandwidthInLan")
            if (previous == null || configuration.globalDiscoveryEnabled != previous.globalDiscoveryEnabled) add("globalAnnounceEnabled")
            if (previous == null || configuration.globalDiscoveryServers != previous.globalDiscoveryServers) add("globalAnnounceServers")
            if (previous == null || configuration.localDiscoveryEnabled != previous.localDiscoveryEnabled) add("localAnnounceEnabled")
            if (previous == null || configuration.localDiscoveryPort != previous.localDiscoveryPort) add("localAnnouncePort")
            if (previous == null || configuration.localDiscoveryMulticastAddress != previous.localDiscoveryMulticastAddress) add("localAnnounceMCAddr")
            if (previous == null || configuration.announceLanAddresses != previous.announceLanAddresses) add("announceLANAddresses")
            if (previous == null || configuration.natEnabled != previous.natEnabled) add("natEnabled")
            if (previous == null || configuration.relaysEnabled != previous.relaysEnabled) add("relaysEnabled")
            if (previous == null || configuration.alwaysLocalNetworks != previous.alwaysLocalNetworks) add("alwaysLocalNets")
            if (previous == null || configuration.connectionLimitEnough != previous.connectionLimitEnough) add("connectionLimitEnough")
            if (previous == null || configuration.connectionLimitMax != previous.connectionLimitMax) add("connectionLimitMax")
        }
        var optionsRestartRequired = false
        if (changedOptions.isNotEmpty()) {
            val options = request("/rest/config/options")
            if ("minHomeDiskFree" in changedOptions) {
                options.put("minHomeDiskFree", JSONObject()
                    .put("value", configuration.minHomeDiskFree)
                    .put("unit", configuration.minHomeDiskFreeUnit.apiValue))
            }
            if ("urAccepted" in changedOptions) {
                options.put("urAccepted", if (configuration.usageReportingEnabled) {
                    maxOf(configuration.usageReportingVersion, 1)
                } else {
                    -1
                })
            }
            if ("listenAddresses" in changedOptions) {
                options.put("listenAddresses", configuration.listenAddresses.toJsonArray())
            }
            if ("maxSendKbps" in changedOptions) {
                options.put("maxSendKbps", configuration.maxSendKiBPerSecond)
            }
            if ("maxRecvKbps" in changedOptions) {
                options.put("maxRecvKbps", configuration.maxReceiveKiBPerSecond)
            }
            if ("reconnectionIntervalS" in changedOptions) {
                options.put("reconnectionIntervalS", configuration.reconnectionIntervalSeconds)
            }
            if ("limitBandwidthInLan" in changedOptions) {
                options.put("limitBandwidthInLan", configuration.limitBandwidthInLan)
            }
            if ("globalAnnounceEnabled" in changedOptions) {
                options.put("globalAnnounceEnabled", configuration.globalDiscoveryEnabled)
            }
            if ("globalAnnounceServers" in changedOptions) {
                options.put("globalAnnounceServers", configuration.globalDiscoveryServers.toJsonArray())
            }
            if ("localAnnounceEnabled" in changedOptions) {
                options.put("localAnnounceEnabled", configuration.localDiscoveryEnabled)
            }
            if ("localAnnouncePort" in changedOptions) {
                options.put("localAnnouncePort", configuration.localDiscoveryPort)
            }
            if ("localAnnounceMCAddr" in changedOptions) {
                options.put("localAnnounceMCAddr", configuration.localDiscoveryMulticastAddress)
            }
            if ("announceLANAddresses" in changedOptions) {
                options.put("announceLANAddresses", configuration.announceLanAddresses)
            }
            if ("natEnabled" in changedOptions) {
                options.put("natEnabled", configuration.natEnabled)
            }
            if ("relaysEnabled" in changedOptions) {
                options.put("relaysEnabled", configuration.relaysEnabled)
            }
            if ("alwaysLocalNets" in changedOptions) {
                options.put("alwaysLocalNets", configuration.alwaysLocalNetworks.toJsonArray())
            }
            if ("connectionLimitEnough" in changedOptions) {
                options.put("connectionLimitEnough", configuration.connectionLimitEnough)
            }
            if ("connectionLimitMax" in changedOptions) {
                options.put("connectionLimitMax", configuration.connectionLimitMax)
            }
            requestBody("/rest/config/options", method = "PUT", body = options.toString())
            optionsRestartRequired = restartRequired()
        }
        if (previous == null || configuration.deviceName != previous.deviceName) {
            val localDevice = request("/rest/config/devices/$localDeviceId").put("name", configuration.deviceName)
            requestBody("/rest/config/devices/$localDeviceId", method = "PUT", body = localDevice.toString())
        }
        val guiChanged = previous == null || updateAuthentication ||
            configuration.guiListenAddress != previous.guiListenAddress ||
            configuration.guiPort != previous.guiPort ||
            configuration.guiTheme != previous.guiTheme ||
            configuration.guiUseTls != previous.guiUseTls
        var guiTlsChanged = false
        if (guiChanged) {
            val gui = request("/rest/config/gui")
            if (previous == null || configuration.guiListenAddress != previous.guiListenAddress ||
                configuration.guiPort != previous.guiPort) {
                gui.put("address", formatGuiAddress(configuration.guiListenAddress, configuration.guiPort))
            }
            if (previous == null || configuration.guiTheme != previous.guiTheme) {
                gui.put("theme", configuration.guiTheme.apiValue)
            }
            if (previous == null || configuration.guiUseTls != previous.guiUseTls) {
                guiTlsChanged = gui.optBoolean("useTLS", false) != configuration.guiUseTls
                gui.put("useTLS", configuration.guiUseTls)
            }
            if (updateAuthentication) {
                gui.put("user", if (configuration.guiAuthenticationEnabled) configuration.guiUser else "")
                    .put("sendBasicAuthPrompt", configuration.guiAuthenticationEnabled)
                if (!configuration.guiAuthenticationEnabled) {
                    gui.put("password", "")
                } else if (!verifyPassword(managedGuiPassword, gui.optString("password"))) {
                    gui.put("password", managedGuiPassword)
                }
            }
            requestBody("/rest/config/gui", method = "PUT", body = gui.toString())
        }
        return SettingSaveResult(
            restartRequired = optionsRestartRequired || guiTlsChanged,
            accessMode = SettingAccessMode.REST,
        )
    }

    fun restartRequired(): Boolean = request("/rest/config/restart-required").optBoolean("requiresRestart", false)

    fun ensureGuiAuthentication(
        enabled: Boolean,
        username: String,
        password: String,
    ): Boolean {
        val gui = request("/rest/config/gui")
        val currentUsername = gui.optString("user")
        val currentPassword = gui.optString("password")
        val passwordMatches = enabled && verifyPassword(password, currentPassword)
        val currentPromptEnabled = gui.optBoolean("sendBasicAuthPrompt", false)
        val changed = if (enabled) {
            currentUsername != username || !passwordMatches || !currentPromptEnabled
        } else {
            currentUsername.isNotBlank() || currentPassword.isNotBlank() || currentPromptEnabled
        }
        if (!changed) return false

        gui
            .put("user", if (enabled) username else "")
            .put("sendBasicAuthPrompt", enabled)
        if (!enabled) {
            gui.put("password", "")
        } else if (!passwordMatches) {
            gui.put("password", password)
        }
        requestBody(
            path = "/rest/config/gui",
            method = "PUT",
            body = gui.toString(),
        )
        return true
    }

    fun shutdown() {
        request("/rest/system/shutdown", method = "POST")
    }

    private fun request(path: String, method: String = "GET"): JSONObject {
        val body = requestBody(path, method)
        return if (body.isBlank()) JSONObject() else JSONObject(body)
    }

    private fun verifyPassword(password: String, passwordHash: String): Boolean {
        if (passwordHash.isBlank()) return false
        val passwordChars = password.toCharArray()
        return try {
            runCatching {
                BCrypt.verifyer().verify(passwordChars, passwordHash.toCharArray()).verified
            }.getOrDefault(false)
        } finally {
            passwordChars.fill('\u0000')
        }
    }

    private fun requestArray(path: String): JSONArray = JSONArray(requestBody(path))

    private fun requestBody(
        path: String,
        method: String = "GET",
        body: String? = null,
        readTimeoutMillis: Int = TIMEOUT_MILLIS,
    ): String {
        unixSocketPath()?.let { socketPath ->
            UnixGuiHttp.execute(
                socketPath = socketPath,
                method = method,
                path = path,
                headers = buildMap {
                    put("Host", "localhost")
                    put("Accept", "application/json")
                    put("X-API-Key", apiKey)
                    if (body != null) put("Content-Type", "application/json")
                },
                contentLength = body?.toByteArray(Charsets.UTF_8)?.size?.toLong() ?: 0L,
                timeoutMillis = readTimeoutMillis,
                writeBody = { output -> body?.let { output.write(it.toByteArray(Charsets.UTF_8)) } },
            ).use { response ->
                val responseBody = response.body.bufferedReader(Charsets.UTF_8).readText()
                if (response.code !in 200..299) {
                    val detail = responseBody.trim().replace(apiKey, REDACTED_VALUE)
                        .take(MAX_ERROR_BODY_LENGTH).takeIf(String::isNotBlank)
                    throw httpError(method, path, response.code, response.message, detail)
                }
                return responseBody
            }
        }
        val connection = openGuiConnection(URL("${baseUrl()}$path"))
        return try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = readTimeoutMillis
            connection.setRequestProperty("X-API-Key", apiKey)
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                val bodyBytes = body.toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bodyBytes.size)
                connection.outputStream.use { output ->
                    output.write(bodyBytes)
                }
            } else if (method == "POST") {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(0)
            }

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                val responseBody = runCatching {
                    connection.errorStream
                        ?.bufferedReader()
                        ?.use { it.readText() }
                }
                    .getOrNull()
                    ?.trim()
                    ?.replace(apiKey, REDACTED_VALUE)
                    ?.take(MAX_ERROR_BODY_LENGTH)
                    ?.takeIf(String::isNotBlank)
                throw httpError(method, path, responseCode, connection.responseMessage, responseBody)
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun httpError(
        method: String,
        path: String,
        code: Int,
        message: String?,
        detail: String?,
    ): SyncthingRestException = SyncthingRestException(method, path, code, message, detail).also { error ->
        runCatching { onHttpError(error) }
    }

    data class RestStatus(
        val uptimeSeconds: Long?,
        val allocatedBytes: Long?,
        val systemBytes: Long?,
        val goroutines: Int?,
        val myId: String?,
        val discoveryEnabled: Boolean,
        val discoveryStatus: List<RestDiscoveryStatus>,
        val listenAddresses: List<RestListenAddress>,
    )

    data class RestConnectionTotals(
        val receivedBytes: Long?,
        val sentBytes: Long?,
        val connectedDeviceIds: Set<String>,
    )

    data class RestCompletion(
        val globalBytes: Long?,
        val percentage: Int?,
    )

    data class RestDiscoveryStatus(
        val method: String,
        val error: String?,
    )

    data class RestListenAddress(
        val address: String,
        val error: String?,
    )

    data class RestDevice(
        val id: String,
        val name: String?,
        val addresses: List<String>,
        val paused: Boolean,
        val group: String,
        val introducer: Boolean,
        val autoAcceptFolders: Boolean,
        val compression: NewDeviceConfiguration.Compression,
        val numConnections: Int,
        val maxSendKiBPerSecond: Int,
        val maxReceiveKiBPerSecond: Int,
        val untrusted: Boolean,
    )

    data class RestConnection(
        val connected: Boolean,
        val address: String?,
        val clientVersion: String?,
        val lastConnectionAt: String?,
        val type: String? = null,
        val isLocal: Boolean = false,
    )

    data class RestFolder(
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
        val versioning: RestFolderVersioning,
        val devices: List<FolderDeviceConfiguration>,
    )

    data class RestFolderVersioning(
        val type: NewFolderConfiguration.Versioning,
        val supported: Boolean,
        val fsPath: String,
        val cleanoutDays: Int,
        val keep: Int,
        val cleanupIntervalSeconds: Int,
        val externalCommand: String,
    )

    data class RestFolderStatus(
        val state: String,
        val localFiles: Long,
        val localBytes: Long,
        val needFiles: Long,
        val needBytes: Long,
        val pullErrors: Long,
    )

    data class RestRecentChange(
        val id: Long,
        val time: String,
        val source: SyncthingRecentChange.Source,
        val action: String,
        val itemType: String,
        val folderId: String,
        val folderLabel: String?,
        val path: String,
        val modifiedBy: String?,
    )

    data class RestFolderIgnores(
        val patterns: List<String>,
        val error: String?,
    )

    companion object {
        private const val DEFAULT_BASE_URL = "http://127.0.0.1:8384"
        private const val TIMEOUT_MILLIS = 1_500
        private const val SCAN_TIMEOUT_MILLIS = 10 * 60 * 1_000
        private const val RECENT_CHANGES_LIMIT = 25
        private const val MAX_ERROR_BODY_LENGTH = 8 * 1024
        private const val REDACTED_VALUE = "<redacted>"
        private const val SECONDS_PER_DAY = 86_400L
    }

    private fun parseDiscoveryStatus(json: JSONObject?): List<RestDiscoveryStatus> {
        if (json == null) return emptyList()
        return buildList {
            val keys = json.keys()
            while (keys.hasNext()) {
                val method = keys.next()
                val status = json.optJSONObject(method)
                val errorValue = status?.opt("error")
                val error = if (errorValue == null || errorValue == JSONObject.NULL) {
                    null
                } else {
                    errorValue.toString().takeIf(String::isNotBlank)
                }
                add(RestDiscoveryStatus(method = method, error = error))
            }
        }
    }

    private fun parseListenAddresses(json: JSONObject?): List<RestListenAddress> {
        if (json == null) return emptyList()
        return buildList {
            val keys = json.keys()
            while (keys.hasNext()) {
                val serviceAddress = keys.next()
                val service = json.optJSONObject(serviceAddress)
                val errorValue = service?.opt("error")
                val error = if (errorValue == null || errorValue == JSONObject.NULL) {
                    null
                } else {
                    errorValue.toString().takeIf(String::isNotBlank)
                }
                add(RestListenAddress(serviceAddress, error))
            }
        }.distinct()
    }

    private fun readStringArray(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            repeat(array.length()) { index ->
                array.optString(index)
                    .takeIf(String::isNotBlank)
                    ?.let(::add)
            }
        }
    }

    private fun parsePullOrder(value: String): NewFolderConfiguration.PullOrder = when (value) {
        "alphabetic" -> NewFolderConfiguration.PullOrder.ALPHABETIC
        "smallestFirst" -> NewFolderConfiguration.PullOrder.SMALLEST_FIRST
        "largestFirst" -> NewFolderConfiguration.PullOrder.LARGEST_FIRST
        "oldestFirst" -> NewFolderConfiguration.PullOrder.OLDEST_FIRST
        "newestFirst" -> NewFolderConfiguration.PullOrder.NEWEST_FIRST
        else -> NewFolderConfiguration.PullOrder.RANDOM
    }

    private fun parseVersioning(json: JSONObject?): RestFolderVersioning {
        val params = json?.optJSONObject("params")
        val rawType = json?.optString("type").orEmpty()
        val type = when (rawType) {
            "trashcan" -> NewFolderConfiguration.Versioning.TRASHCAN
            "simple" -> NewFolderConfiguration.Versioning.SIMPLE
            "staggered" -> NewFolderConfiguration.Versioning.STAGGERED
            "external" -> NewFolderConfiguration.Versioning.EXTERNAL
            else -> NewFolderConfiguration.Versioning.NONE
        }
        return RestFolderVersioning(
            type = type,
            supported = rawType.isBlank() || rawType in setOf("trashcan", "simple", "staggered", "external"),
            fsPath = json?.optString("fsPath").orEmpty(),
            cleanoutDays = if (rawType == "staggered") {
                params?.optString("maxAge")?.toLongOrNull()
                    ?.div(SECONDS_PER_DAY)
                    ?.coerceAtMost(Int.MAX_VALUE.toLong())
                    ?.toInt()
                    ?: 365
            } else {
                params?.optString("cleanoutDays")?.toIntOrNull() ?: 0
            },
            keep = params?.optString("keep")?.toIntOrNull() ?: 5,
            cleanupIntervalSeconds = json?.optInt("cleanupIntervalS", 3600) ?: 3600,
            externalCommand = params?.optString("command").orEmpty(),
        )
    }

    private fun parseFolderDevices(array: JSONArray?): List<FolderDeviceConfiguration> {
        if (array == null) return emptyList()
        return buildList {
            repeat(array.length()) { index ->
                val device = array.optJSONObject(index) ?: return@repeat
                val deviceId = device.optString("deviceID").takeIf(String::isNotBlank)
                    ?: return@repeat
                add(
                    FolderDeviceConfiguration(
                        deviceId = deviceId,
                        encryptionPassword = device.optString("encryptionPassword"),
                    ),
                )
            }
        }
    }

    private fun applyFolderConfiguration(
        folder: JSONObject,
        configuration: NewFolderConfiguration,
    ) {
        folder.put("id", configuration.folderId)
        folder.put("label", configuration.label)
        folder.put("group", configuration.group)
        folder.put("fsWatcherEnabled", configuration.fsWatcherEnabled)
        folder.put("rescanIntervalS", configuration.rescanIntervalSeconds)
        folder.put("blockIndexing", configuration.blockIndexing)
        folder.put(
            "order",
            when (configuration.pullOrder) {
                NewFolderConfiguration.PullOrder.RANDOM -> "random"
                NewFolderConfiguration.PullOrder.ALPHABETIC -> "alphabetic"
                NewFolderConfiguration.PullOrder.SMALLEST_FIRST -> "smallestFirst"
                NewFolderConfiguration.PullOrder.LARGEST_FIRST -> "largestFirst"
                NewFolderConfiguration.PullOrder.OLDEST_FIRST -> "oldestFirst"
                NewFolderConfiguration.PullOrder.NEWEST_FIRST -> "newestFirst"
            },
        )
        folder.put(
            "type",
            when (configuration.type) {
                NewFolderConfiguration.Type.SEND_RECEIVE -> "sendreceive"
                NewFolderConfiguration.Type.RECEIVE_ONLY -> "receiveonly"
                NewFolderConfiguration.Type.SEND_ONLY -> "sendonly"
                NewFolderConfiguration.Type.RECEIVE_ENCRYPTED -> "receiveencrypted"
            },
        )

        val currentDevices = folder.optJSONArray("devices")
        val updatedDevices = JSONArray()
        val editableCurrentDevices = mutableMapOf<String, JSONObject>()
        if (currentDevices != null) {
            repeat(currentDevices.length()) { index ->
                val device = currentDevices.optJSONObject(index) ?: return@repeat
                val deviceId = device.optString("deviceID")
                if (deviceId !in configuration.availableDeviceIds) {
                    updatedDevices.put(device)
                } else {
                    editableCurrentDevices[deviceId] = device
                }
            }
        }
        configuration.devices.forEach { configuredDevice ->
            val device = editableCurrentDevices[configuredDevice.deviceId] ?: JSONObject()
            updatedDevices.put(
                device
                    .put("deviceID", configuredDevice.deviceId)
                    .put("encryptionPassword", configuredDevice.encryptionPassword),
            )
        }
        folder.put("devices", updatedDevices)

        if (configuration.updateVersioning) {
            val versioning = folder.optJSONObject("versioning") ?: JSONObject()
            val params = versioning.optJSONObject("params") ?: JSONObject()
            versioning.put("fsPath", configuration.versioningFsPath)
            when (configuration.versioning) {
                NewFolderConfiguration.Versioning.NONE -> {
                    versioning.put("type", "")
                    versioning.put("cleanupIntervalS", 0)
                    params.remove("cleanoutDays")
                    params.remove("keep")
                    params.remove("maxAge")
                    params.remove("command")
                }

                NewFolderConfiguration.Versioning.TRASHCAN -> {
                    versioning.put("type", "trashcan")
                    versioning.put("cleanupIntervalS", configuration.versioningCleanupIntervalSeconds)
                    params.put("cleanoutDays", configuration.versioningCleanoutDays.toString())
                    params.remove("keep")
                    params.remove("maxAge")
                    params.remove("command")
                }

                NewFolderConfiguration.Versioning.SIMPLE -> {
                    versioning.put("type", "simple")
                    versioning.put("cleanupIntervalS", configuration.versioningCleanupIntervalSeconds)
                    params.put("cleanoutDays", configuration.versioningCleanoutDays.toString())
                    params.put("keep", configuration.versioningKeep.toString())
                    params.remove("maxAge")
                    params.remove("command")
                }

                NewFolderConfiguration.Versioning.STAGGERED -> {
                    versioning.put("type", "staggered")
                    versioning.put("cleanupIntervalS", configuration.versioningCleanupIntervalSeconds)
                    params.put(
                        "maxAge",
                        (configuration.versioningCleanoutDays.toLong() * SECONDS_PER_DAY).toString(),
                    )
                    params.remove("cleanoutDays")
                    params.remove("keep")
                    params.remove("command")
                }

                NewFolderConfiguration.Versioning.EXTERNAL -> {
                    versioning.put("type", "external")
                    versioning.put("cleanupIntervalS", 0)
                    params.put("command", configuration.versioningExternalCommand)
                    params.remove("cleanoutDays")
                    params.remove("keep")
                    params.remove("maxAge")
                }
            }
            versioning.put("params", params)
            folder.put("versioning", versioning)
        }
    }

    private fun encodePathSegment(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private fun parseGuiAddress(address: String): Pair<String, Int> {
        val normalizedAddress = address.trim().ifBlank { "127.0.0.1:8384" }
        if (normalizedAddress.startsWith("[")) {
            val closingBracket = normalizedAddress.indexOf(']')
            val port = normalizedAddress
                .substringAfter("]:", "")
                .toIntOrNull()
                ?: 8384
            if (closingBracket > 1) {
                return normalizedAddress.substring(1, closingBracket) to port
            }
        }
        val separatorIndex = normalizedAddress.lastIndexOf(':')
        if (separatorIndex > 0) {
            val port = normalizedAddress.substring(separatorIndex + 1).toIntOrNull()
            if (port != null) {
                return normalizedAddress.substring(0, separatorIndex) to port
            }
        }
        return normalizedAddress to 8384
    }

    private fun formatGuiAddress(address: String, port: Int): String {
        val normalizedAddress = address.trim().removePrefix("[").removeSuffix("]")
        return if (':' in normalizedAddress) "[$normalizedAddress]:$port" else "$normalizedAddress:$port"
    }
}

internal class SyncthingRestException(
    val method: String,
    val path: String,
    val responseCode: Int,
    val responseMessage: String?,
    val responseBody: String?,
) : LocalizedIOException(
    CoreMessage(
        CoreMessageKey.REST_HTTP_ERROR,
        method,
        path,
        responseCode,
        responseMessage?.takeIf(String::isNotBlank)?.let { CoreMessage(CoreMessageKey.SPACE_DETAIL, it) } ?: "",
        responseBody?.takeIf(String::isNotBlank)?.let { CoreMessage(CoreMessageKey.COLON_DETAIL, it) } ?: "",
    ),
)

private fun JSONObject.optLongOrNull(name: String): Long? =
    if (has(name) && !isNull(name)) optLong(name) else null

private fun JSONObject.optIntOrNull(name: String): Int? =
    if (has(name) && !isNull(name)) optInt(name) else null

private fun List<String>.toJsonArray(): JSONArray = JSONArray().also { array ->
    forEach(array::put)
}
