package org.evoionosp.abstrak.domain.server.localnetwork

/** An IP address by its bytes: 4 for IPv4, 16 for IPv6. An IPv4-mapped IPv6 address is its IPv4 address. */
class IpAddress private constructor(
    private val bytes: ByteArray,
) {
    val isIpv4: Boolean
        get() = bytes.size == IPV4_BYTES

    /** How many bits the address has: 32 or 128. */
    val bitCount: Int
        get() = bytes.size * Byte.SIZE_BITS

    internal fun bit(index: Int): Boolean =
        (bytes[index / Byte.SIZE_BITS].toInt() shr (7 - index % Byte.SIZE_BITS)) and 1 == 1

    override fun equals(other: Any?): Boolean = other is IpAddress && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = bytes.contentHashCode()

    override fun toString(): String =
        if (isIpv4) {
            bytes.joinToString(".") { (it.toInt() and 0xff).toString() }
        } else {
            (0 until IPV6_GROUPS).joinToString(":") { group ->
                ((bytes[2 * group].toInt() and 0xff shl 8) or (bytes[2 * group + 1].toInt() and 0xff)).toString(16)
            }
        }

    companion object {
        private const val IPV4_BYTES = 4
        private const val IPV6_BYTES = 16
        private const val IPV6_GROUPS = 8
        private const val MAX_GROUP_DIGITS = 4
        private const val MAX_OCTET = 255
        private val IPV4_MAPPED_PREFIX = ByteArray(10) + byteArrayOf(-1, -1)

        /** The address [bytes] hold, as the system's address classes give them; null for a length no address has. */
        fun of(bytes: ByteArray): IpAddress? =
            when (bytes.size) {
                IPV4_BYTES -> IpAddress(bytes.copyOf())
                IPV6_BYTES -> IpAddress(unmapped(bytes))
                else -> null
            }

        /**
         * The address [text] writes out, `192.168.1.10` or `fd00::10` (in brackets too), or null when it isn't one, as
         * with a host name. Only the plain forms count: anything else is left to the system's resolver, as the HTTP
         * clients leave it.
         */
        fun parse(text: String): IpAddress? {
            val literal = text.removeSurrounding("[", "]")
            return if (':' in literal) parseIpv6(literal) else parseIpv4(literal)?.let(::IpAddress)
        }

        private fun isHexDigit(char: Char): Boolean = char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F'

        private fun unmapped(bytes: ByteArray): ByteArray =
            if (bytes.copyOfRange(0, IPV4_MAPPED_PREFIX.size).contentEquals(IPV4_MAPPED_PREFIX)) {
                bytes.copyOfRange(IPV4_MAPPED_PREFIX.size, IPV6_BYTES)
            } else {
                bytes.copyOf()
            }

        private fun parseIpv4(text: String): ByteArray? {
            val octets = text.split('.')
            if (octets.size != IPV4_BYTES) return null
            return octets
                .map { octet ->
                    // no leading zeros: the system reads some of those forms as octal
                    if (octet.isEmpty() || octet.length > 3 || !octet.all { it in '0'..'9' }) return null
                    if (octet.length > 1 && octet.startsWith('0')) return null
                    octet.toInt().takeIf { it <= MAX_OCTET }?.toByte() ?: return null
                }.toByteArray()
        }

        private fun parseIpv6(text: String): IpAddress? {
            val halves = text.split("::")
            if (halves.size > 2) return null
            val head = groups(halves[0], isLast = halves.size == 1) ?: return null
            val tail = if (halves.size == 2) groups(halves[1], isLast = true) ?: return null else emptyList()
            val missing = IPV6_GROUPS - head.size - tail.size
            if (if (halves.size == 2) missing < 1 else missing != 0) return null
            val all = head + List(missing) { 0 } + tail
            val bytes = ByteArray(IPV6_BYTES)
            all.forEachIndexed { index, group ->
                bytes[2 * index] = (group shr 8).toByte()
                bytes[2 * index + 1] = group.toByte()
            }
            return of(bytes)
        }

        /** The 16-bit groups in [text]; the last part may be an IPv4 address, two groups' worth, when [isLast]. */
        private fun groups(
            text: String,
            isLast: Boolean,
        ): List<Int>? {
            if (text.isEmpty()) return emptyList()
            val parts = text.split(':')
            return parts.flatMapIndexed { index, part ->
                val ipv4 = if (isLast && index == parts.lastIndex && '.' in part) parseIpv4(part) else null
                when {
                    ipv4 != null -> {
                        listOf(
                            (ipv4[0].toInt() and 0xff shl 8) or (ipv4[1].toInt() and 0xff),
                            (ipv4[2].toInt() and 0xff shl 8) or (ipv4[3].toInt() and 0xff),
                        )
                    }

                    part.isEmpty() || part.length > MAX_GROUP_DIGITS || !part.all(::isHexDigit) -> {
                        return null
                    }

                    else -> {
                        listOf(part.toInt(16))
                    }
                }
            }
        }
    }
}

/** The addresses that share [address]'s first [length] bits: a subnet, such as `192.168.1.0/24`. */
class IpPrefix(
    private val address: IpAddress,
    val length: Int,
) {
    init {
        require(length in 0..address.bitCount) { "A prefix of $length bits doesn't fit the address" }
    }

    val isIpv4: Boolean
        get() = address.isIpv4

    operator fun contains(other: IpAddress): Boolean =
        other.isIpv4 == address.isIpv4 && (0 until length).all { other.bit(it) == address.bit(it) }

    /** Whether every address of [other] is in this prefix. */
    operator fun contains(other: IpPrefix): Boolean = other.length >= length && other.address in this

    companion object {
        /** The prefix `address/length` writes out, such as `10.0.0.0/8`. */
        fun parse(text: String): IpPrefix {
            val (address, length) = text.split('/')
            return IpPrefix(requireNotNull(IpAddress.parse(address)) { "Not an IP address: $address" }, length.toInt())
        }
    }
}
