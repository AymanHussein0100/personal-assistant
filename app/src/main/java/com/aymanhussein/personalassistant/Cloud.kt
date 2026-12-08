package com.aymanhussein.personalassistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Instant

/** One project, checked: a plain https Supabase host and a publishable key. */
data class Project(val url: String, val key: String) {
    val base: String get() = url.trimEnd('/')
}

/**
 * The project, its key and the signed-in session, captured together and never changed afterwards.
 *
 * Every request is built from one of these, so a destination can never be paired with a
 * different account's token: the URL, the key and the bearer token all come from the same
 * snapshot, taken at the moment the work started.
 */
data class CloudContext(val project: Project, val session: Cloud.Session) {
    fun withSession(s: Cloud.Session) = copy(session = s)
}

/**
 * Talks to the person's own Supabase project: sign-in and the Tasks rows.
 * Only the publishable key and the signed-in person's own token ever leave the phone.
 * The password is used once at sign-in and is never stored.
 */
object Cloud {
    private const val P_URL = "cloud_url"
    private const val P_KEY = "cloud_key"

    /** A Supabase project host: one label, then supabase.co. Nothing in front, nothing after. */
    private val HOST = Regex("^[a-z0-9](?:[a-z0-9-]{0,60})?\\.supabase\\.co$")

    data class Session(val access: String, val refresh: String, val userId: String, val email: String, val expiresAt: Long)

    /** The exact request a call makes. Destination and credentials are built from one context. */
    data class Request(val method: String, val url: String, val headers: Map<String, String>, val body: String?)

    data class Reply(val code: Int, val body: String)

    private fun prefs(c: Context) = c.getSharedPreferences("offline", Context.MODE_PRIVATE)

    fun url(c: Context): String = (prefs(c).getString(P_URL, "") ?: "").trim().trimEnd('/')
    fun key(c: Context): String = (prefs(c).getString(P_KEY, "") ?: "").trim()

    /** The hostname of a plain https URL, or null when it is not one. */
    fun hostOf(url: String): String? = try {
        val u = URI(url)
        val port = u.port
        when {
            !u.scheme.equals("https", true) -> null
            u.userInfo != null -> null
            port != -1 && port != 443 -> null
            else -> u.host?.lowercase()?.trimEnd('.')
        }
    } catch (e: Exception) {
        null
    }

    /** Checks a project URL and key. Returns the project, or null and a reason. */
    fun project(rawUrl: String, rawKey: String): Pair<Project?, String?> {
        val url = rawUrl.trim().trimEnd('/')
        val key = rawKey.trim()
        if (key.isEmpty()) return null to "Paste the publishable key too."
        if (key.startsWith("sb_secret_") || (key.startsWith("eyJ") && key.length > 400)) {
            return null to "That is the secret key. Use the publishable key (sb_publishable_...)."
        }
        val host = hostOf(url) ?: return null to "The project URL must be a plain https address."
        if (!HOST.matches(host)) return null to "That does not look like a Supabase project URL."
        return Project(url, key) to null
    }

    fun isConfigured(c: Context): Boolean = projectNow(c) != null

    /** Returns null when saved, or a short reason it was not. */
    fun save(c: Context, url: String, key: String): String? {
        val (p, err) = project(url, key)
        if (p == null) return err
        prefs(c).edit().putString(P_URL, p.url).putString(P_KEY, p.key).apply()
        return null
    }

    fun clearConfig(c: Context) {
        prefs(c).edit().remove(P_URL).remove(P_KEY).apply()
    }

    fun projectNow(c: Context): Project? = project(url(c), key(c)).first

    // ---------------------------------------------------------------- session

    /** The session that belongs to this exact project, or null. */
    fun session(c: Context, project: Project): Session? =
        SessionBook.sessionFor(SecureStore.getCloudSession(c), project.base)

    fun isSignedIn(c: Context): Boolean = context(c) != null

    /**
     * Project plus session, taken as one snapshot. The session must belong to that project, so a
     * freshly saved project with an older project's session yields null: signed out, not mixed.
     */
    fun context(c: Context): CloudContext? =
        SessionBook.context(url(c), key(c), SecureStore.getCloudSession(c))

    /** The same, with the session refreshed first if it is about to expire. */
    fun liveContext(c: Context): CloudContext? {
        val ctx = context(c) ?: return null
        if (ctx.session.expiresAt - 60_000 > System.currentTimeMillis()) return ctx
        return refresh(c, ctx) ?: ctx
    }

    /** Which account this phone is on right now: project plus user, or null when signed out. */
    fun ownerKey(c: Context): String? {
        val ctx = context(c) ?: return null
        return Scope.owner(ctx.project.base, ctx.session.userId)
    }

