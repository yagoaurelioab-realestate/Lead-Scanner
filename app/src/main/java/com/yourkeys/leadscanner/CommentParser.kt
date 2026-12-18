package com.yourkeys.leadscanner

data class TextNode(val text: String, val viewId: String, val top: Int, val left: Int)

data class ParsedComment(val user: String, val text: String)

/**
 * Transforma os textos visíveis da tela em pares (usuário, comentário).
 * É uma heurística: o modo diagnóstico do app ajuda a ajustá-la ao layout real.
 */
object CommentParser {

    private val usernameRegex = Regex("^@?[A-Za-z0-9._]{3,30}$")
    private val combinedRegex = Regex("^@?([A-Za-z0-9._]{3,30})\\s+(.+)$")
    private val timeRegex = Regex(
        "^\\d+\\s?(s|m|h|d|w|y|a|sem|min|seg|dia|dias|hora|horas|semana|semanas|minutos)\\.?$",
        RegexOption.IGNORE_CASE
    )
    private val countRegex = Regex("^[\\d.,]+\\s?[kKmM]?$")

    private val noise = setOf(
        "reply", "responder", "like", "likes", "curtir", "curtidas", "see translation",
        "ver traducao", "view replies", "ver respostas", "hide replies", "ocultar respostas",
        "comments", "comentarios", "send", "enviar", "add a comment", "adicione um comentario",
        "follow", "seguir", "following", "seguindo", "more", "mais", "ver mais", "see more",
        "author", "autor", "pinned", "fixado", "liked by creator", "curtido pelo criador",
        "edited", "editado", "translate", "traduzir", "original audio", "audio original",
        "share", "compartilhar", "save", "salvar", "message", "mensagem"
    )

    private fun clean(t: String): String = IntentClassifier.normalize(t).trim()

    fun isNoise(t: String): Boolean {
        if (t.length < 2) return true
        if (timeRegex.matches(t) || countRegex.matches(t)) return true
        val c = clean(t)
        if (c.isEmpty() || c in noise) return true
        if ((c.startsWith("view ") || c.startsWith("ver ")) && (c.contains("repl") || c.contains("respost"))) return true
        return false
    }

    fun isUsername(t: String): Boolean {
        if (!usernameRegex.matches(t)) return false
        if (IntentClassifier.isKeyword(t)) return false
        if (clean(t) in noise) return false
        val bare = t.removePrefix("@")
        return t.startsWith("@") ||
            bare.any { it == '.' || it == '_' || it.isDigit() } ||
            (bare == bare.lowercase() && bare.length >= 5)
    }

    fun parse(nodes: List<TextNode>): List<ParsedComment> {
        val out = mutableListOf<ParsedComment>()
        var pendingUser: String? = null
        for (n in nodes) {
            val t = n.text.replace('\n', ' ').trim()
            if (t.isEmpty() || isNoise(t)) continue
            if (isUsername(t)) {
                pendingUser = t.removePrefix("@")
                continue
            }
            var user = pendingUser
            var body = t
            if (user != null && body.startsWith("$user ")) {
                body = body.removePrefix("$user ").trim()
            }
            if (user == null) {
                val m = combinedRegex.find(t)
                if (m != null && n.viewId.contains("comment", ignoreCase = true) && isUsername(m.groupValues[1])) {
                    user = m.groupValues[1]
                    body = m.groupValues[2].trim()
                }
            }
            if (body.length < 2) continue
            out.add(ParsedComment(user ?: "?", body))
            pendingUser = null
        }
        return out.distinctBy { it.user + "|" + it.text }
    }
}
