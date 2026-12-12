package app.vsmobile.library

/**
 * Case-insensitive "natural" order: digit runs compare by numeric value (leading zeros ignored,
 * arbitrary length), everything else compares case-insensitively. Ties fall back to the raw string.
 */
val naturalOrder: Comparator<String> = Comparator { a, b ->
    val result = compareNatural(a, b)
    if (result != 0) result else a.compareTo(b)
}

private fun compareNatural(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i].isDigit() && b[j].isDigit()) {
            val iEnd = digitRunEnd(a, i)
            val jEnd = digitRunEnd(b, j)
            val da = a.substring(i, iEnd).trimStart('0')
            val db = b.substring(j, jEnd).trimStart('0')
            val c = if (da.length != db.length) da.length.compareTo(db.length) else da.compareTo(db)
            if (c != 0) return c
            i = iEnd
            j = jEnd
        } else {
            val ca = a[i].lowercaseChar()
            val cb = b[j].lowercaseChar()
            if (ca != cb) return ca.compareTo(cb)
            i++
            j++
        }
    }
    return (a.length - i).compareTo(b.length - j)
}

private fun digitRunEnd(s: String, start: Int): Int {
    var k = start
    while (k < s.length && s[k].isDigit()) k++
    return k
}
