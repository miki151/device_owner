package eu.dumbdroid.deviceowner.policy

private class WebsiteBackend : WebsiteBlocklistBackend {
    var blocked = emptySet<String>()
    var inventory = emptySet<String>()
    var defaultsSeeded = true
    var permanent = emptySet<String>()
    var failInventory = false
    var ignoreInventory = false
    var failAfterInventoryWrite = false
    var failBlocked = false
    var ignoreBlocked = false
    var failAfterBlockedWrite = false
    var failRead = false
    var blockWrites = 0
    override fun readBlocked(): Set<String> { check(!failRead); return blocked }
    override fun readInventory(): WebsiteInventory {
        check(!failRead)
        return WebsiteInventory(inventory.toList(), defaultsSeeded, permanent)
    }
    override fun writeInventory(value: WebsiteInventory) {
        check(!failInventory)
        if (ignoreInventory) return
        inventory = value.addresses.toSet()
        defaultsSeeded = value.defaultsSeeded
        permanent = value.permanentlyBlocked.toSet()
        check(!failAfterInventoryWrite)
    }
    override fun writeBlocked(addresses: Set<String>) {
        blockWrites++
        check(!failBlocked)
        if (!ignoreBlocked) blocked = addresses.toSet()
        check(!failAfterBlockedWrite)
    }
}

private fun expectWebsite(actual: Any?, expected: Any?) = check(actual == expected) {
    "Expected <$expected>, got <$actual>"
}

private fun expectFailure(block: () -> Unit): Exception {
    try { block() } catch (e: Exception) { return e }
    error("Expected failure")
}

