package com.nikhil.sentinelx.autofill

/**
 * Pure matching logic between vault logins and whoever is asking to be filled —
 * a web domain when a browser is asking, a package name when an app is.
 *
 * Kept free of Android types so the unit tests can pin every heuristic. The
 * philosophy: `siteName` is the user's own free-text label ("Netflix",
 * "Gmail"), so matching is by the *core* name on each side. A false positive
 * costs one extra suggestion behind a biometric prompt; a false negative costs
 * a manual copy-paste — so the heuristics leans slightly generous, but never
 * matches a login against a browser app itself.
 */
object AutofillMatcher {

    /** Country-style second-level labels: `google.co.in` → core is `google`, not `co`. */
    private val SECOND_LEVEL = setOf("co", "com", "net", "org", "gov", "ac", "edu", "or", "ne", "go")

    /** Package segments that identify nothing ("com.netflix.mediaclient" → netflix, not com). */
    private val GENERIC_SEGMENTS = setOf(
        "com", "org", "net", "io", "www", "app", "apps", "android", "mobile",
        "client", "beta", "free", "pro", "plus", "google", "gms", "android2",
        "main", "lite", "intl", "native", "browser"
    )

    /**
     * Browsers never match by their own package: a login named "Chrome" must
     * not be offered on every website. Inside these apps the web domain is the
     * only identity that counts.
     */
    private val BROWSER_PACKAGES = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
        "com.google.android.apps.chrome",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.focus",
        "com.brave.browser", "com.microsoft.emmx",
        "com.opera.browser", "com.opera.mini.native", "com.opera.gx",
        "com.duckduckgo.mobile.android", "com.vivaldi.browser", "com.kiwibrowser.browser",
        "com.sec.android.app.sbrowser", "com.android.browser", "com.UCMobile.intl"
    )

    /**
     * A site label and the domain that actually serves its login page.
     * Only the famous mismatches — this is not a brand database.
     */
    private val ALIASES = mapOf(
        "gmail" to "google",
        "googlemail" to "google",
        "youtube" to "google",
        "ymail" to "yahoo"
    )

    fun isBrowser(packageName: String): Boolean = packageName in BROWSER_PACKAGES

    fun normalize(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * The registrable heart of a host: `accounts.google.co.in` → `google`,
     * `www.netflix.com` → `netflix`, `localhost` → `localhost`.
     */
    fun domainCore(host: String): String {
        val labels = host.lowercase()
            .substringAfter("://")
            .substringBefore('/')
            .substringBefore(':')
            .removePrefix("www.")
            .split('.')
            .filter { it.isNotBlank() }
        if (labels.isEmpty()) return ""
        if (labels.size == 1) return labels[0]
        val idx = if (labels.size >= 3 && labels[labels.size - 2] in SECOND_LEVEL) labels.size - 3
        else labels.size - 2
        return labels[idx.coerceAtLeast(0)]
    }

    /** Identifying segments of a package name, most-specific last. */
    fun packageCandidates(packageName: String): List<String> =
        packageName.lowercase().split('.').filter { it.length >= 3 && it !in GENERIC_SEGMENTS }

    /**
     * Does a vault login labelled [siteName] belong to this requester?
     * [webDomain] wins when present (browsers); otherwise the [packageName].
     */
    fun matches(siteName: String, webDomain: String?, packageName: String): Boolean {
        val raw = normalize(siteName)
        if (raw.length < 2) return false
        val site = ALIASES[raw] ?: raw

        if (!webDomain.isNullOrBlank()) {
            val core = normalize(domainCore(webDomain))
            if (core.isEmpty()) return false
            if (site == core || raw == core) return true
            if (site.length < 3) return false
            return core.contains(site) || site.contains(core) || normalize(webDomain).contains(raw)
        }

        if (isBrowser(packageName)) return false
        return packageCandidates(packageName).any { segment ->
            val s = normalize(segment)
            s == site || s == raw || (site.length >= 3 && (s.contains(site) || site.contains(s)))
        }
    }

    /**
     * The site name pre-filled into the save sheet: the domain's core for web
     * forms ("netflix.com" → "Netflix"), else the app's launcher label, else
     * the most specific package segment.
     */
    fun suggestedSiteName(webDomain: String?, packageName: String, appLabel: String?): String {
        if (!webDomain.isNullOrBlank()) {
            val core = domainCore(webDomain)
            if (core.isNotBlank()) return core.replaceFirstChar { it.uppercase() }
        }
        if (!appLabel.isNullOrBlank()) return appLabel
        return packageCandidates(packageName).lastOrNull()?.replaceFirstChar { it.uppercase() }
            ?: packageName
    }
}
