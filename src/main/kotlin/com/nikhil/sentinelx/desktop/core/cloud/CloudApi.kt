package com.nikhil.sentinelx.desktop.core.cloud

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64

/** The default home-server address. Any Sentinel Cloud server works. */
const val DEFAULT_CLOUD_SERVER = "https://sentinelcloud.indraprasthaserver.in"

/**
 * The Sentinel Cloud HTTP API (server: `cloud-server/` in this repo, protocol in
 * docs/CLOUD.md). Blocking calls — run them off the UI thread.
 */
class CloudApi(server: String, var token: String? = null) : CloudTransport {
    private val base = server.trim().trimEnd('/') + "/api/v1"
    private val gson = Gson()
    private val http: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    class User(val username: String, val isAdmin: Boolean)
    class Session(val token: String, val user: User, val wrappedVK: String?)
    class Invite(val code: String, val createdAt: Long, val expiresAt: Long, val note: String, val usedBy: String?, val expired: Boolean)
    class Member(val username: String, val isAdmin: Boolean, val disabled: Boolean, val createdAt: Long, val lastSeen: Long?, val items: Int, val bytes: Long, val images: Int)

    // ── plumbing ──────────────────────────────────────────────────────────────

    private fun request(method: String, path: String, body: String? = null, bytes: ByteArray? = null): HttpResponse<ByteArray> {
        val b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(60))
        token?.let { b.header("Authorization", "Bearer $it") }
        when {
            bytes != null -> b.header("Content-Type", "application/octet-stream").method(method, HttpRequest.BodyPublishers.ofByteArray(bytes))
            body != null -> b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body))
            else -> b.method(method, HttpRequest.BodyPublishers.noBody())
        }
        val res = try {
            http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray())
        } catch (e: java.net.ConnectException) {
            throw CloudException("Can't reach the Sentinel Cloud server. Check the internet connection.")
        } catch (e: java.net.http.HttpTimeoutException) {
            throw CloudException("The Sentinel Cloud server took too long to answer.")
        } catch (e: java.io.IOException) {
            throw CloudException("Network problem talking to Sentinel Cloud: ${e.message ?: e.javaClass.simpleName}")
        }
        if (res.statusCode() !in 200..299) {
            val msg = runCatching { JsonParser.parseString(String(res.body())).asJsonObject.get("message")?.asString }.getOrNull()
            throw when (res.statusCode()) {
                401 -> CloudAuthException(msg ?: "Sign in again.")
                404 -> CloudNotFoundException(msg ?: "Not found.")
                else -> CloudException(msg ?: "Sentinel Cloud answered ${res.statusCode()}.")
            }
        }
        return res
    }

    private fun json(method: String, path: String, body: Any? = null): JsonObject =
        JsonParser.parseString(String(request(method, path, body?.let { gson.toJson(it) }).body())).asJsonObject

    private fun JsonObject.user() = getAsJsonObject("user").let { User(it.get("username").asString, it.get("isAdmin").asBoolean) }

    // ── account ───────────────────────────────────────────────────────────────

    fun health(): Boolean = runCatching { json("GET", "/health").get("ok").asBoolean }.getOrDefault(false)

    fun prelogin(username: String): ByteArray =
        Base64.getDecoder().decode(json("POST", "/prelogin", mapOf("username" to username)).get("kdfSalt").asString)

    fun register(joinCode: String, username: String, kdfSalt: ByteArray, authKey: ByteArray, wrappedVK: String, device: String): Session {
        val r = json("POST", "/register", mapOf(
            "joinCode" to joinCode, "username" to username, "device" to device,
            "kdfSalt" to Base64.getEncoder().encodeToString(kdfSalt),
            "authKey" to Base64.getEncoder().encodeToString(authKey),
            "wrappedVK" to wrappedVK,
        ))
        return Session(r.get("token").asString, r.user(), wrappedVK)
    }

    fun login(username: String, authKey: ByteArray, device: String): Session {
        val r = json("POST", "/login", mapOf("username" to username, "device" to device, "authKey" to Base64.getEncoder().encodeToString(authKey)))
        return Session(r.get("token").asString, r.user(), r.get("wrappedVK").asString)
    }

    fun changePassword(currentAuthKey: ByteArray, kdfSalt: ByteArray, authKey: ByteArray, wrappedVK: String) {
        val e = Base64.getEncoder()
        json("POST", "/password", mapOf("currentAuthKey" to e.encodeToString(currentAuthKey), "kdfSalt" to e.encodeToString(kdfSalt),
            "authKey" to e.encodeToString(authKey), "wrappedVK" to wrappedVK))
    }

    fun me(): User = json("GET", "/me").user()

    fun logout() { runCatching { request("POST", "/logout", "{}") } }

    // ── records ───────────────────────────────────────────────────────────────

    override fun pull(since: Long): PullPage {
        val r = json("GET", "/sync?since=$since&limit=500")
        val items = r.getAsJsonArray("items").map { e ->
            val o = e.asJsonObject
            RemoteRow(o.get("uid").asString, o.get("seq").asLong, o.get("deleted").asBoolean,
                o.get("blob")?.takeIf { !it.isJsonNull }?.asString)
        }
        return PullPage(items, r.get("cursor").asLong, r.get("more").asBoolean)
    }

    override fun push(items: List<PushItem>): List<PushResult> {
        val body = mapOf("items" to items.map { p ->
            buildMap { put("uid", p.uid); put("baseSeq", p.baseSeq); if (p.deleted) put("deleted", true) else put("blob", p.blob) }
        })
        return json("POST", "/sync", body).getAsJsonArray("results").map { e ->
            val o = e.asJsonObject
            PushResult(o.get("uid").asString, o.get("ok").asBoolean, o.get("seq")?.asLong ?: 0, o.get("conflict")?.asBoolean ?: false)
        }
    }

    // ── images ────────────────────────────────────────────────────────────────

    fun missingImages(names: List<String>): List<String> =
        names.chunked(5000).flatMap { chunk -> json("POST", "/blobs/missing", mapOf("names" to chunk)).getAsJsonArray("missing").map { it.asString } }

    fun putImage(name: String, sealed: ByteArray) { request("PUT", "/blobs/" + enc(name), bytes = sealed) }

    fun getImage(name: String): ByteArray = request("GET", "/blobs/" + enc(name)).body()

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")

    // ── admin ─────────────────────────────────────────────────────────────────

    fun createInvite(days: Int, note: String): Invite {
        val r = json("POST", "/admin/invites", mapOf("days" to days, "note" to note))
        return Invite(r.get("code").asString, System.currentTimeMillis(), r.get("expiresAt").asLong, note, null, false)
    }

    fun invites(): List<Invite> = json("GET", "/admin/invites").getAsJsonArray("invites").map { e ->
        val o = e.asJsonObject
        Invite(o.get("code").asString, o.get("createdAt").asLong, o.get("expiresAt").asLong, o.get("note")?.asString ?: "",
            o.get("usedBy")?.takeIf { !it.isJsonNull }?.asString, o.get("expired").asBoolean)
    }

    fun revokeInvite(code: String) { json("DELETE", "/admin/invites/" + enc(code)) }

    fun members(): List<Member> = json("GET", "/admin/users").getAsJsonArray("users").map { e ->
        val o = e.asJsonObject
        Member(o.get("username").asString, o.get("isAdmin").asBoolean, o.get("disabled").asBoolean, o.get("createdAt").asLong,
            o.get("lastSeen")?.takeIf { !it.isJsonNull }?.asLong, o.get("items").asInt, o.get("bytes").asLong, o.get("images").asInt)
    }

    fun setDisabled(username: String, disabled: Boolean) { json("POST", "/admin/users/" + enc(username) + "/disabled", mapOf("disabled" to disabled)) }
}

/** The server has no such thing (a picture not uploaded yet). */
class CloudNotFoundException(message: String) : CloudException(message)

/** How this computer appears in the server's session list. */
fun cloudDeviceName(): String {
    val host = System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME")
        ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()
    return listOfNotNull(host, System.getProperty("os.name")).joinToString(" · ").take(80)
}

/** The session is no longer valid — the device must sign in again. */
class CloudAuthException(message: String) : Exception(message)
