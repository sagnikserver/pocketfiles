package com.pocketfiles.explorer.updater

data class UpdateManifest(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val apkName: String,
    val apkUrl: String,
    val apkSha256: String?,
    val apkSizeBytes: Long,
    val releaseNotes: String
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(
        val manifest: UpdateManifest,
        val installedVersionCode: Long,
        val installedVersionName: String
    ) : UpdateCheckResult()

    data class UpToDate(
        val installedVersionCode: Long,
        val installedVersionName: String,
        val latestVersionName: String?,
        val latestVersionCode: Long?
    ) : UpdateCheckResult()

    data class Error(val message: String) : UpdateCheckResult()
}

data class DownloadProgress(
    val bytesDownloaded: Long,
    val totalBytes: Long
)

sealed class UpdateDownloadResult {
    data class ReadyToInstall(
        val apkFilePath: String,
        val manifest: UpdateManifest,
        val signerSha256: String
    ) : UpdateDownloadResult()

    data object Cancelled : UpdateDownloadResult()
    data class Error(val message: String) : UpdateDownloadResult()
}

object RepoSlugValidator {
    private val SLUG_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

    fun normalize(raw: String): String? {
        var cleaned = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .trim('/')
        if (cleaned.endsWith(".git")) {
            cleaned = cleaned.removeSuffix(".git")
        }
        return cleaned.takeIf { SLUG_REGEX.matches(it) }
    }
}

object UpdateManifestParser {

    fun parseVersionJson(
        rawJson: String,
        fallbackReleaseNotes: String = ""
    ): UpdateManifest {
        val map = MiniJsonObjectParser.parseFlatObject(rawJson)
        val packageName = (map["packageName"] as? String)?.trim().orEmpty()
        val versionCode = (map["versionCode"] as? Number)?.toLong() ?: -1L
        val versionName = (map["versionName"] as? String)?.trim().orEmpty()
        val apkName = (map["apkName"] as? String)?.trim().orEmpty()
        val apkUrl = (map["apkUrl"] as? String)?.trim().orEmpty()
        val apkSha256 = (map["apkSha256"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val apkSizeBytes = (map["apkSizeBytes"] as? Number)?.toLong() ?: -1L
        val releaseNotes = (map["releaseNotes"] as? String)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: fallbackReleaseNotes.trim()

        require(packageName.isNotEmpty()) { "version.json missing packageName" }
        require(versionCode > 0L) { "version.json missing valid versionCode" }
        require(versionName.isNotEmpty()) { "version.json missing versionName" }
        require(apkUrl.startsWith("https://", ignoreCase = true)) {
            "version.json apkUrl must use HTTPS"
        }

        return UpdateManifest(
            packageName = packageName,
            versionCode = versionCode,
            versionName = versionName,
            apkName = apkName.ifEmpty { "update.apk" },
            apkUrl = apkUrl,
            apkSha256 = apkSha256,
            apkSizeBytes = apkSizeBytes,
            releaseNotes = releaseNotes
        )
    }
}

/**
 * Pure-Kotlin JSON object parser so manifest parsing is 100% unit-testable on the JVM
 * without relying on Android's stubbed org.json.
 */
internal object MiniJsonObjectParser {

    fun parseFlatObject(json: String): Map<String, Any?> {
        val reader = Reader(json)
        reader.skipWhitespace()
        reader.expect('{')
        val result = LinkedHashMap<String, Any?>()
        reader.skipWhitespace()
        if (reader.peek() == '}') {
            reader.next()
            return result
        }
        while (true) {
            reader.skipWhitespace()
            val key = reader.readString()
            reader.skipWhitespace()
            reader.expect(':')
            reader.skipWhitespace()
            val value = reader.readValue()
            result[key] = value
            reader.skipWhitespace()
            when (val ch = reader.next()) {
                ',' -> continue
                '}' -> break
                else -> throw IllegalArgumentException("Expected ',' or '}' in JSON, got '$ch'")
            }
        }
        return result
    }

    private class Reader(private val src: String) {
        private var pos = 0

        fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        fun peek(): Char = if (pos < src.length) src[pos] else '\u0000'

        fun next(): Char {
            if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
            return src[pos++]
        }

        fun expect(expected: Char) {
            val actual = next()
            if (actual != expected) {
                throw IllegalArgumentException("Expected '$expected' in JSON, got '$actual'")
            }
        }

        fun readValue(): Any? {
            return when (val ch = peek()) {
                '"' -> readString()
                '{' -> skipNested('{', '}')
                '[' -> skipNested('[', ']')
                't' -> {
                    expectLiteral("true")
                    true
                }
                'f' -> {
                    expectLiteral("false")
                    false
                }
                'n' -> {
                    expectLiteral("null")
                    null
                }
                '-', in '0'..'9' -> readNumber()
                else -> throw IllegalArgumentException("Unexpected JSON token starting with '$ch'")
            }
        }

        fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                val ch = next()
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        val esc = next()
                        when (esc) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = buildString { repeat(4) { append(next()) } }
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("Invalid JSON escape '\\$esc'")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
        }

        private fun readNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '.' ||
                    src[pos] == 'e' || src[pos] == 'E' || src[pos] == '+' || src[pos] == '-')
            ) {
                pos++
            }
            val token = src.substring(start, pos)
            return token.toLongOrNull() ?: token.toDouble()
        }

        private fun expectLiteral(lit: String) {
            for (c in lit) expect(c)
        }

        private fun skipNested(open: Char, close: Char): Any? {
            expect(open)
            var depth = 1
            while (depth > 0) {
                when (next()) {
                    '"' -> {
                        pos--
                        readString()
                    }
                    open -> depth++
                    close -> depth--
                }
            }
            return null
        }
    }
}
