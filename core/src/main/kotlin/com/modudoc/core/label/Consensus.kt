package com.modudoc.core.label

/** 한 번 읽은 결과의 글자 하나 (conf: 0~1, 모르면 -1) */
data class ReadChar(val ch: Char, val conf: Float = -1f)

/**
 * 여러 번 읽은 결과를 맞춰 본 글자 하나.
 * @param votes 같은 글자로 읽은 횟수, @param total 읽은 횟수
 * @param alternatives 다르게 읽힌 글자들 (빠짐은 '∅')
 */
data class VotedChar(val ch: Char, val votes: Int, val total: Int, val minConf: Float, val alternatives: Set<Char>) {
    /**
     * 확인이 필요한 글자: 읽을 때마다 결과가 달랐거나(빠짐 포함), 확신도가 아주 낮음.
     * (ML Kit 의 글자별 확신도는 정확히 읽은 글자도 0.3~0.7 로 낮게 나오므로, 일치 여부를 우선으로 본다)
     */
    val needsCheck: Boolean get() = votes < total || alternatives.isNotEmpty() || (minConf in 0f..LOW_CONF)
    /** 모양이 비슷해 헷갈리기 쉬운 글자 (0/O, 1/I, 8/B …) */
    val lookalike: Boolean get() = Consensus.lookalikes(ch).isNotEmpty()

    companion object { const val LOW_CONF = 0.15f }
}

/**
 * 같은 각인을 서로 다른 방법(확대 배율·대비·반전·다른 인식 모델)으로 여러 번 읽고 글자별로 투표한다.
 * 모든 결과가 일치하면 믿을 수 있고, 하나라도 다르면 그 글자를 "확인 필요"로 표시해 사람이 사진과 비교하게 한다.
 */
object Consensus {
    private val GROUPS = listOf("0OQD", "1IL7T", "8B", "5S", "2Z", "6G", "UV", "MN", "KX", "4A", "9G", "3E")

    fun lookalikes(c: Char): Set<Char> = GROUPS.filter { c in it }.flatMap { it.toList() }.toSet() - c

    fun vote(reads: List<List<ReadChar>>): List<VotedChar> {
        val valid = reads.filter { it.isNotEmpty() }
        if (valid.isEmpty()) return emptyList()
        // 기준: 가장 많이 나온 문자열(동률이면 평균 확신도가 높은 것)
        val ref = valid.groupBy { r -> r.joinToString("") { it.ch.toString() } }
            .maxWith(compareBy<Map.Entry<String, List<List<ReadChar>>>>({ it.value.size }, { e -> e.value.first().map { it.conf }.average() }))
            .value.first()
        val n = ref.size
        val votes = IntArray(n)
        val minConf = FloatArray(n) { -1f }
        val alts = Array(n) { HashSet<Char>() }
        for (read in valid) {
            for ((i, j) in align(ref, read)) {
                when {
                    i >= 0 && j >= 0 -> {
                        val rc = read[j]
                        if (rc.ch == ref[i].ch) {
                            votes[i]++
                            if (rc.conf >= 0f) minConf[i] = if (minConf[i] < 0f) rc.conf else minOf(minConf[i], rc.conf)
                        } else alts[i].add(rc.ch)
                    }
                    i >= 0 -> alts[i].add('∅') // 이 읽기에서는 빠짐
                    else -> { // 기준에 없는 글자가 끼어듦 → 이웃 글자를 확인 필요로
                        val k = alignedNeighbor(ref, read, j).coerceIn(0, n - 1)
                        if (n > 0) alts[k].add(read[j].ch)
                    }
                }
            }
        }
        return List(n) { i -> VotedChar(ref[i].ch, votes[i], valid.size, minConf[i], alts[i]) }
    }

    /** 편집 거리 정렬: (기준 위치, 읽기 위치) 쌍 목록, 한쪽이 -1 이면 빠짐/끼어듦 */
    fun align(a: List<ReadChar>, b: List<ReadChar>): List<Pair<Int, Int>> {
        val n = a.size; val m = b.size
        val d = Array(n + 1) { IntArray(m + 1) }
        for (i in 0..n) d[i][0] = i
        for (j in 0..m) d[0][j] = j
        for (i in 1..n) for (j in 1..m) {
            val cost = if (a[i - 1].ch == b[j - 1].ch) 0 else 1
            d[i][j] = minOf(d[i - 1][j - 1] + cost, d[i - 1][j] + 1, d[i][j - 1] + 1)
        }
        val out = ArrayList<Pair<Int, Int>>()
        var i = n; var j = m
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && d[i][j] == d[i - 1][j - 1] + (if (a[i - 1].ch == b[j - 1].ch) 0 else 1)) { out.add(i - 1 to j - 1); i--; j-- }
            else if (i > 0 && d[i][j] == d[i - 1][j] + 1) { out.add(i - 1 to -1); i-- }
            else { out.add(-1 to j - 1); j-- }
        }
        return out.asReversed()
    }

    private fun alignedNeighbor(ref: List<ReadChar>, read: List<ReadChar>, j: Int): Int {
        val pairs = align(ref, read)
        val idx = pairs.indexOfFirst { it.second == j }
        for (k in idx downTo 0) if (pairs[k].first >= 0) return pairs[k].first
        for (k in idx until pairs.size) if (pairs[k].first >= 0) return pairs[k].first
        return 0
    }

    fun text(chars: List<VotedChar>) = chars.joinToString("") { it.ch.toString() }
}
