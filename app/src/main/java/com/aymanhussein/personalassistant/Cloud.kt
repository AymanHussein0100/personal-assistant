package com.aymanhussein.personalassistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * Talks to the person's own Supabase project: sign-in and the Tasks rows.
 * Only the publishable key and the signed-in person's own token ever leave the phone.
 * The password is used once at sign-in and is never stored.
 */
object Cloud {
    private const val P_URL = "cloud_url"
    private const val P_KEY = "cloud_key"
    private const val P_KNOWN = "cloud_known_tasks"

    private fun prefs(c: Context) = c.getSharedPreferences("offline", Context.MODE_PRIVATE)

    fun url(c: Context): String = (prefs(c).getString(P_URL, "") ?: "").trim().trimEnd('/')
    fun key(c: Context): String = (prefs(c).getString(P_KEY, "") ?: "").trim()
    fun isConfigured(c: Context): Boolean = url(c).startsWith("https://") && key(c).isNotEmpty()

    /** Returns null when saved, or a short reason it was not. */
    fun save(c: Context, url: String, key: String): String? {
        val u = url.trim().trimEnd('/')
        val k = key.trim()
        if (!u.startsWith("https://")) return "The project URL starts with https://"
        if (!u.contains(".supabase.co")) return "That does not look like a Supabase project URL."
        if (k.isEmpty()) return "Paste the publishable key too."
        if (k.startsWith("sb_secret_") || k.startsWith("eyJ") && k.length > 400) {
            return "That is the secret key. Use the publishable key (sb_publishable_...)."
        }
        prefs(c).edit().putString(P_URL, u).putString(P_KEY, k).apply()
        return null
    }

    fun clearConfig(c: Context) {
        prefs(c).edit().remove(P_URL).remove(P_KEY).apply()
    }

    // ---------------------------------------------------------------- session

    data class Session(val access: String, val refresh: String, val userId: String, val email: String, val expiresAt: Long)

    fun session(c: Context): Session? = try {
        val raw = SecureStore.getCloudSession(c) ?: return null
        val o = JSONObject(raw)
        val access = o.optString("a")
        if (access.isEmpty()) null
        else Session(access, o.optString("r"), o.optString("u"), o.optString("e"), o.optLong("x"))
    } catch (e: Exception) {
        null
    }

    fun isSignedIn(c: Context): Boolean = session(c) != null

    /** Which account this phone is on right now: project plus user, or null when signed out. */
    fun ownerKey(c: Context): String? {
        val s = session(c) ?: return null
        return Scope.owner(url(c), s.userId)
    }

    private fun storeSession(c: Context, o: JSONObject): Session? {
        val access = o.optString("access_token").ifEmpty { return null }
        val user = o.optJSONObject("user")
        val s = Session(
            access,
            o.optString("refresh_token"),
            user?.optString("id").orEmpty(),
            user?.optString("email").orEmpty(),
            System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000
        )
        SecureStore.saveCloudSession(
            c,
            JSONObject().put("a", s.access).put("r", s.refresh).put("u", s.userId)
                .put("e", s.email).put("x", s.expiresAt).toString()
        )
        return s
    }

    fun signOut(c: Context) {
        val s = session(c)
        SecureStore.clearCloudSession(c)
        if (s != null) {
            try {
                call("POST", "${url(c)}/auth/v1/logout", key(c), s.access, null)
            } catch (e: Exception) {
            }
        }
    }

    // ------------------------------------------------------------------ auth

    /** Returns null on success, or a sentence to show. */
    fun signIn(c: Context, email: String, password: String): String? {
        if (!isConfigured(c)) return "Add the project URL and key first."
        val body = JSONObject().put("email", email.trim()).put("password", password).toString()
        val r = call("POST", "${url(c)}/auth/v1/token?grant_type=password", key(c), null, body)
        if (r.code !in 200..299) return explain(r)
        return if (storeSession(c, JSONObject(r.body)) != null) null else "The sign-in reply was not understood."
    }

    fun signUp(c: Context, email: String, password: String): String? {
        if (!isConfigured(c)) return "Add the project URL and key first."
        val body = JSONObject().put("email", email.trim()).put("password", password).toString()
        val r = call("POST", "${url(c)}/auth/v1/signup", key(c), null, body)
        if (r.code !in 200..299) return explain(r)
        val o = JSONObject(r.body)
        if (o.has("access_token")) return if (storeSession(c, o) != null) null else "The sign-up reply was not understood."
        return "Account created. Confirm the email that was sent, then sign in."
    }

    fun freshSession(c: Context): Session? {
        val s = session(c) ?: return null
        if (s.expiresAt - 60_000 > System.currentTimeMillis()) return s
        if (s.refresh.isEmpty()) return s
        val body = JSONObject().put("refresh_token", s.refresh).toString()
        val r = call("POST", "${url(c)}/auth/v1/token?grant_type=refresh_token", key(c), null, body)
        if (r.code !in 200..299) return s
        return storeSession(c, JSONObject(r.body)) ?: s
    }

    // ----------------------------------------------------------------- tasks

    fun pullTasks(c: Context, s: Session): Pair<List<TaskRow>?, String?> {
        val q = "select=id,text,done,due_at,reminder_id,deleted,updated_at"
        val r = call("GET", "${url(c)}/rest/v1/tasks?$q", key(c), s.access, null)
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
    fun pushTasks(c: Context, s: Session, rows: List<TaskRow>): Pair<List<TaskRow>?, String?> {
        if (rows.isEmpty()) return emptyList<TaskRow>() to null
        val a = JSONArray()
        for (r in rows) {
            a.put(
                JSONObject().put("id", r.id).put("text", r.text).put("done", r.done)
                    .put("due_at", if (r.dueAt > 0) iso(r.dueAt) else JSONObject.NULL)
                    .put("reminder_id", r.reminderId).put("deleted", r.deleted)
            )
        }
        val reply = call(
            "POST", "${url(c)}/rest/v1/tasks", key(c), s.access, a.toString(),
            mapOf("Prefer" to "resolution=merge-duplicates,return=representation")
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
    fun markDeleted(c: Context, s: Session, ids: List<String>): String? {
        if (ids.isEmpty()) return null
        val list = ids.joinToString(",") { "\"$it\"" }
        val r = call(
            "PATCH", "${url(c)}/rest/v1/tasks?id=in.($list)", key(c), s.access,
            JSONObject().put("deleted", true).toString()
        )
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

    private class Reply(val code: Int, val body: String)

    private fun call(
        method: String,
        target: String,
        key: String?,
        token: String?,
        body: String?,
        headers: Map<String, String> = emptyMap()
    ): Reply {
        val conn = URL(target).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = method
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("Content-Type", "application/json")
            if (key != null) conn.setRequestProperty("apikey", key)
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            Reply(code, text)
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
