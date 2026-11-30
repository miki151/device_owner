package eu.dumbdroid.deviceowner.policy

/** Models most-restrictive Boolean resolution and the engine's unchanged-policy shortcut. */
private class Engine : HiddenPolicyBackend {
    data class App(
        var own: Boolean? = null,
        var other: Boolean? = null,
        var resolved: Boolean? = null,
        var actual: Boolean = false,
    )

    val apps = mutableMapOf("clock" to App())
    val writes = mutableListOf<Pair<String, Boolean>>()
    val ignoredWrites = mutableSetOf<Int>()
    val unenforcedWrites = mutableSetOf<Int>()
    val rejectedWrites = mutableSetOf<Int>()
    val throwsAfterWrite = mutableSetOf<Int>()
    val failedReads = mutableSetOf<Int>()
    var unreadableFrom = Int.MAX_VALUE
    private var reads = 0

    override fun read(packageName: String): HiddenPolicySnapshot {
        reads++
        check(reads !in failedReads && reads < unreadableFrom) { "Cannot read policy" }
        val app = apps.getValue(packageName)
        return HiddenPolicySnapshot(app.own, app.resolved, app.other == true, app.actual)
    }

    override fun write(packageName: String, hidden: Boolean) {
        writes += packageName to hidden
        val call = writes.size
        if (call in rejectedWrites) throw SecurityException("Policy access denied")
        if (call in ignoredWrites) return // E.g. a policy-exempt package.
        val app = apps.getValue(packageName)
        app.own = hidden
        val resolved = hidden || app.other == true
        if (resolved != app.resolved && call !in unenforcedWrites) app.actual = resolved
        app.resolved = resolved
        check(call !in throwsAfterWrite) { "Transport failed after saving policy" }
    }

    fun change(hidden: Boolean): PolicyChangeResult =
        HiddenPolicyController(this) { _, _, _, _ -> }.setHidden("clock", hidden)

    fun expectResult(hidden: Boolean, expected: PolicyChangeResult, requests: List<Boolean>) {
        val result = change(hidden)
        check(result == expected) { "Expected $expected, got $result" }
        check(writes == requests.map { "clock" to it }) { "Unexpected writes: $writes" }
    }
}

