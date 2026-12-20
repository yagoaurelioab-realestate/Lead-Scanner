package com.yourkeys.leadscanner

import java.text.Normalizer

/**
 * Classificação local (sem internet) da intenção de compra de um comentário.
 * Pontuação de 0 a 100: QUENTE >= 50, MORNO >= 20, FRIO abaixo disso.
 * Qualquer sinal claro de interesse (pedir preço, contato, informação, dizer "tenho interesse")
 * já vale QUENTE.
 */
object IntentClassifier {

    /** score = temperatura do comentário, de 0% a 100%. */
    data class Result(val score: Int, val level: String)

    // ---- 90%: pede ação (contato, preço, informação, como comprar) ----
    private val strongWords = listOf(
        "dm", "pm", "inbox", "preco", "precos", "valor", "valores", "quanto", "details", "detalhes",
        "brochure", "contato", "contact", "whatsapp", "zap", "wpp", "telefone", "price", "prices",
        "precio", "cuanto", "سعر", "السعر", "كم", "تفاصيل", "цена", "сколько", "подробнее"
    )
    private val strongPhrases = listOf(
        "me chama", "me chame", "chama no", "chama pv", "chama dm", "no privado", "no pv", "no direct",
        "no inbox", "no dm", "dm me", "pm me", "inbox me", "me manda", "me mande", "manda mais",
        "me envia", "me envie", "envia mais", "me passa", "me passe", "mais informac", "mais info",
        "quero saber", "gostaria de saber", "saber mais", "como faco", "como faz pra", "como faz para",
        "como compr", "como invest", "como adquir", "como consigo", "como funciona", "quanto cust",
        "quanto e", "quanto sai", "quanto fica", "qual o valor", "qual valor", "qual o preco",
        "qual preco", "pricing", "how much", "send me", "send details", "more info", "more details",
        "tell me more", "contact me", "call me", "text me", "message me", "meu numero", "my number",
        "plano de pagamento", "payment plan", "entrada", "down payment", "agendar", "marcar visita",
        "fazer uma visita", "viewing", "disponivel", "available", "reserv", "orcament", "financ", "parcel",
        "informacion", "mandame", "contat"
    )

    // ---- 70%: declara interesse ----
    private val mediumWords = listOf("quero", "info", "infos", "link", "interesse", "interested", "quiero", "comprar", "buy", "مهتم", "интересно")
    private val mediumPhrases = listOf(
        "tenho interesse", "interessad", "im interested", "i m interested", "interest in", "eu quero",
        "quero investir", "quero comprar", "i want", "i need", "me interesa",
        "investir", "invest in", "quero morar"
    )

    // ---- 40%: interesse fraco ----
    private val softPhrases = listOf(
        "interessante", "interesting", "mudan", "mudar", "relocat", "moving to", "which community",
        "qual comunidade", "qual bairro", "qual regiao", "onde fica", "where is", "qual empreendimento",
        "qual projeto", "nome do projeto", "which project", "what project", "quando entrega", "handover date"
    )

    // ---- 35%: interesse hipotético ("eu compraria") ----
    private val wishPhrases = listOf(
        "compraria", "would buy", "i d buy", "id buy", "sonho de", "meu sonho", "my dream",
        "quem me dera", "se eu tivesse", "um dia", "someday", "goals"
    )

    // ---- 15%: só elogio ----
    private val praiseWords = listOf(
        "lindo", "linda", "top", "show", "wow", "amazing", "beautiful", "perfeito", "perfect",
        "gostei", "adorei", "amei", "love", "sonho", "dream", "incrivel", "sensacional", "espetacular"
    )
    private val praisePhrases = listOf("maravilh", "muito legal", "que legal", "que demais", "parabens")

    // ---- contexto do imóvel: soma alguns pontos ----
    private val contextPhrases = listOf(
        "meydan", "villa", "vila", "quartos", "bedroom", "off plan", "offplan", "handover",
        "golden visa", "visto", "roi", "rendimento", "yield", "escola", "school", "familia",
        "family", "community", "comunidade", "onde fica", "where", "location", "localiza", "aluguel", "rent"
    )

    private val negations = listOf(
        " nao tenho interesse ", " sem interesse ", " not interested ", " no thanks ",
        " nao quero ", " no quiero "
    )

