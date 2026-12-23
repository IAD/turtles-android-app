package com.iad.turtles.core.network

import java.net.URI

sealed interface UrlValidationResult {
    data class Valid(val url: String, val host: String) : UrlValidationResult
    data class Invalid(val reason: String) : UrlValidationResult
}

object UrlValidator {
    const val MAX_URL_LENGTH = 2048

    fun validate(input: String): UrlValidationResult {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return UrlValidationResult.Invalid("URL is empty")
        if (trimmed.length > MAX_URL_LENGTH) return UrlValidationResult.Invalid("URL is too long")
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return UrlValidationResult.Invalid("Malformed URL")
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return UrlValidationResult.Invalid("Only HTTPS URLs are supported")
        }
        if (uri.host.isNullOrBlank()) return UrlValidationResult.Invalid("URL has no host")
        if (uri.rawUserInfo != null) return UrlValidationResult.Invalid("URL credentials are not supported")
        if (uri.port > 65535) return UrlValidationResult.Invalid("Invalid port")
        return UrlValidationResult.Valid(trimmed, uri.host)
    }

    fun resolveRedirect(baseUrl: String, location: String): UrlValidationResult {
        val resolved = try {
            URI(baseUrl).resolve(location).toString()
        } catch (_: Exception) {
            return UrlValidationResult.Invalid("Malformed redirect URL")
        }
        return validate(resolved)
    }
}
