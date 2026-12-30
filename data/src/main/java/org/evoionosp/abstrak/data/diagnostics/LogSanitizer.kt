package org.evoionosp.abstrak.data.diagnostics
import java.io.IOException
import java.security.cert.CertificateException
import java.util.Collections
import java.util.IdentityHashMap
import javax.net.ssl.SSLException

/**
 * Takes out of log text what could say whose server or account it is, or let someone use it: secrets
 * (tokens, Authorization and refresh-token headers, cookies, passwords), email addresses, and URLs,
 * hostnames, IP addresses and ports. Stack frame lines pass as they are: they hold only code names.
 */
object LogSanitizer {
    const val SERVER = "<server>"
    const val PORT = "<port>"
    const val TOKEN = "<token>"
    const val SECRET = "<secret>"
    const val EMAIL = "<email>"

    fun sanitizeTimberMessage(
        message: String,
        throwable: Throwable?,
    ): String {
        if (throwable == null) return sanitize(message)
        // Timber already appended the trace; only the original message belongs beside the safe throwable.
        val name = throwable.javaClass.name
        val original = if (message.startsWith(name)) "" else message.substringBefore("\n$name", "")
        return sanitize(original, throwable)
    }

    fun sanitize(
        message: String,
        throwable: Throwable?,
    ): String {
        if (throwable == null) return sanitize(message)
        val graph = failureGraph(throwable)
        val details =
            when {
                graph.failures.any { it is SSLException || it is CertificateException } -> {
                    graph.failures.joinToString(" -> ") { it.javaClass.simpleName.ifEmpty { it.javaClass.name } }
                }

                else -> {
                    sanitizedTrace(throwable, graph, graph.truncated || graph.failures.any { it is IOException })
                }
            }
        return sanitize(if (message.isEmpty()) details else "$message\n$details")
    }

    private class FailureGraph(
        val failures: List<Throwable>,
        val truncated: Boolean,
    )

    private fun failureGraph(throwable: Throwable): FailureGraph {
        val failures = mutableListOf<Throwable>()
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        val pending = ArrayDeque<Throwable>()
        pending.add(throwable)
        var truncated = false
        while (pending.isNotEmpty()) {
            val error = pending.removeFirst()
            if (!seen.add(error)) continue
            if (failures.size == MAX_FAILURES) return FailureGraph(failures, true)
            failures += error
            error.cause?.let(pending::addLast)
            val suppressed = error.suppressed
            if (suppressed.size > MAX_FAILURES) truncated = true
            suppressed.take(MAX_FAILURES).forEach(pending::addLast)
        }
        return FailureGraph(failures, truncated)
    }

    private fun sanitizedTrace(
        throwable: Throwable,
        graph: FailureGraph,
        omitMessages: Boolean,
    ): String {
        val copies = IdentityHashMap<Throwable, Throwable>()
        graph.failures.forEach { error ->
            copies[error] =
                object : Throwable(if (omitMessages) null else error.message) {
                    override fun toString(): String = error.javaClass.name + message?.let { ": $it" }.orEmpty()
                }.apply { stackTrace = error.stackTrace }
        }
        graph.failures.forEach { error ->
            val copy = checkNotNull(copies[error])
            copies[error.cause]?.takeIf { it !== copy }?.let(copy::initCause)
            error.suppressed.take(MAX_FAILURES).forEach { suppressed ->
                copies[suppressed]?.takeIf { it !== copy }?.let(copy::addSuppressed)
            }
        }
        return checkNotNull(copies[throwable]).stackTraceToString()
    }

    fun sanitize(text: String): String {
        var certificateBlock = false
        return text.split('\n').joinToString("\n") { line ->
            val frame = STACK_FRAME.matches(line)
            val declared = CERTIFICATE_CONTEXT.containsMatchIn(line)
            val indented = line.firstOrNull()?.isWhitespace() == true
            val certificate = declared || (certificateBlock && indented)
            certificateBlock = !frame && line.isNotBlank() && certificate
            if (frame) line else sanitizeLine(line, certificate)
        }
    }

    private fun sanitizeLine(
        line: String,
        certificate: Boolean,
    ): String {
        val subject = if (certificate) DN_ATTRIBUTES.replace(line, "<certificate>") else line
        val redacted = RULES.fold(subject) { text, (pattern, replacement) -> pattern.replace(text, replacement) }
        val hosts =
            HOST_NAMES.fold(redacted) { text, pattern ->
                pattern.replace(text) { match ->
                    if (CODE_NAME.matches(match.value.removeSuffix(".")) ||
                        CODE_PREFIX.containsMatchIn(text.substring(0, match.range.first))
                    ) {
                        match.value
                    } else {
                        SERVER
                    }
                }
            }
        return SERVER_PORT.replace(hosts, "$1")
    }

