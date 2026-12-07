package com.aymanhussein.personalassistant

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Keeps the Gemini API key encrypted on this phone (EncryptedSharedPreferences, key in the Android Keystore).
 * The key is never logged, never part of the repo or the APK, and only ever sent to Google's Gemini API.
 */
object SecureStore {
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    private const val SECURE_FILE = "secure_prefs"
    private const val PLAIN_FILE = "settings"
    private const val KEY_API = "gemini_api_key"
    private const val KEY_MODEL = "gemini_model"
    private const val KEY_CLOUD = "cloud_session"

    @Volatile
    private var cached: SharedPreferences? = null

    private fun create(context: Context): SharedPreferences {
        val master = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(
            context,
            SECURE_FILE,
            master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    @Synchronized
    private fun secure(context: Context): SharedPreferences? {
        cached?.let { return it }
        val app = context.applicationContext
        return try {
            create(app).also { cached = it }
        } catch (e: Exception) {
            // Unreadable store (for example the keystore key was lost): start clean rather than crash.
            try {
                app.deleteSharedPreferences(SECURE_FILE)
                create(app).also { cached = it }
            } catch (e2: Exception) {
                null
            }
        }
    }

    fun getKey(context: Context): String? = try {
        secure(context)?.getString(KEY_API, null)?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null
    }

    fun hasKey(context: Context): Boolean = getKey(context) != null

    /** Returns null when saved, or a short reason when it was not. */
    fun saveKey(context: Context, rawKey: String): String? {
        val key = rawKey.trim()
        if (key.isEmpty()) return "Paste your key first."
        if (key.any { it.isWhitespace() }) return "That does not look like a key: it contains spaces or line breaks."
        val prefs = secure(context) ?: return "This phone could not open secure storage, so the key was not saved."
        return if (prefs.edit().putString(KEY_API, key).commit()) null else "Could not save the key."
    }

    fun clearKey(context: Context) {
        try {
            secure(context)?.edit()?.remove(KEY_API)?.commit()
        } catch (e: Exception) {
        }
    }

    /** The signed-in session for the cloud account: tokens only, never the password. */
    fun getCloudSession(context: Context): String? = try {
        secure(context)?.getString(KEY_CLOUD, null)
    } catch (e: Exception) {
        null
    }

    fun saveCloudSession(context: Context, json: String): Boolean = try {
        secure(context)?.edit()?.putString(KEY_CLOUD, json)?.commit() == true
    } catch (e: Exception) {
        false
    }

    fun clearCloudSession(context: Context) {
        try {
            secure(context)?.edit()?.remove(KEY_CLOUD)?.commit()
        } catch (e: Exception) {
        }
    }

    /** Whether the user allowed voice notes and images to be sent to Gemini. Off until they say yes. */
    fun mediaConsent(context: Context): Boolean =
        context.getSharedPreferences(PLAIN_FILE, Context.MODE_PRIVATE).getBoolean("media_to_gemini", false)

    fun setMediaConsent(context: Context, allowed: Boolean) {
        context.getSharedPreferences(PLAIN_FILE, Context.MODE_PRIVATE).edit().putBoolean("media_to_gemini", allowed).apply()
    }

    /** Whether a short profile card may go to Gemini with messages that need it. Off until he says yes. */
    fun profileSend(context: Context): Boolean =
        context.getSharedPreferences(PLAIN_FILE, Context.MODE_PRIVATE).getBoolean("profile_to_gemini", false)

    fun setProfileSend(context: Context, on: Boolean) {
        context.getSharedPreferences(PLAIN_FILE, Context.MODE_PRIVATE).edit().putBoolean("profile_to_gemini", on).apply()
    }

    fun getModel(context: Context): String =
        context.getSharedPreferences(PLAIN_FILE, Context.MODE_PRIVATE).getString(KEY_MODEL, null)
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL

    /** Returns null when saved, or a short reason when the name is not acceptable. */
    fun saveModel(context: Context, raw: String): String? {
        val m = raw.trim().ifEmpty { DEFAULT_MODEL }
        if (!Regex("[A-Za-z0-9._-]{2,60}").matches(m)) return "Model names use only letters, digits, dots, dashes and underscores."
        context.getSharedPreferences(PLAIN_FILE, Context.MODE_PRIVATE).edit().putString(KEY_MODEL, m).apply()
        return null
    }
}
