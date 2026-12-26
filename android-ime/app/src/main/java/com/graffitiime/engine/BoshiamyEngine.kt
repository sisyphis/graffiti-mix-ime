package com.graffitiime.engine

data class CinMeta(
    val ename: String = "custom",
    val cname: String = "自訂 .cin",
    val selkey: String = "1234567890"
)

data class ParsedCin(
    val meta: CinMeta,
    val entries: Map<String, List<String>>,
    val entryCount: Int
)

data class BoshiamyCandidate(
    val text: String,
    val code: String,
    val exact: Boolean
)

interface BoshiamyStore {
    val cname: String
    val entryCount: Int
    fun getExact(code: String): List<String>
    fun getByPrefix(prefix: String, limit: Int): List<Pair<String, String>>
    fun hasPrefix(prefix: String): Boolean
}

/**
 * Standard OpenVanilla / XCIN / gcin .cin parser.
 */
object CinParser {
    fun parse(text: String): ParsedCin {
        val clean = text.removePrefix("\uFEFF")
        var ename = "custom"
        var cname = "自訂 .cin"
        var selkey = "1234567890"
        val table = LinkedHashMap<String, MutableList<String>>()
        var inChardef = false
        var entryCount = 0

        for (rawLine in clean.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue

            if (line.startsWith("%")) {
                val parts = line.split(Regex("\\s+"))
                val dir = parts[0].lowercase()
                when (dir) {
                    "%ename" -> if (parts.size >= 2) ename = parts.drop(1).joinToString(" ")
                    "%cname" -> if (parts.size >= 2) cname = parts.drop(1).joinToString(" ")
                    "%selkey" -> if (parts.size >= 2) selkey = parts[1]
                    "%chardef" -> inChardef = parts.getOrNull(1)?.lowercase() == "begin"
                    "%keyname" -> inChardef = false
                }
                continue
            }

            if (!inChardef) continue

            val sepIdx = line.indexOfFirst { it.isWhitespace() }
            if (sepIdx <= 0) continue
            val key = line.substring(0, sepIdx).lowercase()
            val value = line.substring(sepIdx).trim()
            if (value.isEmpty()) continue

            val list = table.getOrPut(key) { ArrayList() }
            if (!list.contains(value)) {
                list.add(value)
                entryCount++
            }
        }

        return ParsedCin(CinMeta(ename, cname, selkey), table, entryCount)
    }
}

class InMemoryBoshiamyStore(parsed: ParsedCin) : BoshiamyStore {
    override val cname: String = parsed.meta.cname
    override val entryCount: Int = parsed.entryCount
    private val map: Map<String, List<String>> = parsed.entries

    override fun getExact(code: String): List<String> = map[code].orEmpty()

    override fun getByPrefix(prefix: String, limit: Int): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(limit)
        for ((k, words) in map) {
            if (k.length > prefix.length && k.startsWith(prefix)) {
                for (w in words) {
                    out.add(k to w)
                    if (out.size >= limit) return out
                }
            }
        }
        return out
    }

    override fun hasPrefix(prefix: String): Boolean = map.keys.any { it.startsWith(prefix) }
}

/**
 * Boshiamy (嘸蝦米) radical buffer & lookup engine.
 */
class BoshiamyEngine(private var store: BoshiamyStore) {

    var buffer: String = ""
        private set

    val tableName: String get() = store.cname
    val entryCount: Int get() = store.entryCount

    fun setStore(newStore: BoshiamyStore) {
        store = newStore
        buffer = ""
    }

    fun clear() {
        buffer = ""
    }

    fun backspace(): Boolean {
        if (buffer.isNotEmpty()) {
            buffer = buffer.dropLast(1)
            return true
        }
        return false
    }

    /**
     * Append a lowercase radical letter a-z.
     * Supports classic Boshiamy 'v' second-candidate selection when buffer+'v' is not a valid radical.
     * Returns committed text if auto-selected, else null.
     */
    fun appendChar(ch: String): String? {
        val lower = ch.lowercase()
        if (lower == "v" && buffer.isNotEmpty()) {
            val withV = buffer + "v"
            val exactNow = store.getExact(buffer)
            if (exactNow.size >= 2 && store.getExact(withV).isEmpty() && !store.hasPrefix(withV)) {
                val chosen = exactNow[1]
                buffer = ""
                return chosen
            }
        }
        if (buffer.length < 5) {
            buffer += lower
        }
        return null
    }

    fun commitTop(): String? {
        if (buffer.isEmpty()) return null
        val cands = getCandidates()
        val chosen = if (cands.isNotEmpty()) cands[0].text else buffer
        buffer = ""
        return chosen
    }

    fun commitCandidate(index: Int): String? {
        val cands = getCandidates()
        if (index !in cands.indices) return null
        val chosen = cands[index].text
        buffer = ""
        return chosen
    }

    fun getCandidates(limit: Int = 16): List<BoshiamyCandidate> {
        if (buffer.isEmpty()) return emptyList()
        val results = ArrayList<BoshiamyCandidate>(limit)
        val seen = HashSet<String>()

        for (w in store.getExact(buffer)) {
            if (seen.add(w)) {
                results.add(BoshiamyCandidate(w, buffer, exact = true))
            }
        }

        if (results.size < limit) {
            for ((k, w) in store.getByPrefix(buffer, limit - results.size + 4)) {
                if (seen.add(w)) {
                    results.add(BoshiamyCandidate(w, k, exact = false))
                    if (results.size >= limit) break
                }
            }
        }
        return results
    }
}
