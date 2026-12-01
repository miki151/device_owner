package eu.dumbdroid.deviceowner.policy

data class WebsiteEntry(val address: String, val blocked: Boolean, val permanent: Boolean = false)
data class WebsiteInventory(
    val addresses: List<String>,
    val defaultsSeeded: Boolean = false,
    val permanentlyBlocked: Set<String> = emptySet(),
) {
    fun encode(): String {
        check(addresses.containsAll(permanentlyBlocked))
        check(addresses.distinct().size == addresses.size)
        return (if (defaultsSeeded) HEADER else "") + addresses.joinToString("\n") {
            if (it in permanentlyBlocked) "!$it" else it
        }
    }

    companion object {
        private const val HEADER = "# social-media-defaults-v1\n"

        fun decode(input: String): WebsiteInventory {
            val seeded = input.startsWith(HEADER)
            val addresses = linkedSetOf<String>()
            val permanent = sortedSetOf<String>()
            input.removePrefix(HEADER).lineSequence().map(String::trim).filter(String::isNotEmpty).forEach {
                val address = checkNotNull(InternetPolicyController.normalizeHostname(
                    it.removePrefix("!").removeSuffix("."),
                )) { "Invalid stored website address" }
                addresses.add(address)
                if (it.startsWith("!")) permanent.add(address)
            }
            return WebsiteInventory(addresses.toList(), seeded, permanent)
        }
    }
}

enum class WebsiteInputError { INVALID, DUPLICATE, LIMIT }
class WebsiteInputException(val reason: WebsiteInputError) : IllegalArgumentException(reason.name)

interface WebsiteBlocklistBackend {
    fun readBlocked(): Set<String>
    fun writeBlocked(addresses: Set<String>)
    fun readInventory(): WebsiteInventory
    fun writeInventory(value: WebsiteInventory)
}

/** The resolver stores active blocks; the inventory remembers addresses and permanent locks. */
class WebsiteBlocklistController(private val backend: WebsiteBlocklistBackend) {
    private data class Snapshot(val inventory: WebsiteInventory, val blocked: Set<String>) {
        val addresses get() = inventory.addresses + (blocked - inventory.addresses.toSet()).sorted()
    }

    private fun snapshot(): Snapshot {
        val inventory = backend.readInventory()
        val actual = backend.readBlocked()
        val blocked = actual + inventory.permanentlyBlocked
        // A permanent entry cannot silently become an editable/unblocked row after resolver drift.
        if (blocked != actual) {
            backend.writeBlocked(blocked)
            check(backend.readBlocked() == blocked) { "Permanent block could not be restored" }
        }
        if (inventory.defaultsSeeded) return Snapshot(inventory, blocked)

        // Seed the editable list once, including upgrades from the old plain-text inventory.
        // Never write the resolver blocklist here: suggested addresses start unchecked,
        // while any existing blocks keep their actual state.
        val existing = Snapshot(inventory, blocked).addresses
        val additions = DEFAULT_ADDRESSES.filterNot { it in existing }
            .take((256 - existing.size).coerceAtLeast(0))
        val seeded = inventory.copy(addresses = existing + additions, defaultsSeeded = true)
        backend.writeInventory(seeded)
        check(backend.readInventory() == seeded) { "Starter addresses could not be saved" }
        return Snapshot(seeded, blocked)
    }

    fun entries(): List<WebsiteEntry> {
        val state = snapshot()
        return state.addresses.map {
            WebsiteEntry(it, it in state.blocked, it in state.inventory.permanentlyBlocked)
        }
    }

    fun add(input: String): String {
        val address = InternetPolicyController.normalizeHostname(input.trim().removeSuffix("."))
            ?: throw WebsiteInputException(WebsiteInputError.INVALID)
        val state = snapshot()
        if (address in state.addresses) throw WebsiteInputException(WebsiteInputError.DUPLICATE)
        if (state.addresses.size >= 256) throw WebsiteInputException(WebsiteInputError.LIMIT)
        save(state, listOf(address) + state.addresses, state.blocked + address)
        return address
    }

    fun setBlocked(address: String, blocked: Boolean) {
        val state = snapshot()
        check(address in state.addresses) { "Address no longer exists" }
        check(blocked || address !in state.inventory.permanentlyBlocked) { "Website is permanently blocked" }
        save(state, state.addresses, if (blocked) state.blocked + address else state.blocked - address)
    }

    fun remove(address: String) {
        val state = snapshot()
        check(address !in state.inventory.permanentlyBlocked) { "Website is permanently blocked" }
        save(state, state.addresses - address, state.blocked - address)
    }

    fun permanentlyBlock(address: String) {
        val state = snapshot()
        check(address in state.addresses) { "Address no longer exists" }
        if (address in state.inventory.permanentlyBlocked) return

        // Verify enforcement before committing the irreversible UI state. A failed metadata
        // write may leave a temporary block; callers reload rather than assuming success.
        val blocked = state.blocked + address
        if (blocked != state.blocked) backend.writeBlocked(blocked)
        check(backend.readBlocked() == blocked) { "Permanent block could not be verified" }
        val saved = state.inventory.copy(
            addresses = state.addresses,
            permanentlyBlocked = state.inventory.permanentlyBlocked + address,
        )
        backend.writeInventory(saved)
        check(backend.readInventory() == saved) { "Permanent block could not be saved" }
    }

    private fun save(previous: Snapshot, inventory: List<String>, blocked: Set<String>) {
        check(inventory.containsAll(previous.inventory.permanentlyBlocked))
        check(blocked.containsAll(previous.inventory.permanentlyBlocked))
        try {
            // Remember imported addresses before unblocking them. On an interrupted operation,
            // the live resolver file still determines the checkbox state on the next read.
            val saved = previous.inventory.copy(addresses = inventory)
            backend.writeInventory(saved)
            check(backend.readInventory() == saved) { "Address list could not be verified" }
            if (blocked != previous.blocked) backend.writeBlocked(blocked)
            check(backend.readBlocked() == blocked) { "Blocklist could not be verified" }
        } catch (failure: Exception) {
            try {
                backend.writeInventory(previous.inventory.copy(addresses = previous.addresses))
            } catch (rollbackFailure: Exception) {
                failure.addSuppressed(rollbackFailure)
            }
            // Do not guess whether a failed write took effect. Callers must reload actual state.
            throw failure
        }
    }

    companion object {
        val DEFAULT_ADDRESSES = setOf(
            "facebook.com",
            "instagram.com",
            "linkedin.com",
            "pinterest.com",
            "reddit.com",
            "snapchat.com",
            "tiktok.com",
            "twitter.com",
            "x.com",
            "youtube.com",
        )
    }
}
