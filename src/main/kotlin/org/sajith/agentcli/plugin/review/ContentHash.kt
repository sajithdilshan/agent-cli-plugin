package org.sajith.agentcli.plugin.review

/**
 * Cheap fingerprint of a file's text, used to tell whether a stored comment range is still exact.
 *
 * FNV-1a (64-bit) over the UTF-16 chars: a single pass with no allocation, so hashing a large
 * document takes about a millisecond. It is not meant to be cryptographically strong; a collision
 * only means we trust a stored range that we would otherwise have re-checked.
 */
object ContentHash {
    private const val PREFIX = "fnv64:"
    private const val OFFSET_BASIS = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
    private const val PRIME = 0x100000001b3L

    fun of(text: CharSequence): String {
        var hash = OFFSET_BASIS
        for (i in 0 until text.length) {
            hash = (hash xor text[i].code.toLong()) * PRIME
        }
        return PREFIX + java.lang.Long.toHexString(hash)
    }
}
