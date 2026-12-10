package moe.https.syncthing.core

private const val DEFAULT_RELAY_ADDRESS = "dynamic+https://relays.syncthing.net/endpoint"

internal fun isRelayOrDefaultAddress(address: String): Boolean =
    address == "default" || address.startsWith("relay://") ||
        address.startsWith("dynamic+http://") || address.startsWith("dynamic+https://")

internal fun buildListenAddresses(
    coreAddresses: List<String>,
    generatedAddresses: List<String>,
    enabledRelayAddresses: List<String>,
    directListenChanged: Boolean,
): List<String> {
    val enabledRelays = enabledRelayAddresses.map { address ->
        // Syncthing's default also enables TCP and QUIC. Keep only its relay when direct settings change.
        if (directListenChanged && address == "default") DEFAULT_RELAY_ADDRESS else address
    }.distinct()
    if (!directListenChanged && enabledRelays == coreAddresses.filter(::isRelayOrDefaultAddress)) {
        return coreAddresses
    }
    val coreDirectAddresses = coreAddresses.filterNot(::isRelayOrDefaultAddress)
    val generatedDirectAddresses = generatedAddresses.filterNot(::isRelayOrDefaultAddress)
    val directAddresses = when {
        directListenChanged -> generatedDirectAddresses
        "default" in coreAddresses && "default" !in enabledRelays ->
            (generatedDirectAddresses + coreDirectAddresses).distinct()
        else -> coreDirectAddresses
    }
    return directAddresses + enabledRelays
}
