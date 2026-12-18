package com.yourkeys.leadscanner

import org.json.JSONObject

data class Lead(
    val id: String,
    var user: String,
    var comment: String,
    var score: Int,
    var level: String,
    var lang: String,
    var source: String,
    var phone: String = "",
    var email: String = "",
    var link: String = "",
    var opener: String = "",
    var createdAt: Long = System.currentTimeMillis()
) {
    fun hasContact(): Boolean = phone.isNotBlank() || email.isNotBlank()

    fun displayUser(): String = if (user == "?") "@(sem nome)" else "@$user"

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("user", user)
        put("comment", comment)
        put("score", score)
        put("level", level)
        put("lang", lang)
        put("source", source)
        put("phone", phone)
        put("email", email)
        put("link", link)
        put("opener", opener)
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject): Lead = Lead(
            id = o.optString("id"),
            user = o.optString("user"),
            comment = o.optString("comment"),
            score = o.optInt("score"),
            level = o.optString("level"),
            lang = o.optString("lang"),
            source = o.optString("source"),
            phone = o.optString("phone"),
            email = o.optString("email"),
            link = o.optString("link"),
            opener = o.optString("opener"),
            createdAt = o.optLong("createdAt", System.currentTimeMillis())
        )

        fun normalizeUser(u: String): String = u.trim().removePrefix("@").lowercase()

        fun makeId(user: String, comment: String): String =
            (normalizeUser(user) + "|" + comment.trim().lowercase()).hashCode().toString()
    }
}
