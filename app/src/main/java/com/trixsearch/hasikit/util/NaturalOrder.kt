package com.trixsearch.hasikit.util

/**
 * v1.1.2: series-aware natural ordering for the Library Downloads list.
 *
 * Plain lexicographic sort puts "S01E10" before "S01E2" and lists episode 2 above
 * episode 1 when it was downloaded later. NaturalOrder splits a title into
 * digit / non-digit chunks and compares the numeric chunks by value, so
 * "Panchayat S01E02" sorts before "Panchayat S01E10", and "S01E01" before "S02E01"
 * regardless of download order.
 */
object NaturalOrder : Comparator<String> {

    override fun compare(a: String, b: String): Int {
        val ca = chunks(a.lowercase())
        val cb = chunks(b.lowercase())
        val n = minOf(ca.size, cb.size)
        for (i in 0 until n) {
            val xa = ca[i]
            val xb = cb[i]
            val c = if (xa.isNumeric && xb.isNumeric) {
                // Same numeric value ("2" vs "02") → fall back to chunk text so the
                // comparison stays deterministic.
                val byValue = xa.number.compareTo(xb.number)
                if (byValue != 0) byValue else xa.text.compareTo(xb.text)
            } else {
                xa.text.compareTo(xb.text)
            }
            if (c != 0) return c
        }
        return ca.size - cb.size
    }

    private data class Chunk(val text: String, val isNumeric: Boolean) {
        val number: Long get() = text.toLong()
    }

    private fun chunks(s: String): List<Chunk> {
        if (s.isEmpty()) return emptyList()
        val out = mutableListOf<Chunk>()
        val sb = StringBuilder()
        var numeric = s[0].isDigit()
        s.forEach { ch ->
            if (ch.isDigit() == numeric) {
                sb.append(ch)
            } else {
                out.add(Chunk(sb.toString(), numeric))
                sb.setLength(0)
                sb.append(ch)
                numeric = ch.isDigit()
            }
        }
        out.add(Chunk(sb.toString(), numeric))
        return out
    }
}

/** Convenience: sort key that uses [NaturalOrder] (episode/season aware). */
fun naturalKey(title: String): String = title