    private val allKeywords: Set<String> =
        (strongWords + mediumWords + praiseWords).toSet() + setOf("villa", "vila", "meydan", "where", "onde")

    fun normalize(text: String): String {
        val noAccents = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
        return " " + noAccents.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim() + " "
    }

    fun isKeyword(word: String): Boolean = normalize(word).trim() in allKeywords

    /** QUENTE a partir de 70%, MORNO a partir de 35%, abaixo disso FRIO. */
    fun levelFor(score: Int): String = when {
        score >= 70 -> "QUENTE"
        score >= 35 -> "MORNO"
        else -> "FRIO"
    }

    private fun countWords(n: String, list: List<String>) = list.count { n.contains(" ${it.trim()} ") }
    private fun countPhrases(n: String, list: List<String>) = list.count { n.contains(" $it") }

    /**
     * triggers: palavras-gatilho do post (ex.: "comente DUBAI"), já normalizadas.
     * repeated: o mesmo comentário curto foi escrito por vários usuários na tela.
     */
    fun classify(text: String, triggers: Set<String> = emptySet(), repeated: Boolean = false): Result {
        val n = normalize(text)
        val trimmed = n.trim()
        if (trimmed.isEmpty() || negations.any { n.contains(it) }) return Result(0, "FRIO")

        val strong = countWords(n, strongWords) + countPhrases(n, strongPhrases)
        val medium = countWords(n, mediumWords) + countPhrases(n, mediumPhrases)
        val soft = countPhrases(n, softPhrases)
        val wish = countPhrases(n, wishPhrases)
        val praise = countWords(n, praiseWords) + countPhrases(n, praisePhrases)
        val context = countPhrases(n, contextPhrases)

        var base = when {
            strong > 0 -> 90
            medium > 0 -> 70
            soft > 0 -> 40
            wish > 0 -> 35
            praise > 0 -> 15
            else -> 0
        }

        // "um dia", "eu compraria", "meu sonho": interesse hipotético, nunca passa de MORNO sem pedido claro
        if (wish > 0 && strong == 0) base = minOf(base, 40)

        // Palavra-chave pedida no post ("comente DUBAI") ou repetida por várias pessoas
        val words = trimmed.split(" ").size
        if (triggers.any { it.isNotEmpty() && n.contains(" $it ") }) {
            // Palavra-chave sua: vale mesmo que só uma pessoa escreva, em qualquer parte do comentário
            base = maxOf(base, if (words <= 5) 85 else 70)
        } else if (repeated && words <= 5) {
            base = maxOf(base, 75)
        }

        if (wish > 0 && strong == 0) base = minOf(base, 40)

        val signals = strong + medium
        var score = base
        if (signals > 1) score += 5 * (signals - 1)
        score += minOf(context, 2) * 8
        if (base > 0 && (text.contains('?') || text.contains('؟'))) score += 5
        if (score > 100) score = 100
        return Result(score, levelFor(score))
    }

    fun detectLang(text: String): String {
        if (Regex("[\\u0600-\\u06FF]").containsMatchIn(text)) return "AR"
        if (Regex("[\\u0400-\\u04FF]").containsMatchIn(text)) return "RU"
        if (Regex("[ãõçêâ]", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "PT"
        val n = normalize(text)
        val ptMarkers = listOf(
            " que ", " voce ", " qual ", " valor ", " quanto ", " tem ", " nao ", " para ",
            " com ", " uma ", " estamos ", " preco ", " muito ", " gostaria ", " oi ", " ola ",
            " quero ", " tenho ", " interesse ", " me ", " chama ", " como "
        )
        return if (ptMarkers.any { n.contains(it) }) "PT" else "EN"
    }
}

object Openers {
    fun default(lang: String): String = when (lang) {
        "PT" -> "Olá! Vi seu comentário sobre o imóvel em Dubai. Posso te enviar valores e condições de pagamento? Prefere por aqui ou por ligação?"
        "AR" -> "مرحباً! رأيت تعليقك عن العقار في دبي. هل يمكنني إرسال الأسعار وخطة الدفع لك؟"
        "RU" -> "Здравствуйте! Видел ваш комментарий о недвижимости в Дубае. Могу отправить цены и план оплаты?"
        else -> "Hi! I saw your comment about the property in Dubai. Happy to send you prices and the payment plan. Would you prefer WhatsApp or a quick call?"
    }
}
