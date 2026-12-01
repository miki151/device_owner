package eu.dumbdroid.deviceowner.policy

import android.content.Context
import android.os.Process
import android.util.AtomicFile
import java.io.File

/** The matching resolver/init/SELinux update owns this directory. No separate PIN or DNS service. */
class DomainBlocklist(context: Context) : WebsiteBlocklistBackend {
    private val directory = File("/data/misc/dumberos")
    private val file = AtomicFile(File(directory, "blocked_domains"))
    private val inventory = AtomicFile(File(context.noBackupFilesDir, "website_addresses"))
    val available: Boolean get() = Process.myUserHandle().identifier == 0 && directory.canWrite()

    fun read(): String =
        if (file.exists()) file.readFully().toString(Charsets.UTF_8) else ""

    private fun parse(input: String): Set<String> = input.lineSequence().map(String::trim)
        .filter(String::isNotEmpty).map {
            checkNotNull(InternetPolicyController.normalizeHostname(it.removeSuffix("."))) {
                "Invalid stored website address"
            }
        }.toSortedSet()

    override fun readBlocked(): Set<String> = parse(read())

    override fun writeBlocked(addresses: Set<String>) = save(addresses.sorted().joinToString("\n"))

    override fun readInventory(): WebsiteInventory {
        if (!inventory.exists()) return WebsiteInventory(emptyList())
        return WebsiteInventory.decode(inventory.readFully().toString(Charsets.UTF_8))
    }

    override fun writeInventory(value: WebsiteInventory) {
        check(available) { "The DumberOS resolver update is required" }
        val normalized = value.encode()
        inventory.write { it.write(normalized.toByteArray(Charsets.UTF_8)) }
        check(readInventory() == value) { "Address list could not be verified" }
    }

    fun save(input: String) {
        check(available) { "The DumberOS resolver update is required" }
        val domains = input.lineSequence().map(String::trim).filter(String::isNotEmpty).map {
            requireNotNull(InternetPolicyController.normalizeHostname(it.removeSuffix("."))) {
                "Enter domains only, one per line (for example reddit.com)"
            }
        }.toSortedSet()
        require(domains.size <= 256) { "Use at most 256 domains" }
        val normalized = domains.joinToString("\n")
        file.write { it.write(normalized.toByteArray(Charsets.UTF_8)) }
        check(read() == normalized) { "The blocklist could not be verified" }
    }

}
