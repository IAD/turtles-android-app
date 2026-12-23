package com.iad.turtles.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlValidatorTest {
    @Test
    fun acceptsHttpsUrl() {
        val result = UrlValidator.validate("https://example.com/turtle.jpg")
        assertTrue(result is UrlValidationResult.Valid)
        assertEquals("example.com", (result as UrlValidationResult.Valid).host)
    }

    @Test
    fun rejectsHttpAndOtherSchemes() {
        assertTrue(UrlValidator.validate("http://example.com/a.jpg") is UrlValidationResult.Invalid)
        assertTrue(UrlValidator.validate("ftp://example.com/a.jpg") is UrlValidationResult.Invalid)
        assertTrue(UrlValidator.validate("file:///tmp/a.jpg") is UrlValidationResult.Invalid)
    }

    @Test
    fun rejectsMalformedAndUnsafeUrls() {
        assertTrue(UrlValidator.validate("") is UrlValidationResult.Invalid)
        assertTrue(UrlValidator.validate("not a url") is UrlValidationResult.Invalid)
        assertTrue(UrlValidator.validate("https://") is UrlValidationResult.Invalid)
        assertTrue(UrlValidator.validate("https://user:pass@example.com/a.jpg") is UrlValidationResult.Invalid)
        assertTrue(UrlValidator.validate("https://example.com/" + "a".repeat(3000)) is UrlValidationResult.Invalid)
    }

    @Test
    fun resolvesRelativeRedirectAndRequiresHttps() {
        val valid = UrlValidator.resolveRedirect("https://example.com/a/b.jpg", "../c.jpg")
        assertTrue(valid is UrlValidationResult.Valid)
        assertEquals("https://example.com/c.jpg", (valid as UrlValidationResult.Valid).url)
        val invalid = UrlValidator.resolveRedirect("https://example.com/a.jpg", "http://other.example/b.jpg")
        assertTrue(invalid is UrlValidationResult.Invalid)
    }
}

class MediaDownloadPolicyTest {
    @Test
    fun classifiesContentTypes() {
        assertEquals(MediaKind.IMAGE, MediaDownloadPolicy.kindForContentType("image/jpeg"))
        assertEquals(MediaKind.IMAGE, MediaDownloadPolicy.kindForContentType("IMAGE/PNG; charset=binary"))
        assertEquals(MediaKind.VIDEO, MediaDownloadPolicy.kindForContentType("video/mp4"))
        assertNull(MediaDownloadPolicy.kindForContentType("text/html"))
        assertNull(MediaDownloadPolicy.kindForContentType(null))
    }

    @Test
    fun enforcesSizeLimits() {
        assertEquals(50L * 1024 * 1024, MediaDownloadPolicy.maxBytes(MediaKind.IMAGE))
        assertEquals(500L * 1024 * 1024, MediaDownloadPolicy.maxBytes(MediaKind.VIDEO))
        assertFalse(MediaDownloadPolicy.exceedsLimit(MediaKind.IMAGE, MediaDownloadPolicy.IMAGE_MAX_BYTES))
        assertTrue(MediaDownloadPolicy.exceedsLimit(MediaKind.IMAGE, MediaDownloadPolicy.IMAGE_MAX_BYTES + 1))
        assertTrue(MediaDownloadPolicy.exceedsLimit(MediaKind.VIDEO, -1))
        assertFalse(MediaDownloadPolicy.exceedsLimit(MediaKind.VIDEO, MediaDownloadPolicy.VIDEO_MAX_BYTES))
    }

    @Test
    fun sanitizesFileNames() {
        assertEquals("turtle.jpg", MediaDownloadPolicy.sanitizeFileName("turtle.jpg"))
        assertEquals("evil.jpg", MediaDownloadPolicy.sanitizeFileName("../../evil.jpg"))
        assertEquals("my_file.jpg", MediaDownloadPolicy.sanitizeFileName("my file.jpg"))
        assertEquals("download", MediaDownloadPolicy.sanitizeFileName("..."))
        assertEquals(80, MediaDownloadPolicy.sanitizeFileName("a".repeat(200)).length)
    }
}
