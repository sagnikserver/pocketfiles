package com.pocketfiles.explorer.zip

data class ValidatedZipPath(
    val segments: List<String>,
    val normalizedPath: String,
    val isDirectory: Boolean
)

class UnsafeZipPathException(
    val entryName: String,
    val reason: String
) : SecurityException("Rejected unsafe ZIP entry \"$entryName\": $reason")

object ZipPathValidator {

    private const val MAX_PATH_LENGTH = 1024
    private const val MAX_DEPTH = 64

    fun validate(rawName: String, isDirectoryHint: Boolean = rawName.endsWith("/") || rawName.endsWith("\\")): ValidatedZipPath {
        if (rawName.isEmpty()) {
            throw UnsafeZipPathException(rawName, "Entry name is empty.")
        }
        if (rawName.length > MAX_PATH_LENGTH) {
            throw UnsafeZipPathException(rawName, "Entry path exceeds maximum allowed length.")
        }
        if (rawName.any { it == '\u0000' || it.code < 0x20 }) {
            throw UnsafeZipPathException(rawName, "Entry path contains invalid control characters.")
        }

        val unified = rawName.replace('\\', '/')
        if (unified.startsWith("/")) {
            throw UnsafeZipPathException(rawName, "Absolute paths are not allowed.")
        }

        // Reject Windows drive prefixes like "C:" or colon-separated stream tricks
        val rawSegments = unified.split('/')
        val cleanSegments = ArrayList<String>(rawSegments.size)

        for ((index, seg) in rawSegments.withIndex()) {
            val isTrailingEmpty = index == rawSegments.lastIndex && seg.isEmpty()
            if (isTrailingEmpty) continue

            if (seg.isEmpty()) {
                throw UnsafeZipPathException(rawName, "Entry path contains empty path segments.")
            }
            if (seg == "." || seg == "..") {
                throw UnsafeZipPathException(rawName, "Parent directory traversal (..) is not allowed.")
            }
            if (seg.contains(':')) {
                throw UnsafeZipPathException(rawName, "Drive letters or colons are not allowed in entry names.")
            }
            cleanSegments.add(seg)
        }

        if (cleanSegments.isEmpty()) {
            throw UnsafeZipPathException(rawName, "Entry resolves to root without a file or folder name.")
        }
        if (cleanSegments.size > MAX_DEPTH) {
            throw UnsafeZipPathException(rawName, "Entry directory depth exceeds limit.")
        }

        val normalized = cleanSegments.joinToString("/") + if (isDirectoryHint) "/" else ""
        return ValidatedZipPath(
            segments = cleanSegments,
            normalizedPath = normalized,
            isDirectory = isDirectoryHint
        )
    }
}
