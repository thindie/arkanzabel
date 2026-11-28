package com.v2ray.ang.dto

/**
 * uTLS ClientHello fingerprints that evasive anti-DPI mode can assign to a profile that ships
 * without an `fp` parameter.
 *
 * A single fingerprint shared by every user is a fleet-wide JA3 match: one blocklist entry takes
 * the whole population down. Rotation spreads profiles across mainstream browser hellos so that a
 * single match cannot catch them all. The pick is deterministic per profile, so a profile keeps
 * one identity across connections and reconnects. For the same reason `randomized` is deliberately
 * absent: uTLS generates a fresh hello for it at every handshake.
 *
 * This enum models only the rotation space. [ConnectionProfile.fingerPrint] stays a free-form
 * string because providers ship values outside this set.
 */
enum class EvasiveFingerprint(val value: String) {
  CHROME("chrome"),
  FIREFOX("firefox"),
  EDGE("edge"),
  SAFARI("safari"),
  ;

  companion object {
    /**
     * A fingerprint for one profile seed, stable across reloads and process restarts. Pass
     * [ConnectionProfile.evasiveSeed].
     */
    fun forSeed(seed: String): EvasiveFingerprint = entries[rotateIndex(seed, entries.size)]
  }
}

/**
 * Bucket index in a list of [size] for one profile seed, stable across reloads and process
 * restarts. [String.hashCode] is too weak for a remainder: structured seeds like
 * `subscription-N|server-N` collide modulo small sizes, so the bits are mixed by a murmur3
 * finalizer first. The remainder itself is kept non-negative. Shared by every evasive rotation
 * axis so a profile keeps one deterministic bucket across them.
 */
internal fun rotateIndex(
  seed: String,
  size: Int,
): Int {
  val mixed = mixBits(seed)
  return ((mixed % size) + size) % size
}

/** Murmur3 32-bit finalizer. Overflow is intentional and wraps in [Int]. */
private fun mixBits(seed: String): Int {
  val a = seed.hashCode()
  val b = (a xor (a ushr 16)) * 0x85ebca6b.toInt()
  val c = (b xor (b ushr 13)) * 0xc2b2ae35.toInt()
  return c xor (c ushr 16)
}