fun main() {
    var count = 0
    fun test(name: String, run: (WebsiteBackend, WebsiteBlocklistController) -> Unit) {
        val backend = WebsiteBackend()
        run(backend, WebsiteBlocklistController(backend))
        println("PASS $name")
        count++
    }
    test("new websites appear first and retain their order after serialization and restart") { b, c ->
        b.inventory = setOf("a.example", "m.example")
        c.add("z.example")
        c.add("y.example")
        val expected = listOf("y.example", "z.example", "a.example", "m.example")
        expectWebsite(c.entries().map { it.address }, expected)
        val restored = WebsiteInventory.decode(b.readInventory().encode())
        expectWebsite(restored.addresses, expected)
        b.inventory = restored.addresses.toSet()
        expectWebsite(WebsiteBlocklistController(b).entries().map { it.address }, expected)
    }
    test("toggling and permanently blocking preserve display order") { _, c ->
        c.add("a.example"); c.add("z.example")
        c.setBlocked("z.example", false)
        c.permanentlyBlock("a.example")
        expectWebsite(c.entries(), listOf(WebsiteEntry("z.example", false), WebsiteEntry("a.example", true, true)))
        c.add("m.example")
        expectWebsite(c.entries().map { it.address }, listOf("m.example", "z.example", "a.example"))
    }
    test("imported resolver entries append without sorting the saved list") { b, c ->
        b.inventory = setOf("z.example", "a.example")
        b.blocked = setOf("y.example", "b.example")
        expectWebsite(c.entries().map { it.address }, listOf("z.example", "a.example", "b.example", "y.example"))
        c.setBlocked("z.example", true)
        expectWebsite(WebsiteInventory.decode(b.readInventory().encode()).addresses,
            listOf("z.example", "a.example", "b.example", "y.example"))
    }
    test("failed addition restores the previous display order") { b, c ->
        b.inventory = setOf("z.example", "a.example")
        b.failBlocked = true
        expectFailure { c.add("m.example") }
        expectWebsite(c.entries().map { it.address }, listOf("z.example", "a.example"))
        expectWebsite(WebsiteInventory.decode(b.readInventory().encode()).addresses, listOf("z.example", "a.example"))
    }
    test("inventory codec preserves legacy lists and new permanent markers") { _, _ ->
        expectWebsite(WebsiteInventory.decode("example.com\n"), WebsiteInventory(listOf("example.com")))
        expectWebsite(WebsiteInventory.decode("# social-media-defaults-v1\nexample.com"),
            WebsiteInventory(listOf("example.com"), true))
        val saved = WebsiteInventory(listOf("a.example", "b.example"), true, setOf("b.example"))
        expectWebsite(WebsiteInventory.decode(saved.encode()), saved)
        expectWebsite(WebsiteInventory.decode(WebsiteInventory(emptyList(), true).encode()),
            WebsiteInventory(emptyList(), true))
        expectFailure { WebsiteInventory.decode("!https://example.com") }
    }
    test("permanent blocking applies to an unchecked address and survives recreation") { b, c ->
        c.add("example.com"); c.setBlocked("example.com", false)
        c.permanentlyBlock("example.com")
        expectWebsite(b.blocked, setOf("example.com"))
        expectWebsite(WebsiteBlocklistController(b).entries(), listOf(WebsiteEntry("example.com", true, true)))
    }
    test("permanent blocking upgrades an existing temporary block") { b, c ->
        c.add("example.com")
        val writes = b.blockWrites
        c.permanentlyBlock("example.com")
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", true, true)))
        expectWebsite(b.blockWrites, writes)
        c.permanentlyBlock("example.com")
        expectWebsite(b.blockWrites, writes)
    }
    test("controller refuses to unblock or remove permanent entries") { b, c ->
        c.add("example.com"); c.permanentlyBlock("example.com")
        expectFailure { c.setBlocked("example.com", false) }
        expectFailure { c.remove("example.com") }
        expectWebsite(b.blocked, setOf("example.com"))
        expectWebsite(b.permanent, setOf("example.com"))
    }
    test("editing other addresses preserves permanent blocks and metadata") { b, c ->
        c.add("keep.example"); c.permanentlyBlock("keep.example")
        c.add("other.example"); c.setBlocked("other.example", false); c.remove("other.example")
        expectWebsite(c.entries(), listOf(WebsiteEntry("keep.example", true, true)))
        expectWebsite(b.blocked, setOf("keep.example"))
    }
    test("permanent enforcement failures do not lock an unchecked entry") { b, c ->
        c.add("example.com"); c.setBlocked("example.com", false)
        b.failBlocked = true
        expectFailure { c.permanentlyBlock("example.com") }
        b.failBlocked = false
        b.ignoreBlocked = true
        expectFailure { c.permanentlyBlock("example.com") }
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", false)))
        expectWebsite(b.permanent, emptySet<String>())
    }
    test("permanent metadata failures leave an editable temporary block") { b, c ->
        c.add("example.com"); c.setBlocked("example.com", false)
        b.failInventory = true
        expectFailure { c.permanentlyBlock("example.com") }
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", true)))
        b.failInventory = false
        b.ignoreInventory = true
        expectFailure { c.permanentlyBlock("example.com") }
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", true)))
    }
    test("committed permanent state stays locked even if the write reports an error") { b, c ->
        c.add("example.com")
        b.failAfterInventoryWrite = true
        expectFailure { c.permanentlyBlock("example.com") }
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", true, true)))
        expectFailure { c.remove("example.com") }
    }
    test("lost resolver entries are restored from permanent metadata") { b, c ->
        c.add("example.com"); c.permanentlyBlock("example.com")
        b.blocked = setOf("external.example")
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", true, true), WebsiteEntry("external.example", true)))
        expectWebsite(b.blocked, setOf("example.com", "external.example"))
        b.blocked = emptySet()
        b.ignoreBlocked = true
        expectFailure { c.entries() }
        expectWebsite(b.permanent, setOf("example.com"))
    }
    test("starter migration preserves permanent metadata") { b, c ->
        b.inventory = setOf("reddit.com")
        b.permanent = setOf("reddit.com")
        b.blocked = setOf("reddit.com")
        b.defaultsSeeded = false
        expectWebsite(c.entries().filter { it.permanent }, listOf(WebsiteEntry("reddit.com", true, true)))
        expectWebsite(b.permanent, setOf("reddit.com"))
        expectWebsite(b.blockWrites, 0)
    }
    test("starter addresses are unchecked and never written to the resolver") { b, c ->
        b.defaultsSeeded = false
        val entries = c.entries()
        expectWebsite(entries.map { it.address }.toSet(), WebsiteBlocklistController.DEFAULT_ADDRESSES)
        check(entries.all { !it.blocked })
        expectWebsite(b.defaultsSeeded, true)
        expectWebsite(b.blocked, emptySet<String>())
        expectWebsite(b.blockWrites, 0)
        expectWebsite(WebsiteBlocklistController(b).entries(), entries)
    }
    test("upgrading merges suggestions without changing existing blocks or remembered addresses") { b, c ->
        b.defaultsSeeded = false
        b.inventory = setOf("custom.example", "facebook.com")
        b.blocked = setOf("reddit.com", "blocked.example")
        val entries = c.entries()
        expectWebsite(entries.filter { it.blocked }.map { it.address }.toSet(), b.blocked)
        expectWebsite(entries.map { it.address }.toSet(), WebsiteBlocklistController.DEFAULT_ADDRESSES +
            setOf("custom.example", "blocked.example"))
        expectWebsite(b.blockWrites, 0)
    }
    test("removing every starter address stays empty after restart") { b, c ->
        b.defaultsSeeded = false
        c.entries().forEach { c.remove(it.address) }
        expectWebsite(WebsiteBlocklistController(b).entries(), emptyList<WebsiteEntry>())
        expectWebsite(b.defaultsSeeded, true)
        expectWebsite(b.blockWrites, 0)
    }
    test("checking a suggested address persists without reintroducing removed suggestions") { b, c ->
        b.defaultsSeeded = false
        c.entries()
        c.remove("facebook.com")
        c.setBlocked("reddit.com", true)
        val entries = WebsiteBlocklistController(b).entries()
        check(entries.none { it.address == "facebook.com" })
        expectWebsite(entries.filter { it.blocked }, listOf(WebsiteEntry("reddit.com", true)))
        expectWebsite(b.blocked, setOf("reddit.com"))
    }
    test("seeding respects existing capacity and does not add suggestions later") { b, c ->
        b.defaultsSeeded = false
        b.inventory = (1..256).map { "site$it.example" }.toSet()
        expectWebsite(c.entries().size, 256)
        expectWebsite(b.defaultsSeeded, true)
        c.remove("site1.example")
        expectWebsite(WebsiteBlocklistController(b).entries().size, 255)
        expectWebsite(b.blockWrites, 0)
    }
    test("failed or ignored seed writes do not enable blocks or claim success") { b, c ->
        b.defaultsSeeded = false
        b.blocked = setOf("example.com")
        b.failInventory = true
        expectFailure { c.entries() }
        expectWebsite(b.defaultsSeeded, false)
        b.failInventory = false
        b.ignoreInventory = true
        expectFailure { c.entries() }
        expectWebsite(b.defaultsSeeded, false)
        expectWebsite(b.blockWrites, 0)
        expectWebsite(b.blocked, setOf("example.com"))
        b.ignoreInventory = false
        check(c.entries().any { it.address == "example.com" && it.blocked })
    }
    test("existing resolver entries import checked and sorted without writes") { b, c ->
        b.blocked = setOf("z.example", "a.example")
        expectWebsite(c.entries(), listOf(WebsiteEntry("a.example", true), WebsiteEntry("z.example", true)))
        expectWebsite(b.blockWrites, 0)
    }
    test("adding normalizes and immediately blocks; recreation preserves state") { b, c ->
        expectWebsite(c.add("  EXAMPLE.COM.  "), "example.com")
        expectWebsite(b.blocked, setOf("example.com"))
        expectWebsite(WebsiteBlocklistController(b).entries(), listOf(WebsiteEntry("example.com", true)))
    }
    test("unchecking an imported entry remembers it across recreation") { b, c ->
        b.blocked = setOf("example.com", "other.example")
        c.setBlocked("example.com", false)
        expectWebsite(b.blocked, setOf("other.example"))
        val restored = WebsiteBlocklistController(b)
        expectWebsite(restored.entries(), listOf(WebsiteEntry("example.com", false), WebsiteEntry("other.example", true)))
        restored.setBlocked("example.com", true)
        expectWebsite(b.blocked, setOf("example.com", "other.example"))
    }
    test("remove deletes checked and unchecked entries, preserving other blocks") { b, c ->
        c.add("one.example"); c.add("two.example"); c.add("keep.example")
        c.setBlocked("two.example", false)
        c.remove("one.example"); c.remove("two.example")
        expectWebsite(c.entries(), listOf(WebsiteEntry("keep.example", true)))
        expectWebsite(b.blocked, setOf("keep.example"))
    }
    test("duplicate validation includes unchecked and normalized addresses") { b, c ->
        c.add("example.com"); c.setBlocked("example.com", false)
        val writes = b.blockWrites
        val error = expectFailure { c.add("EXAMPLE.COM.") } as WebsiteInputException
        expectWebsite(error.reason, WebsiteInputError.DUPLICATE)
        expectWebsite(b.blockWrites, writes)
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", false)))
    }
    test("invalid input never changes either store") { b, c ->
        for (input in listOf("", "localhost", "https://example.com", "example.com/path", "example.com:443", "1.1.1.1", "a..com", "-a.com")) {
            expectWebsite((expectFailure { c.add(input) } as WebsiteInputException).reason, WebsiteInputError.INVALID)
        }
        expectWebsite(b.blockWrites, 0)
        expectWebsite(b.inventory, emptySet<String>())
    }
    test("limit includes remembered unchecked addresses") { b, c ->
        b.inventory = (1..256).map { "site$it.example" }.toSet()
        expectWebsite((expectFailure { c.add("another.example") } as WebsiteInputException).reason, WebsiteInputError.LIMIT)
        c.remove("site1.example")
        c.add("another.example")
        expectWebsite(c.entries().size, 256)
    }
    test("inventory failure prevents changing enforcement") { b, c ->
        b.blocked = setOf("example.com")
        b.failInventory = true
        expectFailure { c.setBlocked("example.com", false) }
        expectWebsite(b.blocked, setOf("example.com"))
        expectWebsite(b.blockWrites, 0)
    }
    test("resolver write failure rolls inventory back and keeps original checkbox") { b, c ->
        b.blocked = setOf("example.com")
        b.failBlocked = true
        expectFailure { c.remove("example.com") }
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", true)))
        expectFailure { c.add("new.example") }
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", true)))
    }
    test("silently ignored resolver writes are detected") { b, c ->
        b.blocked = setOf("example.com")
        b.ignoreBlocked = true
        expectFailure { c.setBlocked("example.com", false) }
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", true)))
    }
    test("write followed by error reloads actual state and retains unchecked entry") { b, c ->
        b.blocked = setOf("example.com")
        b.failAfterBlockedWrite = true
        expectFailure { c.setBlocked("example.com", false) }
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", false)))
    }
    test("external resolver changes determine checkboxes and import new entries") { b, c ->
        c.add("example.com")
        b.blocked = setOf("external.example")
        expectWebsite(c.entries(), listOf(WebsiteEntry("example.com", false), WebsiteEntry("external.example", true)))
    }
    test("read failure never becomes an empty writable list") { b, c ->
        b.blocked = setOf("example.com")
        b.failRead = true
        expectFailure { c.entries() }
        expectFailure { c.add("new.example") }
        expectFailure { c.remove("example.com") }
        expectWebsite(b.blockWrites, 0)
    }
    println("$count website blocklist tests passed")
}