    /** Two contexts are the same identity when they name the same project and the same person. */
    fun sameIdentity(a: CloudContext?, b: CloudContext?): Boolean =
        a != null && b != null &&
            a.project.base == b.project.base &&
            a.project.key == b.project.key &&
            a.session.userId == b.session.userId

    private fun sessionFrom(o: JSONObject): Session? {
        val access = o.optString("access_token").ifEmpty { return null }
        val user = o.optJSONObject("user")
        return Session(
            access,
            o.optString("refresh_token"),
            user?.optString("id").orEmpty(),
            user?.optString("email").orEmpty(),
            System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000
        )
    }

    private fun storeSession(c: Context, project: Project, s: Session) {
        SecureStore.saveCloudSession(c, SessionBook.put(SecureStore.getCloudSession(c), project.base, s))
    }

    fun signOut(c: Context) {
        val ctx = context(c)
        // Only this project's session goes: another project's sign-in, if there is one, stays.
        if (ctx != null) {
            SecureStore.saveCloudSession(c, SessionBook.remove(SecureStore.getCloudSession(c), ctx.project.base))
        } else {
            SecureStore.clearCloudSession(c)
        }
        if (ctx != null) {
            try {
                send(request(ctx, "POST", "/auth/v1/logout", null))
            } catch (e: Exception) {
            }
        }
    }

    // ------------------------------------------------------------------ auth

    /** Returns null on success, or a sentence to show. */
    fun signIn(c: Context, email: String, password: String): String? {
        val p = projectNow(c) ?: return "Add the project URL and key first."
        val body = JSONObject().put("email", email.trim()).put("password", password).toString()
        val r = send(authRequest(p, "POST", "/auth/v1/token?grant_type=password", body))
        if (r.code !in 200..299) return explain(r)
        val s = sessionFrom(JSONObject(r.body)) ?: return "The sign-in reply was not understood."
        // Only keep it if the project did not change while the request was in flight.
        if (projectNow(c)?.base != p.base) return "The project changed during sign-in. Try again."
        storeSession(c, p, s)
        return null
    }

    fun signUp(c: Context, email: String, password: String): String? {
        val p = projectNow(c) ?: return "Add the project URL and key first."
        val body = JSONObject().put("email", email.trim()).put("password", password).toString()
        val r = send(authRequest(p, "POST", "/auth/v1/signup", body))
        if (r.code !in 200..299) return explain(r)
        val o = JSONObject(r.body)
        if (!o.has("access_token")) return "Account created. Confirm the email that was sent, then sign in."
        val s = sessionFrom(o) ?: return "The sign-up reply was not understood."
        if (projectNow(c)?.base != p.base) return "The project changed during sign-up. Try again."
        storeSession(c, p, s)
        return null
    }

    /**
     * Refreshes the session of [ctx], using that context's own project for the request, and
     * returns the refreshed context. The new token is only saved if the phone is still on the
     * same project and the same person.
     */
    fun refresh(c: Context, ctx: CloudContext): CloudContext? {
        if (ctx.session.refresh.isEmpty()) return null
        val body = JSONObject().put("refresh_token", ctx.session.refresh).toString()
        val r = send(authRequest(ctx.project, "POST", "/auth/v1/token?grant_type=refresh_token", body))
        if (r.code !in 200..299) return null
        val s = sessionFrom(JSONObject(r.body)) ?: return null
        if (sameIdentity(ctx, context(c))) storeSession(c, ctx.project, s)
        return ctx.withSession(s)
    }

    // ----------------------------------------------------------------- tasks

