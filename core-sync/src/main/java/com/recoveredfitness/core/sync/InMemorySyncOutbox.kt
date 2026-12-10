package com.recoveredfitness.core.sync

/** Volatile [SyncOutbox] for tests and tools. The app persists its outbox in SQLite instead. */
class InMemorySyncOutbox : SyncOutbox {
    private class Row(val seq: Long, val change: ChangeDto, var attempts: Int = 0, var next: Long = 0, var error: String? = null, var failed: Boolean = false, var done: Boolean = false)
    private val rows = ArrayList<Row>()
    private val versions = HashMap<String, Int>()
    private var nextSeq = 1L
    override var pullCursor: Long = 0

    override fun append(change: ChangeDto): Long = Row(nextSeq++, change).also(rows::add).seq
    override fun due(nowMillis: Long, limit: Int): List<OutboxEntry> {
        val failedIds = rows.filter { it.failed && !it.done }.map { it.change.id }.toSet()
        val seen = HashSet<String>(); val out = ArrayList<OutboxEntry>()
        for (r in rows) {
            if (r.done) continue
            if (failedIds.contains(r.change.id)) continue // a failed change blocks later changes of the same activity so order is kept
            if (r.failed) continue
            if (!seen.add(r.change.id)) continue // only the oldest unfinished entry of an activity
            if (r.next <= nowMillis) out += OutboxEntry(r.seq, r.change.id, r.change, r.attempts, r.next, r.error)
            if (out.size == limit) break
        }
        return out
    }
    override fun complete(seq: Long) { rows.first { it.seq == seq }.done = true }
    override fun reschedule(seq: Long, attempts: Int, nextAttemptAtMillis: Long, error: String) { rows.first { it.seq == seq }.apply { this.attempts = attempts; next = nextAttemptAtMillis; this.error = error } }
    override fun fail(seq: Long, error: String) { rows.first { it.seq == seq }.apply { failed = true; this.error = error } }
    override fun retryFailed(): Int { val f = rows.filter { it.failed && !it.done }; f.forEach { it.failed = false; it.attempts = 0; it.next = 0; it.error = null }; return f.size }
    override fun earliestAttempt(seqs: List<Long>): Long? = rows.filter { it.seq in seqs && !it.failed && !it.done }.minOfOrNull { it.next }
    override fun counts() = OutboxCounts(rows.count { !it.done && !it.failed }, rows.count { it.failed })
    override fun latestVersion(activityId: String) = versions[activityId]
    override fun setLatestVersion(activityId: String, version: Int) { versions[activityId] = version }
}
