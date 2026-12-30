package org.evoionosp.abstrak.data.diagnostics

/**
 * Takes out of log text what could say whose server or account it is, or let someone use it: secrets
 * (tokens, Authorization and refresh-token headers, cookies, passwords), email addresses, and URLs,
 * hostnames, IP addresses and ports. Stack frame lines pass as they are: they hold only code names.
 */
internal object LogSanitizer {
    const val SERVER = "<server>"
    const val PORT = "<port>"
    const val TOKEN = "<token>"
    const val SECRET = "<secret>"
    const val EMAIL = "<email>"

    fun sanitize(text: String): String =
        text
            .split('\n')
            .joinToString("\n") { line -> if (STACK_FRAME.matches(line)) line else sanitizeLine(line) }

    private fun sanitizeLine(line: String): String =
        RULES.fold(line) { text, (pattern, replacement) -> pattern.replace(text, replacement) }

    private val STACK_FRAME =
        Regex("""\s+(?:at [\w$.<>/@-]+\((?:[\w$.-]+|Native Method|Unknown Source)(?::\d+)?\)|\.\.\. \d+ more)\r?""")

    private const val HEX = "[0-9a-fA-F]{1,4}"

    private val RULES: List<Pair<Regex, String>> =
        listOf(
            Regex("""(?i)\b(authorization|x-refresh-token|set-cookie|cookie)(\s*[:=]\s*)[^\r\n]+""") to "$1$2$SECRET",
            // the whole URL: its path and query can name the server or the account too
            Regex("""(?i)\b(?:https?|wss?|ftp)://[^\s"'<>]+""") to SERVER,
            Regex("""(?i)\bbearer\s+[\w.~+/=-]+""") to "Bearer $TOKEN",
            // Audiobookshelf's access and refresh tokens are JSON Web Tokens
            Regex("""eyJ[\w-]+\.[\w-]+(?:\.[\w-]*)?""") to TOKEN,
            Regex("""(?i)\b([\w-]*token)=[^&\s"'<>]+""") to "$1=$TOKEN",
            Regex("""(?i)\b([\w-]*password)=[^&\s"'<>]+""") to "$1=$SECRET",
            Regex("""(?i)(?<![\w.%+-])[\w.%+-]+@(?:[a-z0-9-]+\.)+[a-z]{2,}""") to EMAIL,
            Regex("""(?<![\w.])(?:\d{1,3}\.){3}\d{1,3}(?!\.?\w)""") to SERVER,
            Regex(
                """(?<![\w:])(?:(?:$HEX:){7}$HEX|$HEX(?::$HEX)*::(?:$HEX(?::$HEX)*)?|::$HEX(?::$HEX)*)(?:%[\w.]+)?(?![\w:])""",
            ) to
                SERVER,
            // where exception messages name a host, even a one-word one ("nas")
            Regex("""(?i)(\bhost\s+")[^"]+(")""") to "$1$SERVER$2",
            Regex("""(?i)(\bhostname\s+)[\w.-]+""") to "$1$SERVER",
            Regex("""(?i)(\b(?:connect|communication)\s+to\s+)[\w.-]+""") to "$1$SERVER",
            Regex("""(?<![\w.-])[\w.-]+(?=/$SERVER)""") to SERVER,
            Regex("""(?<![\w.(/$-])[a-zA-Z][\w-]*(?=:\d{2,5}\b)""") to SERVER,
            // any other dotted lowercase name; a class or package name runs on into ".Name", so it stays
            Regex(
                """(?<![\w.$/@-])(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z][a-z0-9-]*[a-z0-9](?![\w$-]|\.[\w$])""",
            ) to
                SERVER,
            // a self-hosted server's port can say whose it is: it goes with the host or address it's next to
            Regex("""($SERVER]?):\d{1,5}\b""") to "$1",
            Regex("""(?i)\b(port\s+)\d{1,5}\b""") to "$1$PORT",
        )
}
