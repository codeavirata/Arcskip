package app.arcskip.testkit

/**
 * A dependency-free test harness, so the suite runs with nothing but the Kotlin stdlib (no JUnit needed on
 * the build machine or in CI). Tests are plain functions registered by name.
 */
class Harness(private val suite: String) {
    private class Case(val name: String, val body: () -> Unit)

    private val cases = ArrayList<Case>()
    private var checks = 0
    private val failures = ArrayList<String>()
    private var current = ""

    fun test(name: String, body: () -> Unit) {
        cases.add(Case(name, body))
    }

    fun check(cond: Boolean, msg: String) {
        checks++
        if (!cond) failures.add("[$current] $msg")
    }

    fun <T> eq(actual: T, expected: T, msg: String) {
        checks++
        if (actual != expected) failures.add("[$current] $msg: expected <$expected> but was <$actual>")
    }

    fun near(actual: Long, expected: Long, tol: Long, msg: String) {
        checks++
        val d = if (actual > expected) actual - expected else expected - actual
        if (d > tol) failures.add("[$current] $msg: expected $expected +-$tol but was $actual")
    }

    /** Returns the process exit code (0 = all passed). */
    fun run(): Int {
        var crashed = 0
        for (c in cases) {
            current = c.name
            val before = failures.size
            try {
                c.body()
            } catch (t: Throwable) {
                crashed++
                failures.add("[${c.name}] threw $t")
                t.stackTrace.take(4).forEach { failures.add("      at $it") }
            }
            println((if (failures.size == before) "  ok   " else "  FAIL ") + c.name)
        }
        println("$suite: ${cases.size} tests, $checks checks, ${failures.size} failures, $crashed crashed")
        for (f in failures) println("  $f")
        return if (failures.isEmpty()) 0 else 1
    }
}
