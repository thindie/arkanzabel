package com.v2ray.ang.dto

/**
 * One fragment-and-noise combination that the `freedom` fragment outbound applies to the proxy
 * connection in order to blunt DPI classification of the handshake.
 *
 * The value shape is v2ray-core's own: ranges are written as `min-max`, and [packets] is either
 * `tlshello`, which splits a TLS ClientHello into chunks, or a count range for a raw record stream.
 *
 * A strategy carries no decision logic. Which strategy applies to which profile is chosen by the
 * caller, and the security layer still constrains [packets].
 */
data class AntiDpiStrategy(
  val id: String,
  val packets: String,
  val length: String,
  val interval: String,
  val noiseType: String,
  val noisePacket: String,
  val noiseDelay: String,
) {
  companion object {
    /** Packets value that fragments a TLS ClientHello. */
    const val PACKETS_TLS_HELLO = "tlshello"

    /**
     * The combination shipped before a strategy catalogue existed. Keeping it as data rather than
     * inline literals lets a future sweep add alternatives without touching the config builder.
     */
    val DEFAULT =
      AntiDpiStrategy(
        id = "default",
        packets = PACKETS_TLS_HELLO,
        length = "50-100",
        interval = "10-20",
        noiseType = "rand",
        noisePacket = "10-20",
        noiseDelay = "10-16",
      )

    /**
     * Builds the effective strategy for one connection. Expert preferences override the [DEFAULT]
     * field by field, so a half-configured expert setting still inherits sensible values.
     */
    fun fromPreferences(
      packets: String?,
      length: String?,
      interval: String?,
    ): AntiDpiStrategy {
      val overridden =
        DEFAULT.copy(
          packets = packets?.takeIf { it.isNotBlank() } ?: DEFAULT.packets,
          length = length?.takeIf { it.isNotBlank() } ?: DEFAULT.length,
          interval = interval?.takeIf { it.isNotBlank() } ?: DEFAULT.interval,
        )
      return if (overridden == DEFAULT) overridden else overridden.copy(id = "custom")
    }
  }
}
