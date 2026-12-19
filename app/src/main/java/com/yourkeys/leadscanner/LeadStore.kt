package com.yourkeys.leadscanner

import android.content.Context
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Guarda leads, ajustes e contadores do dia no próprio celular. */
class LeadStore(ctx: Context) {

    companion object {
        private val LOCK = Any()
        const val DEFAULT_TRIGGERS = "dubai, eu quero, quero, quero saber, info, link, me chama, interesse, vila, villa, meydan"
    }

    private val prefs = ctx.applicationContext.getSharedPreferences("lead_scanner", Context.MODE_PRIVATE)

    // ---------- Leads ----------

    fun all(): MutableList<Lead> = synchronized(LOCK) {
        val raw = prefs.getString("leads", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val list = mutableListOf<Lead>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(Lead.fromJson(o))
        }
        list
    }

    private fun saveAll(list: List<Lead>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("leads", arr.toString()).apply()
    }

    /** Retorna true se o lead é novo. */
    fun upsert(lead: Lead): Boolean = synchronized(LOCK) {
        val list = all()
        if (list.any { it.id == lead.id }) return@synchronized false
        list.add(0, lead)
        saveAll(list)
        true
    }

    fun update(id: String, block: (Lead) -> Unit) = synchronized(LOCK) {
        val list = all()
        val lead = list.firstOrNull { it.id == id } ?: return@synchronized
        block(lead)
        saveAll(list)
    }

    fun delete(id: String) = synchronized(LOCK) {
        val list = all()
        list.removeAll { it.id == id }
        saveAll(list)
    }

    fun clearAll() = synchronized(LOCK) {
        saveAll(emptyList())
    }

    /** Junta os contatos do perfil ao lead do mesmo usuário (ou cria um novo). */
    fun attachContacts(user: String, c: ContactExtractor.Contacts, source: String): Lead = synchronized(LOCK) {
        val list = all()
        val key = Lead.normalizeUser(user)
        val matches = if (key == "?") emptyList() else list.filter { Lead.normalizeUser(it.user) == key }
        if (matches.isNotEmpty()) {
            for (l in matches) {
                if (c.phone.isNotEmpty()) l.phone = c.phone
                if (c.email.isNotEmpty()) l.email = c.email
                if (c.link.isNotEmpty()) l.link = c.link
            }
            saveAll(list)
            return@synchronized matches.first()
        }
        val lead = Lead(
            id = Lead.makeId(user, "(perfil)"),
            user = user.removePrefix("@"),
            comment = "(capturado do perfil)",
            score = 0,
            level = "PERFIL",
            lang = "",
            source = source,
            phone = c.phone,
            email = c.email,
            link = c.link,
            opener = Openers.default("EN")
        )
        list.removeAll { it.id == lead.id }
        list.add(0, lead)
        saveAll(list)
        lead
    }

    // ---------- Ajustes ----------

    var apiKey: String
        get() = prefs.getString("api_key", "") ?: ""
        set(v) { prefs.edit().putString("api_key", v.trim()).apply() }

    var dailyLimit: Int
        get() = prefs.getInt("daily_limit", 40)
        set(v) { prefs.edit().putInt("daily_limit", v.coerceIn(5, 500)).apply() }

    var triggers: String
        get() = prefs.getString("triggers", DEFAULT_TRIGGERS) ?: DEFAULT_TRIGGERS
        set(v) { prefs.edit().putString("triggers", v).apply() }

    fun triggerSet(): Set<String> =
        triggers.split(',', ';', '\n')
            .map { IntentClassifier.normalize(it).trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    var autoSave: Boolean
        get() = prefs.getBoolean("auto_save", true)
        set(v) { prefs.edit().putBoolean("auto_save", v).apply() }

    var lastServiceError: String
        get() = prefs.getString("last_service_error", "") ?: ""
        set(v) { prefs.edit().putString("last_service_error", v).apply() }

    var lastAiError: String
        get() = prefs.getString("last_ai_error", "") ?: ""
        set(v) { prefs.edit().putString("last_ai_error", v).apply() }

    var lastDiagnostic: String
        get() = prefs.getString("last_diagnostic", "") ?: ""
        set(v) { prefs.edit().putString("last_diagnostic", v).apply() }

    // ---------- Contadores do dia ----------

    private fun today(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    private fun resetIfNewDay() {
        val t = today()
        if (prefs.getString("day", "") != t) {
            prefs.edit()
                .putString("day", t)
                .putInt("profiles_today", 0)
                .putStringSet("seen_today", HashSet())
                .apply()
        }
    }

    fun profilesToday(): Int = synchronized(LOCK) {
        resetIfNewDay()
        prefs.getInt("profiles_today", 0)
    }

    fun incrementProfilesToday(): Int = synchronized(LOCK) {
        resetIfNewDay()
        val n = prefs.getInt("profiles_today", 0) + 1
        prefs.edit().putInt("profiles_today", n).apply()
        n
    }

    fun addCommentsRead(hashes: Collection<Int>) = synchronized(LOCK) {
        if (hashes.isEmpty()) return@synchronized
        resetIfNewDay()
        val set = HashSet(prefs.getStringSet("seen_today", emptySet()) ?: emptySet())
        if (set.size > 5000) return@synchronized
        val before = set.size
        hashes.forEach { set.add(it.toString()) }
        if (set.size != before) prefs.edit().putStringSet("seen_today", set).apply()
    }

    fun commentsReadToday(): Int = synchronized(LOCK) {
        resetIfNewDay()
        prefs.getStringSet("seen_today", emptySet())?.size ?: 0
    }
}
