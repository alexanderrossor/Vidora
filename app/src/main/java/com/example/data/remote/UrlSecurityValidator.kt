package com.example.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress

sealed class UrlValidationResult {
    data class Valid(val normalizedUrl: String, val host: String) : UrlValidationResult()
    data object InvalidSyntax : UrlValidationResult()
    data object UnsafeTarget : UrlValidationResult()
}

/**
 * Validates external media and backend URLs to block unsafe schemes and private/loopback SSRF targets,
 * and sanitizes filenames to prevent path traversal.
 */
object UrlSecurityValidator {

    fun validateMediaUrl(rawUrl: String): UrlValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return UrlValidationResult.InvalidSyntax

        val lower = trimmed.lowercase()
        if (lower.startsWith("javascript:") ||
            lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("data:")
        ) {
            return UrlValidationResult.UnsafeTarget
        }

        val parsed = trimmed.toHttpUrlOrNull() ?: return UrlValidationResult.InvalidSyntax
        if (parsed.scheme != "https") {
            return UrlValidationResult.UnsafeTarget
        }

        val host = parsed.host.lowercase()
        if (host.isBlank() || isBlockedHost(host)) {
            return UrlValidationResult.UnsafeTarget
        }

        return UrlValidationResult.Valid(normalizedUrl = parsed.toString(), host = host)
    }

    fun validateBackendBaseUrl(rawUrl: String): UrlValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return UrlValidationResult.InvalidSyntax

        val parsed = trimmed.toHttpUrlOrNull() ?: return UrlValidationResult.InvalidSyntax
        if (parsed.scheme != "https") {
            return UrlValidationResult.UnsafeTarget
        }

        val host = parsed.host.lowercase()
        if (host.isBlank() || isBlockedHost(host)) {
            return UrlValidationResult.UnsafeTarget
        }

        val normalized = if (parsed.toString().endsWith("/")) {
            parsed.toString()
        } else {
            "${parsed}/"
        }
        return UrlValidationResult.Valid(normalizedUrl = normalized, host = host)
    }

    private fun isBlockedHost(host: String): Boolean {
        if (host == "localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host == "0.0.0.0" ||
            host == "::1" ||
            host == "[::1]"
        ) {
            return true
        }

        // Check numeric IPv4/IPv6 literals without performing blocking DNS lookups on the caller thread
        val unbracketed = host.removePrefix("[").removeSuffix("]")
        val isIpLiteral = unbracketed.all { it.isDigit() || it == '.' } || unbracketed.contains(':')
        if (isIpLiteral) {
            val address = runCatching { InetAddress.getByName(unbracketed) }.getOrNull() ?: return true
            if (address.isLoopbackAddress ||
                address.isAnyLocalAddress ||
                address.isLinkLocalAddress ||
                address.isSiteLocalAddress ||
                address.isMulticastAddress
            ) {
                return true
            }
            val bytes = address.address
            if (bytes.size == 4) {
                val first = bytes[0].toInt() and 0xFF
                val second = bytes[1].toInt() and 0xFF
                // Block 169.254.0.0/16 metadata & 100.64.0.0/10 CGNAT
                if (first == 169 && second == 254) return true
                if (first == 100 && second in 64..127) return true
                if (first == 0) return true
            }
        }
        return false
    }

    fun sanitizeFileName(rawName: String, fallback: String = "Vidora_Video"): String {
        val cleaned = rawName
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
            .replace("..", "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .take(80)
        return cleaned.ifBlank { fallback }
    }
}
