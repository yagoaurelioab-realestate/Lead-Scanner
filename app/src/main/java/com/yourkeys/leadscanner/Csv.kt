package com.yourkeys.leadscanner

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Csv {
    fun build(leads: List<Lead>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder("\uFEFF")
        sb.append("usuario,nivel,temperatura,comentario,telefone,email,link,abertura,idioma,origem,data\n")
        for (l in leads) {
            val cols = listOf(
                l.displayUser(), l.level, "${l.score}%", l.comment, l.phone, l.email,
                l.link, l.opener, l.lang, l.source, fmt.format(Date(l.createdAt))
            )
            sb.append(cols.joinToString(",") { esc(it) }).append("\n")
        }
        return sb.toString()
    }

    private fun esc(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""
}