fun main() {
    var passed = 0
    fun scenario(name: String, test: Engine.() -> Unit) {
        try {
            Engine().test()
            passed++
            println("PASS: $name")
        } catch (error: Throwable) {
            throw AssertionError("Failed: $name", error)
        }
    }

    scenario("block records and enforces our own policy") {
        expectResult(true, PolicyChangeResult.APPLIED, listOf(true))
        check(read("clock").confirms(true))
    }
    scenario("unblock records false and unhides") {
        apps["clock"] = Engine.App(own = true, resolved = true, actual = true)
        expectResult(false, PolicyChangeResult.APPLIED, listOf(false))
        check(!read("clock").actualHidden)
    }
    scenario("another controller's false cannot override our block") {
        apps["clock"] = Engine.App(other = false, resolved = false)
        expectResult(true, PolicyChangeResult.APPLIED, listOf(true))
        check(apps.getValue("clock").other == false)
        check(read("clock").actualHidden)
    }
    scenario("unblocking our restriction preserves another controller's true") {
        apps["clock"] = Engine.App(own = true, other = true, resolved = true, actual = true)
        expectResult(false, PolicyChangeResult.BLOCKED_BY_OTHER, listOf(false))
        check(read("clock").confirms(false))
        check(read("clock").actualHidden)
    }
    scenario("a false request is recorded even with no prior own entry and another block") {
        apps["clock"] = Engine.App(other = true, resolved = true, actual = true)
        expectResult(false, PolicyChangeResult.BLOCKED_BY_OTHER, listOf(false))
        check(read("clock").ownHidden == false)
    }
    scenario("adopt a legacy hidden flag before clearing cached false, only for edited app") {
        apps["clock"] = Engine.App(other = false, resolved = false, actual = true)
        val untouched = Engine.App(other = false, resolved = false, actual = true)
        apps["untouched"] = untouched.copy()
        expectResult(false, PolicyChangeResult.APPLIED, listOf(true, false))
        check(read("clock").confirms(false) && !read("clock").actualHidden)
        check(apps["untouched"] == untouched)
    }
    scenario("legacy hidden flag without any policy needs only a false write") {
        apps["clock"] = Engine.App(actual = true)
        expectResult(false, PolicyChangeResult.APPLIED, listOf(false))
        check(!read("clock").actualHidden)
    }
    scenario("blocking a legacy hidden flag adopts it into policy") {
        apps["clock"] = Engine.App(other = false, resolved = false, actual = true)
        expectResult(true, PolicyChangeResult.APPLIED, listOf(true))
        check(read("clock").confirms(true))
    }
    scenario("unreadable initial state prevents all writes") {
        failedReads += 1
        expectResult(true, PolicyChangeResult.VERIFICATION_FAILED, emptyList())
    }
    scenario("an ignored request never reports success") {
        ignoredWrites += 1
        expectResult(true, PolicyChangeResult.FAILED, listOf(true))
        check(read("clock").ownHidden == null)
    }
    scenario("rejected request leaves consistent state alone") {
        rejectedWrites += 1
        expectResult(true, PolicyChangeResult.FAILED, listOf(true))
        check(!read("clock").actualHidden)
    }
    scenario("failed hide enforcement recovers policy to pre-operation visible state") {
        unenforcedWrites += 1
        expectResult(true, PolicyChangeResult.FAILED, listOf(true, false))
        check(read("clock").confirms(false) && !read("clock").actualHidden)
    }
    scenario("failed legacy unhide retains adopted block with a consistent true policy") {
        apps["clock"] = Engine.App(other = false, resolved = false, actual = true)
        unenforcedWrites += 2
        expectResult(false, PolicyChangeResult.FAILED, listOf(true, false, true))
        check(read("clock").confirms(true) && read("clock").actualHidden)
    }
    scenario("failed adoption stops before attempting unhide") {
        apps["clock"] = Engine.App(other = false, resolved = false, actual = true)
        rejectedWrites += 1
        expectResult(false, PolicyChangeResult.FAILED, listOf(true, true))
        check(read("clock").confirms(true))
    }
    scenario("failed recovery reports unverified state and is attempted only once") {
        unenforcedWrites += 1
        ignoredWrites += 2
        expectResult(true, PolicyChangeResult.VERIFICATION_FAILED, listOf(true, false))
        check(!read("clock").isConsistent)
    }
    scenario("a transient read error cannot turn uncertain write into reported success") {
        failedReads += 2
        expectResult(true, PolicyChangeResult.FAILED, listOf(true))
        check(read("clock").confirms(true))
    }
    scenario("unavailable verification triggers one recovery and an explicit failure") {
        unreadableFrom = 2
        expectResult(true, PolicyChangeResult.VERIFICATION_FAILED, listOf(true, false))
        check(!apps.getValue("clock").actual)
    }
    scenario("exception after consistent policy change does not trigger unnecessary recovery") {
        throwsAfterWrite += 1
        expectResult(true, PolicyChangeResult.FAILED, listOf(true))
        check(read("clock").confirms(true))
    }
    scenario("unchanged request succeeds when policy and visibility already agree") {
        apps["clock"] = Engine.App(own = true, resolved = true, actual = true)
        expectResult(true, PolicyChangeResult.APPLIED, listOf(true))
    }
    scenario("unchanged resolution still records our separate policy entry") {
        apps["clock"] = Engine.App(other = true, resolved = true, actual = true)
        expectResult(true, PolicyChangeResult.APPLIED, listOf(true))
        check(read("clock").ownHidden == true)
    }
    println("$passed policy scenarios passed")
}
