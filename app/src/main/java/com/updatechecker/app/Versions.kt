package com.updatechecker.app

private val NUMBERS = Regex("""\d+(\.\d+)*""")

/** Compares the number part of two version names ("v1.10-beta" is 1.10). Null when one has no number. */
fun compareVersions(a: String, b: String): Int? {
    val x = NUMBERS.find(a)?.value?.split('.') ?: return null
    val y = NUMBERS.find(b)?.value?.split('.') ?: return null
    for (i in 0 until maxOf(x.size, y.size)) {
        val p = x.getOrElse(i) { "0" }.toBigInteger()
        val q = y.getOrElse(i) { "0" }.toBigInteger()
        if (p != q) return p.compareTo(q)
    }
    return 0
}

/**
 * [latestCode] is 0 when the source does not tell it (GitHub). With a code, both the code and the name
 * must be newer: builds for other phone types share the name but have other codes.
 */
fun isNewer(installedName: String, installedCode: Long, latestName: String, latestCode: Long): Boolean {
    val names = compareVersions(latestName, installedName)
    return if (latestCode > 0) latestCode > installedCode && (names == null || names > 0)
    else names != null && names > 0
}
