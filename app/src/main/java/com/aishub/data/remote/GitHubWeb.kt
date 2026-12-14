package com.aishub.data.remote

import com.aishub.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** GitHub's web pages answered with [code] (404: no such page; 429: too many requests; …). */
class GitHubPageException(val code: Int) : Exception("GitHub answered HTTP $code")

/**
 * Reads release and commit facts from github.com's own pages instead of api.github.com.
 *
 * The API allows an unauthenticated client 60 requests an hour per IP address, and a phone's mobile network shares
 * one address with everyone else using it — so the API answers 403 (rate limited) exactly when a person needs it.
 * Seen in the field: the X11 Desktop setup failing with "Could not read the latest release (HTTP 403)" while the
 * release was fine. The pages read here are what github.com serves to a browser: no such quota.
 */
object GitHubWeb {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    private fun userAgent() = "AiShub/${BuildConfig.VERSION_NAME}"

    /** The page at [url], or throws [GitHubPageException] when GitHub refuses or the page is not there. */
    private fun get(url: String): String {
        val request = Request.Builder().url(url)
            .header("User-Agent", userAgent())
            .header("Accept", "text/html, application/atom+xml, */*")
            .build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw GitHubPageException(response.code)
            response.body?.string() ?: ""
        }
    }

    /**
     * The tag a repo's `releases/latest` points at (GitHub redirects there), or null when the repo has no releases
     * (a 404). Throws [GitHubPageException] when GitHub refuses for any other reason.
     */
    suspend fun latestReleaseTag(repo: String): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("https://github.com/$repo/releases/latest")
            .header("User-Agent", userAgent())
            .build()
        http.newCall(request).execute().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw GitHubPageException(response.code)
                // Followed the redirect: the final URL is /<repo>/releases/tag/<tag>.
                else -> response.request.url.encodedPath.substringAfter("/releases/tag/", "").ifBlank { null }
            }
        }
    }

    /** The download URLs of one release's assets, read from its asset list page. */
    suspend fun releaseAssets(repo: String, tag: String): List<String> = withContext(Dispatchers.IO) {
        // The pages percent-encode '+' in tags; the replace is a no-op for tags without one.
        val body = get("https://github.com/$repo/releases/expanded_assets/${tag.replace("+", "%2B")}")
        Regex("""href="(/[^"]+/releases/download/[^"]+)"""").findAll(body)
            .map { "https://github.com${it.groupValues[1]}" }
            .distinct()
            .toList()
    }

    /** The newest [limit] release tags of a repo, newest first, from its releases list page. */
    suspend fun releaseTags(repo: String, limit: Int = 6): List<String> = withContext(Dispatchers.IO) {
        val body = get("https://github.com/$repo/releases")
        Regex("""/releases/tag/([^"?#]+)""").findAll(body)
            .map { it.groupValues[1] }
            .distinct()
            .take(limit)
            .toList()
    }

    /** The newest commit of a branch from its atom feed (the commits page throttles hard, the feed does not); "" when unreadable. */
    suspend fun branchCommitSha(repo: String, branch: String): String = withContext(Dispatchers.IO) {
        val body = get("https://github.com/$repo/commits/$branch.atom")
        Regex("""Grit::Commit/([0-9a-f]{40})""").find(body)?.groupValues?.get(1) ?: ""
    }
}
