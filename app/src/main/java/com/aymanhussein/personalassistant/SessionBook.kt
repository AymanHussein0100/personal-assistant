package com.aymanhussein.personalassistant

import org.json.JSONObject

/**
 * The sessions kept on the phone, filed by the project they were obtained from.
 *
 * A session is only ever used with the project it came from. Saving a different project
 * therefore leaves the phone signed out there until he signs in on that project, rather than
 * pairing the new project's address with the old project's token.
 */
object SessionBook {
    private fun parse(raw: String?): JSONObject = try {
        if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
    } catch (e: Exception) {
        JSONObject()
    }

    fun sessionFor(raw: String?, projectBase: String): Cloud.Session? {
        val o = parse(raw).optJSONObject(projectBase.trimEnd('/')) ?: return null
        val access = o.optString("a")
        if (access.isEmpty()) return null
        return Cloud.Session(access, o.optString("r"), o.optString("u"), o.optString("e"), o.optLong("x"))
    }

    fun put(raw: String?, projectBase: String, s: Cloud.Session): String {
        val o = parse(raw)
        o.put(
            projectBase.trimEnd('/'),
            JSONObject().put("a", s.access).put("r", s.refresh).put("u", s.userId)
                .put("e", s.email).put("x", s.expiresAt)
        )
        return o.toString()
    }

    fun remove(raw: String?, projectBase: String): String {
        val o = parse(raw)
        o.remove(projectBase.trimEnd('/'))
        return o.toString()
    }

    /**
     * The project and the session that belongs to it, or null when there is no usable project
     * address or no session for that exact project. It never returns one project's address with
     * another project's token.
     */
    fun context(projectUrl: String, projectKey: String, raw: String?): CloudContext? {
        val (p, _) = Cloud.project(projectUrl, projectKey)
        if (p == null) return null
        val s = sessionFor(raw, p.base) ?: return null
        return CloudContext(p, s)
    }
}
