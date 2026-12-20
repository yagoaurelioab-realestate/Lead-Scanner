package com.yourkeys.leadscanner

data class TextNode(val text: String, val viewId: String, val top: Int, val left: Int)

data class ParsedComment(val user: String, val text: String, val isAuthor: Boolean = false)

/**
 * Transforma os textos visíveis da tela em pares (usuário, comentário).
 * É uma heurística: o modo diagnóstico do app ajuda a ajustá-la ao layout real.
 */
object CommentParser {

    private val usernameRegex = Regex("^@?[A-Za-z0-9._]{3,30}$")
    private val combinedRegex = Regex("^@?([A-Za-z0-9._]{3,30})\\s+(.+)$")
    private val timeRegex = Regex(
        "^[•·]?\\s*\\d+\\s?(s|m|h|d|w|y|a|sem|min|seg|dia|dias|hora|horas|semana|semanas|minutos)\\.?$",
        RegexOption.IGNORE_CASE
    )
    private val countRegex = Regex("^[\\d.,]+\\s?[kKmM]?$")
    // Datas que o Instagram mostra no lugar de "7w": "November 2", "Nov 2, 2025", "2 de novembro"
    private val monthNames = "(jan|feb|fev|mar|apr|abr|may|mai|jun|jul|aug|ago|sep|set|oct|out|nov|dec|dez)[a-zç]*\\.?"
    private val dateRegex = Regex(
        "^($monthNames\\s+\\d{1,2}(,\\s*\\d{4})?|\\d{1,2}\\s+(de\\s+)?$monthNames(\\s+(de\\s+)?\\d{4})?)$",
        RegexOption.IGNORE_CASE
    )
    // Formato do Instagram: "felipesfxx said Incrível 👏❤️"
    private val saidRegex = Regex(
        "^@?([A-Za-z0-9._]{2,30})\\s+(said|disse|dijo|a dit|sagte|ha detto|comentou|commented)\\s*:?\\s+(.+)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val goToProfile = Regex("^(go to|view|ver|ir para)\\s+.+('s)?\\s+(profile|story|perfil|stories)$", RegexOption.IGNORE_CASE)
    // Localização do post: "Dubai, UAE", "Meydan, Dubai", "Dubai - United Arab Emirates"
    private val locationRegex = Regex(
        "^[\\p{L} .'-]{2,40}\\s*[,\\-–]\\s*(uae|u\\.a\\.e\\.?|united arab emirates|emirados arabes unidos|emirados árabes unidos|dubai|abu dhabi)$",
        RegexOption.IGNORE_CASE
    )

    // "nome 6w", "nome • Author", "nome · 2 sem" -> remove o final
    private val trailingMeta = Regex(
        "(\\s*[•·]\\s*|\\s+)(\\d+\\s?(s|m|h|d|w|y|sem|min|seg|dia|dias|hora|horas|semana|semanas)\\.?|author|autor|aut…|aut\\.\\.\\.|aut|edited|editado|pinned|fixado)$",
        RegexOption.IGNORE_CASE
    )
    private val authorMark = Regex("^[•·]?\\s*(author|autor|aut…|aut\\.\\.\\.|aut)$", RegexOption.IGNORE_CASE)
    private val authorInside = Regex("(author|autor|aut…|aut\\.\\.\\.)", RegexOption.IGNORE_CASE)
    private val leadingMentions = Regex("^(@[A-Za-z0-9._]+[\\s,]*)+")
    private val profileWords = setOf("profile", "picture", "perfil", "foto", "story", "stories", "reel", "reels", "avatar")

    private val noise = setOf(
        "reply", "responder", "like", "likes", "curtir", "curtidas", "see translation",
        "ver traducao", "view replies", "ver respostas", "hide replies", "ocultar respostas",
        "comments", "comentarios", "send", "enviar", "add a comment", "adicione um comentario",
        "follow", "seguir", "following", "seguindo", "more", "mais", "ver mais", "see more",
        "author", "autor", "aut", "pinned", "fixado", "liked by creator", "curtido pelo criador",
        "edited", "editado", "translate", "traduzir", "original audio", "audio original",
        "share", "compartilhar", "save", "salvar", "message", "mensagem", "gif",
        "posts", "followers", "following", "seguidores", "publicacoes", "options", "opcoes", "back",
        "voltar", "similar accounts", "contas semelhantes", "reels", "reposted", "photos of you",
        "grid view", "highlight", "profile picture", "foto do perfil", "shared a note", "compartilhou uma nota"
    )

    private fun clean(t: String): String = IntentClassifier.normalize(t).trim()

    fun isNoise(t: String): Boolean {
        if (t.length < 2) return true
        if (timeRegex.matches(t) || countRegex.matches(t)) return true
        val c = clean(t)
        if (c.isEmpty() || c in noise) return true
        if ((c.startsWith("view ") || c.startsWith("ver ")) && (c.contains("repl") || c.contains("respost"))) return true
        if (c.startsWith("replying to") || c.startsWith("respondendo a")) return true
        if (locationRegex.matches(t.trim())) return true
        if (dateRegex.matches(t.trim())) return true
        if (goToProfile.matches(t.trim())) return true
        return false
    }

    private fun strongUsername(t: String): Boolean =
        t.startsWith("@") || t.removePrefix("@").any { it == '.' || it == '_' || it.isDigit() }

    fun isUsername(t: String, triggers: Set<String> = emptySet()): Boolean {
        if (!usernameRegex.matches(t)) return false
        val c = clean(t)
        if (IntentClassifier.isKeyword(t) || c in triggers || c in noise || c in profileWords) return false
        val bare = t.removePrefix("@")
        return strongUsername(t) || (bare == bare.lowercase() && bare.length >= 5)
    }

    /** Remove tempo e marcas como "Author" do final; informa se era o autor do post. */
    private fun stripMeta(t: String): Pair<String, Boolean> {
        var s = t.trim()
        var author = false
        var guard = 0
        while (guard++ < 4) {
            val m = trailingMeta.find(s) ?: break
            if (authorInside.containsMatchIn(m.value)) author = true
            s = s.substring(0, m.range.first).trim()
            if (s.isEmpty()) break
        }
        return s to author
    }

    /** Descrições de foto de perfil ("fulano's profile picture") revelam o usuário. */
    private fun userFromProfileDesc(t: String, triggers: Set<String>): String? {
        val c = clean(t)
        if (!(c.contains("profile") || c.contains("perfil") || c.contains("foto") || c.contains("avatar"))) return null
        return Regex("@?[A-Za-z0-9._]{3,30}").findAll(t)
            .map { it.value.removeSuffix("'s").removePrefix("@") }
            .firstOrNull { it.lowercase() !in profileWords && isUsername(it, triggers) }
    }

    private val descPrefix = Regex(
        "^(?:comment by |comentario de |comentário de |reply by |resposta de )?@?([A-Za-z0-9._]{3,30})(?: commented| comentou| replied| respondeu)?[:,]?\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )
    private val descLeadingMeta = Regex(
        "^((\\d+\\s?(s|m|h|d|w|y|sem|min|seg)\\.?|author|autor|verified|verificado)\\b\\s*[•·,]?\\s*)+",
        RegexOption.IGNORE_CASE
    )
    private val descTrailingMeta = Regex(
        "([\\s,•·]+(\\d+\\s?(s|m|h|d|w|y|sem|min|seg)\\.?|reply|responder|like|curtir|see translation|ver traducao|ver tradução|\\d+\\s?likes?|\\d+\\s?curtidas?|view replies|ver respostas))+[\\s.]*$",
        RegexOption.IGNORE_CASE
    )

    /**
     * Quando o app entrega o comentário inteiro como descrição de um bloco
     * (ex.: "jonas.campos88 Dubai 1w Reply"), separa usuário e texto.
     */
    fun parseDescriptions(descs: List<String>, triggers: Set<String> = emptySet()): List<ParsedComment> {
        val out = mutableListOf<ParsedComment>()
        for (raw in descs) {
            val d = raw.trim()
            val said = saidRegex.matchEntire(d)
            if (said != null) {
                val body = said.groupValues[3].replace(leadingMentions, "").trim()
                if (body.isNotEmpty()) out.add(ParsedComment(said.groupValues[1], body, false))
                continue
            }
            val m = descPrefix.find(d) ?: continue
            val user = m.groupValues[1]
            if (!isUsername(user, triggers)) continue
            var body = m.groupValues[2].trim()
            val metaHead = descLeadingMeta.find(body)?.value ?: ""
            val isAuthor = authorInside.containsMatchIn(metaHead)
            body = body.removePrefix(metaHead).trim()
            body = descTrailingMeta.replace(body, "").trim()
            body = body.replace(leadingMentions, "").trim()
            if (body.length < 2 || isNoise(body)) continue
            if (clean(body).contains("profile picture") || clean(body).contains("foto do perfil")) continue
            out.add(ParsedComment(user, body, isAuthor))
        }
        return out
    }

    /**
     * Leitura principal do Instagram: cada comentário vem como "usuario said texto".
     * O autor do post é quem tem a marca "Author" logo depois do nome.
     */
    fun parseSaid(nodes: List<TextNode>): List<ParsedComment> {
        val authors = HashSet<String>()
        for (i in nodes.indices) {
            val t = nodes[i].text.trim()
            if (!usernameRegex.matches(t)) continue
            for (j in i + 1..minOf(i + 4, nodes.size - 1)) {
                if (authorMark.matches(nodes[j].text.trim())) {
                    authors.add(t.removePrefix("@").lowercase())
                    break
                }
            }
        }
        val out = mutableListOf<ParsedComment>()
        for (n in nodes) {
            val m = saidRegex.matchEntire(n.text.trim()) ?: continue
            val user = m.groupValues[1]
            val body = m.groupValues[3].replace('\n', ' ').replace(leadingMentions, "").trim()
            if (body.isEmpty()) continue
            out.add(ParsedComment(user, body, user.lowercase() in authors))
        }
        return out.distinctBy { it.user + "|" + it.text }
    }

    fun parse(nodes: List<TextNode>, triggers: Set<String> = emptySet()): List<ParsedComment> {
        // Se a tela usa o formato "usuario said texto", ele é exato: usa só ele
        val said = parseSaid(nodes)
        if (said.isNotEmpty()) return said

        val out = mutableListOf<ParsedComment>()
        var pendingUser: String? = null
        var pendingAuthor = false

        for (n in nodes) {
            val t = n.text.replace('\n', ' ').trim()
            if (t.isEmpty()) continue

            // Marca isolada "• Author" logo após o nome
            if (authorMark.matches(t)) {
                if (pendingUser != null) pendingAuthor = true
                continue
            }

            // Descrição da foto de perfil
            val fromDesc = userFromProfileDesc(t, triggers)
            if (fromDesc != null) {
                pendingUser = fromDesc
                pendingAuthor = false
                continue
            }

            if (isNoise(t)) continue

            // Nome de usuário (com ou sem "6w" / "• Author" no final)
            val (stripped, authorFlag) = stripMeta(t)
            val hadMeta = stripped != t
            if (stripped.isNotEmpty() && isUsername(stripped, triggers)) {
                // Mesmo nome que veio da foto de perfil: é o nome do comentário, não o texto
                if (pendingUser != null && stripped.removePrefix("@").equals(pendingUser, ignoreCase = true)) {
                    pendingAuthor = pendingAuthor || authorFlag
                    continue
                }
                // Sem marca de tempo e já existe um nome pendente: provavelmente é um comentário curto
                val looksLikeBody = pendingUser != null && !hadMeta && !strongUsername(stripped)
                if (!looksLikeBody) {
                    pendingUser = stripped.removePrefix("@")
                    pendingAuthor = authorFlag
                    continue
                }
            }

            var user = pendingUser
            var body = t
            if (user != null && body.startsWith("$user ")) {
                body = body.removePrefix("$user ").trim()
            }
            if (user == null) {
                val m = combinedRegex.find(t)
                if (m != null && n.viewId.contains("comment", ignoreCase = true) && isUsername(m.groupValues[1], triggers)) {
                    user = m.groupValues[1]
                    body = m.groupValues[2].trim()
                }
            }

            val isAuthor = pendingAuthor
            val startsWithMention = body.startsWith("@")
            body = body.replace(leadingMentions, "").trim()
            if (body.length < 2 && !startsWithMention) continue
            if (body.isEmpty()) continue

            out.add(ParsedComment(user ?: "?", body, isAuthor))
            pendingUser = null
            pendingAuthor = false
        }
        return out.distinctBy { it.user + "|" + it.text }
    }
}
