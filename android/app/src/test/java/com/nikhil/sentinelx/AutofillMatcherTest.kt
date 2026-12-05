package com.nikhil.sentinelx

import android.text.InputType
import com.nikhil.sentinelx.autofill.AutofillMatcher
import com.nikhil.sentinelx.autofill.AutofillParser
import com.nikhil.sentinelx.autofill.FieldKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the autofill heuristics. These decide which credentials are *offered*
 * (never released — the biometric gate does that), so the tests document the
 * exact judgement calls: generous enough to find "Netflix" on netflix.com,
 * never matching a login against the browser's own package, and treating a
 * missing domain inside a browser as "offer nothing".
 */
class AutofillMatcherTest {

    // ── Domain core ──────────────────────────────────────────────────────────

    @Test
    fun `domain core strips www and tld`() {
        assertEquals("netflix", AutofillMatcher.domainCore("www.netflix.com"))
        assertEquals("netflix", AutofillMatcher.domainCore("netflix.com"))
    }

    @Test
    fun `domain core survives subdomains and country tlds`() {
        assertEquals("google", AutofillMatcher.domainCore("accounts.google.co.in"))
        assertEquals("hdfcbank", AutofillMatcher.domainCore("netbanking.hdfcbank.com"))
        assertEquals("amazon", AutofillMatcher.domainCore("www.amazon.in"))
    }

    @Test
    fun `domain core tolerates scheme, path and port`() {
        assertEquals("netflix", AutofillMatcher.domainCore("https://www.netflix.com/in/login"))
        assertEquals("localhost", AutofillMatcher.domainCore("localhost:8080"))
    }

    // ── Matching by domain ───────────────────────────────────────────────────

    @Test
    fun `site label matches its domain`() {
        assertTrue(AutofillMatcher.matches("Netflix", "www.netflix.com", "com.android.chrome"))
        assertTrue(AutofillMatcher.matches("HDFC Bank", "netbanking.hdfcbank.com", "com.android.chrome"))
    }

    @Test
    fun `gmail alias reaches the google domain`() {
        assertTrue(AutofillMatcher.matches("Gmail", "mail.google.com", "com.android.chrome"))
        assertTrue(AutofillMatcher.matches("Gmail", "accounts.google.com", "com.android.chrome"))
    }

    @Test
    fun `unrelated domain does not match`() {
        assertFalse(AutofillMatcher.matches("Netflix", "www.amazon.in", "com.android.chrome"))
    }

    @Test
    fun `domain wins over package when both are present`() {
        // Inside Chrome on amazon.in, a login named Chrome must not appear.
        assertFalse(AutofillMatcher.matches("Chrome", "www.amazon.in", "com.android.chrome"))
    }

    // ── Matching by package ──────────────────────────────────────────────────

    @Test
    fun `app package segment matches the site label`() {
        assertTrue(AutofillMatcher.matches("Netflix", null, "com.netflix.mediaclient"))
        assertTrue(AutofillMatcher.matches("Instagram", null, "com.instagram.android"))
    }

    @Test
    fun `browser without a domain matches nothing`() {
        // The page identity is unknown — offering anything risks the wrong site.
        assertFalse(AutofillMatcher.matches("Netflix", null, "com.android.chrome"))
        assertFalse(AutofillMatcher.matches("Firefox", null, "org.mozilla.firefox"))
    }

    @Test
    fun `generic package segments never match`() {
        assertFalse(AutofillMatcher.matches("Android", null, "com.netflix.mediaclient"))
    }

    @Test
    fun `one letter site labels never match`() {
        assertFalse(AutofillMatcher.matches("N", null, "com.netflix.mediaclient"))
    }

    // ── Suggested site names for capture ─────────────────────────────────────

    @Test
    fun `capture suggests the domain core, capitalised`() {
        assertEquals("Netflix", AutofillMatcher.suggestedSiteName("www.netflix.com", "com.android.chrome", "Chrome"))
    }

    @Test
    fun `capture falls back to the app label, then the package`() {
        assertEquals("Some App", AutofillMatcher.suggestedSiteName(null, "com.vendor.someapp", "Some App"))
        assertEquals("Someapp", AutofillMatcher.suggestedSiteName(null, "com.vendor.someapp", null))
    }

    // ── Field classification ─────────────────────────────────────────────────

    private fun classify(
        hints: List<String> = emptyList(),
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        idEntry: String? = null,
        hintText: String? = null,
        htmlTag: String? = null,
        htmlAttrs: List<Pair<String, String>> = emptyList()
    ) = AutofillParser.classify(hints, inputType, idEntry, hintText, htmlTag, htmlAttrs)

    @Test
    fun `explicit autofill hints win`() {
        assertEquals(FieldKind.PASSWORD, classify(hints = listOf("password")))
        assertEquals(FieldKind.PASSWORD, classify(hints = listOf("current-password")))
        assertEquals(FieldKind.PASSWORD, classify(hints = listOf("new-password")))
        assertEquals(FieldKind.USERNAME, classify(hints = listOf("username")))
        assertEquals(FieldKind.USERNAME, classify(hints = listOf("emailAddress")))
    }

    @Test
    fun `html input types from browsers are honoured`() {
        assertEquals(
            FieldKind.PASSWORD,
            classify(htmlTag = "input", htmlAttrs = listOf("type" to "password"))
        )
        assertEquals(
            FieldKind.USERNAME,
            classify(htmlTag = "input", htmlAttrs = listOf("type" to "email"))
        )
        assertEquals(
            FieldKind.USERNAME,
            classify(htmlTag = "input", htmlAttrs = listOf("type" to "text", "name" to "login_id"))
        )
    }

    @Test
    fun `html buttons and checkboxes are ignored`() {
        assertEquals(FieldKind.OTHER, classify(htmlTag = "input", htmlAttrs = listOf("type" to "submit")))
        assertEquals(FieldKind.OTHER, classify(htmlTag = "input", htmlAttrs = listOf("type" to "checkbox")))
    }

    @Test
    fun `password keyboard input types are recognised`() {
        val textPassword = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val numberPin = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        val email = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        assertEquals(FieldKind.PASSWORD, classify(inputType = textPassword))
        assertEquals(FieldKind.PASSWORD, classify(inputType = numberPin))
        assertEquals(FieldKind.USERNAME, classify(inputType = email))
    }

    @Test
    fun `view id and hint text are the last resort`() {
        assertEquals(FieldKind.PASSWORD, classify(idEntry = "et_password"))
        assertEquals(FieldKind.USERNAME, classify(hintText = "Email or phone"))
        assertEquals(FieldKind.OTHER, classify(idEntry = "search_box"))
    }

    @Test
    fun `plain text field with no signals is not a login field`() {
        assertEquals(FieldKind.OTHER, classify())
    }
}