    private const val MAX_FAILURES = 32
    private const val HEX = "[0-9a-fA-F]{1,4}"
    private const val IPV4 = "(?:\\d{1,3}\\.){3}\\d{1,3}"
    private val STACK_FRAME =
        Regex("""\s+(?:at [\w$.<>/@-]+\((?:[\w$.-]+|Native Method|Unknown Source)(?::\d+)?\)|\.\.\. \d+ more)\r?""")
    private val CERTIFICATE_CONTEXT =
        Regex(
            """(?i)\b(?:DN\s*:|subjectAltNames\s*:|(?:certificate|subject|issuer)\s*:|Peer certificate chain\b|(?:CN|OU)\s*=[^,;/\r\n]+[,;/]\s*(?:CN|O|OU|L|ST|C)\s*=)""",
        )
    private val DN_ATTRIBUTES = Regex("""(?i)\b(?:CN|O|OU|L|ST|C)\s*=[^\r\n]*""")
    private val CODE_NAME = Regex("""(?:[a-z_][a-z0-9_]*\.)+[A-Z][\w$]*(?:\.[\w$]+)*""")
    private val CODE_PREFIX = Regex("""\b(?:package|class)\s+$""")
    private val SERVER_PORT = Regex("""($SERVER]?):\d{1,5}\b""")
    private val HOST_NAMES =
        listOf(
            Regex("""(?i)(?<![\w.$/@-])[\w-]+(?:\.[\w-]+)*\.(?:local|lan|home\.arpa|com|net|org)\.?(?![\w$.-])"""),
            Regex(
                """(?<![\w.$/@-])(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z][a-z0-9-]*[a-z0-9]\.?(?![\w$-]|\.[\w$])""",
            ),
        )

    private val RULES: List<Pair<Regex, String>> =
        listOf(
            Regex("""(?i)\bUnexpected char 0x[0-9a-f]+ at \d+ in [^\r\n]+ value:[^\r\n]*""") to
                "Invalid HTTP header value",
            Regex("""(?i)\bUnexpected char 0x[0-9a-f]+ at \d+ in header name:[^\r\n]*""") to "Invalid HTTP header name",
            Regex("""(\b(?:[\w$]+\.)*(?:SSL\w*Exception|Certificate\w*Exception)):[^\r\n]*""") to "$1",
            Regex("""(\b(?:[\w$]+\.)*UnknownHostException:\s*)[\w.-]+(?=\s*$)""") to "$1$SERVER",
            Regex("""(?i)\b(authorization|x-refresh-token|set-cookie|cookie)(\s*[:=]\s*)[^\r\n]+""") to "$1$2$SECRET",
            Regex("""(?i)\b(DN|subjectAltNames)\s*:[^\r\n]*""") to "$1: <certificate>",
            Regex("""(?i)\b(?:certificate:\s*)?sha(?:256|1)/[^\r\n]*""") to "<certificate>",
            Regex("""(?i)(\bPinned certificates for\s+)[^:\r\n]+""") to "$1$SERVER",
            // the whole URL: its path and query can name the server or the account too
            Regex("""(?i)\b(?:https?|wss?|ftp)://[^\s\"'<>]+""") to SERVER,
            Regex("""(?i)\bbearer\s+[\w.~+/=-]+""") to "Bearer $TOKEN",
            // Audiobookshelf's access and refresh tokens are JSON Web Tokens
            Regex("""eyJ[\w-]+\.[\w-]+(?:\.[\w-]*)?""") to TOKEN,
            Regex("""(?i)\b([\w-]*token)=[^&\s\"'<>]+""") to "$1=$TOKEN",
            Regex("""(?i)\b([\w-]*password)=[^&\s\"'<>]+""") to "$1=$SECRET",
            Regex("""(?i)(?<![\w.%+-])[\w.%+-]+@(?:[a-z0-9-]+\.)+[a-z]{2,}""") to EMAIL,
            Regex("""(?<![\w:])(?:(?:$HEX(?::$HEX)*)?::(?:$HEX:)*|(?:$HEX:){6})$IPV4(?:%[\w.]+)?(?![\w:])""") to SERVER,
            Regex("""(?<![\w.])$IPV4(?!\.?\w)""") to SERVER,
            Regex(
                """(?<![\w:])(?:(?:$HEX:){7}$HEX|$HEX(?::$HEX)*::(?:$HEX(?::$HEX)*)?|::(?:$HEX(?::$HEX)*)?)(?:%[\w.]+)?(?![\w:])""",
            ) to
                SERVER,
            // where exception messages name a host, even a one-word one ("nas")
            Regex("""(?i)(\bhost\s+\")[^\"]+(\")""") to "$1$SERVER$2",
            Regex("""(?i)(\bhostname\s+)[\w.-]+""") to "$1$SERVER",
            Regex("""(?i)(\b(?:connect|communication)\s+to\s+)[\w.-]+""") to "$1$SERVER",
            Regex("""(?<![\w.-])[\w.-]+(?=/$SERVER)""") to SERVER,
            Regex("""(?<![\w.(/$-])[a-zA-Z][\w-]*(?=:\d{1,5}\b)""") to SERVER,
            Regex("""(?i)\b(port\s+)\d{1,5}\b""") to "$1$PORT",
        )
}
