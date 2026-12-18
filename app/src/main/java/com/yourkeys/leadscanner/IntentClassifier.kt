package com.yourkeys.leadscanner

import java.text.Normalizer

/**
 * Classificação local (sem internet) da intenção de compra de um comentário.
 * Pontuação de 0 a 100: QUENTE >= 50, MORNO >= 25, FRIO abaixo disso.
 */
object IntentClassifier {

    data class Result(val score: Int, val level: String)

    // Palavras ou frases exatas (já sem acento e em minúsculas)
    private val hotWords = listOf(
        "price", "prices", "pricing", "preco", "precos", "valor", "valores", "quanto", "how much",
        "cost", "custa", "payment plan", "plano de pagamento", "entrada", "down payment",
        "available", "disponivel", "dm", "dm me", "pm", "send me", "me envia", "me manda",
        "brochure", "details", "detalhes", "info", "informacao", "informacoes", "interested",
        "buy", "comprar", "viewing", "visita", "contact", "contato", "whatsapp", "call me",
        "me liga", "inbox", "mortgage", "financiamento", "golden visa", "roi", "yield",
        "rendimento", "floor plan", "planta", "condicoes", "parcelas", "parcelamento",
        "سعر", "السعر", "كم", "цена", "сколько", "стоимость"
    )
    private val hotPrefixes = listOf("interessad", "disponib", "orcament")

    private val warmWords = listOf(
        "location", "where", "onde", "community", "comunidade", "school", "schools", "escola",
        "escolas", "moving", "relocation", "invest", "investir", "investment", "investimento",
        "off plan", "offplan", "handover", "entrega", "family", "familia", "bedroom", "bedrooms",
        "quartos", "suites", "villa", "vila", "meydan", "sqft", "area", "rent", "aluguel",
        "visto", "visa"
    )
    private val warmPrefixes = listOf("mudan", "mudar")

    private val allKeywords: Set<String> = (hotWords + warmWords).toSet()

    fun normalize(text: String): String {
        val noAccents = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
        return " " + noAccents.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim() + " "
    }

    fun isKeyword(word: String): Boolean = normalize(word).trim() in allKeywords

    fun classify(text: String): Result {
        val n = normalize(text)
        var hot = 0
        var warm = 0
        for (w in hotWords) if (n.contains(" $w ")) hot++
        for (p in hotPrefixes) if (n.contains(" $p")) hot++
        for (w in warmWords) if (n.contains(" $w ")) warm++
        for (p in warmPrefixes) if (n.contains(" $p")) warm++
        var score = hot * 35 + warm * 15
        if (text.contains('?') || text.contains('؟')) score += 10
        if (score > 100) score = 100
        val level = when {
            score >= 50 -> "QUENTE"
            score >= 25 -> "MORNO"
            else -> "FRIO"
        }
        return Result(score, level)
    }

    fun detectLang(text: String): String {
        if (Regex("[\\u0600-\\u06FF]").containsMatchIn(text)) return "AR"
        if (Regex("[\\u0400-\\u04FF]").containsMatchIn(text)) return "RU"
        if (Regex("[ãõçêâ]", RegexOption.IGNORE_CASE).containsMatchIn(text)) return "PT"
        val n = normalize(text)
        val ptMarkers = listOf(
            " que ", " voce ", " qual ", " valor ", " quanto ", " tem ", " nao ", " para ",
            " com ", " uma ", " estamos ", " preco ", " muito ", " gostaria ", " oi ", " ola "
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
