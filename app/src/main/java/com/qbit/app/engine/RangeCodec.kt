package com.qbit.app.engine

/**
 * Serializes/parses completed byte ranges as "start-end,start-end" (inclusive),
 * and computes the complement (missing) ranges against a total file size.
 */
object RangeCodec {
    fun encode(ranges: List<LongRange>): String =
        ranges.joinToString(",") { "${it.first}-${it.last}" }

    fun parse(s: String): List<LongRange> {
        if (s.isBlank()) return emptyList()
        return s.split(",").mapNotNull { part ->
            val i = part.indexOf('-')
            if (i <= 0) return@mapNotNull null
            val a = part.substring(0, i).toLongOrNull() ?: return@mapNotNull null
            val b = part.substring(i + 1).toLongOrNull() ?: return@mapNotNull null
            if (b >= a) a..b else null
        }
    }

    /** Sorts and merges overlapping/adjacent ranges. */
    fun merge(ranges: List<LongRange>): List<LongRange> {
        if (ranges.isEmpty()) return emptyList()
        val sorted = ranges.filter { !it.isEmpty() }.sortedBy { it.first }
        val out = mutableListOf<LongRange>()
        var cur = sorted.first()
        for (r in sorted.drop(1)) {
            if (r.first <= cur.last + 1) {
                cur = cur.first..maxOf(cur.last, r.last)
            } else {
                out.add(cur)
                cur = r
            }
        }
        out.add(cur)
        return out
    }

    /** Returns byte ranges in [0, total) not covered by [completed]. */
    fun missing(total: Long, completed: List<LongRange>): List<LongRange> {
        if (total <= 0) return emptyList()
        val merged = merge(completed)
        val out = mutableListOf<LongRange>()
        var next = 0L
        for (r in merged) {
            if (r.last < 0) continue
            if (r.first > next) out.add(next until r.first)
            if (r.last + 1 > next) next = r.last + 1
        }
        if (next < total) out.add(next until total)
        return out
    }
}
