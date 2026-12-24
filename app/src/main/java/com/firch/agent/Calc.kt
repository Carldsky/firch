package com.firch.agent

/**
 * Kalkulator dari kalimat: "berapa 5 kali 7", "25 persen dari 80 ribu", "what is 12 plus 30 divided by 3".
 * Angka dalam kata sudah diubah ke digit oleh [Slang.numbers].
 */
object Calc {
    private val ops = mapOf(
        "tambah" to "+", "ditambah" to "+", "plus" to "+", "+" to "+",
        "kurang" to "-", "dikurang" to "-", "dikurangi" to "-", "minus" to "-", "-" to "-",
        "kali" to "*", "dikali" to "*", "dikalikan" to "*", "x" to "*", "times" to "*", "*" to "*", "×" to "*",
        "bagi" to "/", "dibagi" to "/", "/" to "/", ":" to "/", "divided" to "/", "over" to "/"
    )
    private val multipliers = mapOf(
        "ribu" to 1e3, "rb" to 1e3, "k" to 1e3, "thousand" to 1e3, "juta" to 1e6, "jt" to 1e6, "million" to 1e6,
        "miliar" to 1e9, "milyar" to 1e9, "billion" to 1e9, "ratus" to 1e2, "hundred" to 1e2
    )
    private val skip = setOf(
        "berapa", "hitung", "hitungin", "what", "is", "s", "whats", "how", "much", "calculate", "hasil", "hasilnya",
        "sama", "dengan", "equals", "by", "itu", "dong", "ya", "firch", "tolong", "please", "coba", "adalah", "the"
    )

    /** Hasil hitungan, atau null jika kalimatnya bukan soal hitungan. */
    fun evaluate(text: String): Double? {
        val raw = text.lowercase().replace(",", ".")
            .replace(Regex("(\\d)([+*/×x:-])(\\d)"), "$1 $2 $3")
            .replace(Regex("(\\d)([+*/×x:-])(\\d)"), "$1 $2 $3")
        val words = raw.split(" ").filter { it.isNotEmpty() }
        if (words.none { it.toDoubleOrNull() != null }) return null
        // "25 persen dari 80" / "25 percent of 80"
        val pi = words.indexOfFirst { it == "persen" || it == "percent" || it == "%" }
        if (pi > 0) {
            val p = words[pi - 1].toDoubleOrNull() ?: return null
            val rest = words.drop(pi + 1).dropWhile { it in setOf("dari", "of") }
            val base = evaluateWords(rest, needOp = false) ?: return null
            return p / 100 * base
        }
        return evaluateWords(words)
    }

    private fun evaluateWords(words: List<String>, needOp: Boolean = true): Double? {
        val tokens = mutableListOf<Any>() // Double atau String operator
        var i = 0
        var sawOp = false
        while (i < words.size) {
            val w = words[i]
            val n = w.toDoubleOrNull()
            when {
                n != null -> {
                    var v = n
                    while (i + 1 < words.size && words[i + 1] in multipliers) {
                        v *= multipliers.getValue(words[i + 1]); i++
                    }
                    if (tokens.lastOrNull() is Double) return null
                    tokens += v
                }
                w in ops -> {
                    if (tokens.isEmpty() || tokens.last() !is Double) return null
                    tokens += ops.getValue(w)
                    sawOp = true
                }
                w in skip -> {}
                else -> return null
            }
            i++
        }
        if ((needOp && !sawOp) || tokens.lastOrNull() !is Double) return null
        // Kali/bagi dulu, baru tambah/kurang.
        val sum = mutableListOf<Any>(tokens[0])
        var k = 1
        while (k < tokens.size) {
            val op = tokens[k] as String
            val v = tokens[k + 1] as Double
            if (op == "*" || op == "/") {
                val prev = sum.removeAt(sum.size - 1) as Double
                if (op == "/" && v == 0.0) return null
                sum += if (op == "*") prev * v else prev / v
            } else {
                sum += op; sum += v
            }
            k += 2
        }
        var total = sum[0] as Double
        var j = 1
        while (j < sum.size) {
            val v = sum[j + 1] as Double
            total = if (sum[j] == "+") total + v else total - v
            j += 2
        }
        return total
    }

    /** 12.0 → "12", 3.333 → "3.33", 1500000 → "1,500,000". */
    fun format(v: Double): String {
        val rounded = Math.round(v * 100) / 100.0
        return if (rounded == Math.floor(rounded) && Math.abs(rounded) < 1e15)
            String.format(java.util.Locale.US, "%,d", rounded.toLong())
        else String.format(java.util.Locale.US, "%,.2f", rounded).trimEnd('0').trimEnd('.')
    }
}