    fun pullTasks(ctx: CloudContext): Pair<List<TaskRow>?, String?> {
        val q = "select=id,text,done,due_at,reminder_id,deleted,updated_at"
        val r = send(request(ctx, "GET", "/rest/v1/tasks?$q", null))
        if (r.code !in 200..299) return null to explain(r)
        return try {
            val a = JSONArray(r.body)
            val out = ArrayList<TaskRow>(a.length())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out += TaskRow(
                    o.getString("id"),
                    o.optString("text"),
                    o.optBoolean("done"),
                    millis(o.optString("due_at")),
                    o.optLong("reminder_id"),
                    o.optBoolean("deleted"),
                    millis(o.optString("updated_at"))
                )
            }
            out to null
        } catch (e: Exception) {
            null to "The reply from the database was not understood."
        }
    }

    /** Sends rows up. Returns what the database now holds, or null and a reason. */
    fun pushTasks(ctx: CloudContext, rows: List<TaskRow>): Pair<List<TaskRow>?, String?> {
        if (rows.isEmpty()) return emptyList<TaskRow>() to null
        val a = JSONArray()
        for (r in rows) {
            a.put(
                JSONObject().put("id", r.id).put("text", r.text).put("done", r.done)
                    .put("due_at", if (r.dueAt > 0) iso(r.dueAt) else JSONObject.NULL)
                    .put("reminder_id", r.reminderId).put("deleted", r.deleted)
            )
        }
        val reply = send(
            request(
                ctx, "POST", "/rest/v1/tasks", a.toString(),
                mapOf("Prefer" to "resolution=merge-duplicates,return=representation")
            )
        )
        if (reply.code !in 200..299) return null to explain(reply)
        return try {
            val out = ArrayList<TaskRow>()
            val back = JSONArray(reply.body)
            for (i in 0 until back.length()) {
                val o = back.getJSONObject(i)
                out += TaskRow(
                    o.getString("id"), o.optString("text"), o.optBoolean("done"),
                    millis(o.optString("due_at")), o.optLong("reminder_id"), o.optBoolean("deleted"),
                    millis(o.optString("updated_at"))
                )
            }
            out to null
        } catch (e: Exception) {
            null to "The reply from the database was not understood."
        }
    }

    /** Marks rows deleted in the cloud. */
    fun markDeleted(ctx: CloudContext, ids: List<String>): String? {
        if (ids.isEmpty()) return null
        val list = ids.joinToString(",") { "\"$it\"" }
        val r = send(request(ctx, "PATCH", "/rest/v1/tasks?id=in.($list)", JSONObject().put("deleted", true).toString()))
        return if (r.code in 200..299) null else explain(r)
    }

    // ---------------------------------------------------------- what we knew

    fun known(c: Context, owner: String?): List<String> = try {
        val a = JSONArray(prefs(c).getString(Scope.knownKey(owner), "[]") ?: "[]")
        (0 until a.length()).map { a.getString(it) }
    } catch (e: Exception) {
        emptyList()
    }

    fun setKnown(c: Context, owner: String?, ids: Collection<String>) {
        prefs(c).edit().putString(Scope.knownKey(owner), JSONArray(ids.toList()).toString()).apply()
    }

    // ------------------------------------------------------------------ http

    /** A request for the project's own auth endpoints: the key, and no bearer token. */
    fun authRequest(p: Project, method: String, path: String, body: String?): Request =
        Request(method, p.base + path, linkedMapOf("Content-Type" to "application/json", "apikey" to p.key), body)

    /** A request for the project's data: the key and the token, both from the same context. */
    fun request(
        ctx: CloudContext,
        method: String,
        path: String,
        body: String?,
        extra: Map<String, String> = emptyMap()
    ): Request {
        val h = LinkedHashMap<String, String>()
        h["Content-Type"] = "application/json"
        h["apikey"] = ctx.project.key
        h["Authorization"] = "Bearer ${ctx.session.access}"
        extra.forEach { (k, v) -> h[k] = v }
        return Request(method, ctx.project.base + path, h, body)
    }

    /**
     * Runs one request. Redirects are never followed, so a token can never be carried to a
     * different host by a 30x from the other end.
     */
    fun send(r: Request): Reply {
        val conn = URL(r.url).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = r.method
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.instanceFollowRedirects = false
            r.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (r.body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(r.body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            Reply(code, stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            conn.disconnect()
        }
    }

    private fun explain(r: Reply): String {
        val raw = try {
            val o = JSONObject(r.body)
            o.optString("error_description").ifEmpty {
                o.optString("msg").ifEmpty { o.optString("message").ifEmpty { o.optString("error") } }
            }
        } catch (e: Exception) {
            ""
        }
        val lower = raw.lowercase()
        return when {
            lower.contains("invalid login") || lower.contains("invalid credentials") -> "Wrong email or password."
            lower.contains("already registered") || lower.contains("already exists") -> "That email already has an account. Sign in instead."
            lower.contains("password should be") -> "That password is too short. Use at least 6 characters."
            lower.contains("email not confirmed") -> "Confirm the email that was sent first."
            lower.contains("row-level security") || r.code == 401 -> "The database refused that. Check the key and that you are signed in."
            r.code in 300..399 -> "The server tried to send us somewhere else, which was refused."
            raw.isNotEmpty() -> raw
            r.code == 404 -> "Not found. Check the project URL."
            else -> "The cloud said no (${r.code})."
        }
    }

    private fun iso(millis: Long): String = Instant.ofEpochMilli(millis).toString()

    private fun millis(iso: String): Long = try {
        if (iso.isEmpty() || iso == "null") 0L else Instant.parse(iso).toEpochMilli()
    } catch (e: Exception) {
        0L
    }
}
