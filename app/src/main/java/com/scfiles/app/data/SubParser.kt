package com.scfiles.app.data

data class SubCue(val s: Long, val e: Long, val text: String)

/** SRT + WebVTT (the bot serves both from /dl/). Times in ms. */
object SubParser {
    private val time = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})""")

    private fun ms(h: String, m: String, s: String, f: String): Long =
        (h.ifEmpty { "0" }.toLong() * 3600 + m.toLong() * 60 + s.toLong()) * 1000 + f.padEnd(3, '0').take(3).toLong()

    fun clean(t: String): String =
        t.replace(Regex("<[^>]+>"), "").replace(Regex("\\{[^}]*\\}"), "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").trim()

    fun parse(raw: String): List<SubCue> {
        val text = raw.trimStart('\uFEFF').replace("\r\n", "\n").replace('\r', '\n')
        val out = ArrayList<SubCue>()
        for (block in text.split(Regex("\n{2,}"))) {
            val lines = block.split('\n')
            val ti = lines.indexOfFirst { "-->" in it }
            if (ti < 0) continue
            val m = time.find(lines[ti]) ?: continue
            val g = m.groupValues
            val body = clean(lines.drop(ti + 1).joinToString("\n"))
            if (body.isNotEmpty()) out += SubCue(ms(g[1], g[2], g[3], g[4]), ms(g[5], g[6], g[7], g[8]), body)
        }
        return out.sortedBy { it.s }
    }

    /** The cue showing at time t (ms), or null. */
    fun at(cues: List<SubCue>, t: Long): SubCue? {
        var lo = 0; var hi = cues.size - 1; var idx = -1
        while (lo <= hi) { val m = (lo + hi) ushr 1; if (cues[m].s <= t) { idx = m; lo = m + 1 } else hi = m - 1 }
        var i = idx
        while (i >= 0 && i > idx - 4) { if (cues[i].e >= t) return cues[i]; i-- }
        return null
    }
}
