package com.yourkeys.leadscanner

/** Extrai telefone, e-mail e link dos textos visíveis de um perfil (bio). */
object ContactExtractor {

    data class Contacts(val phone: String, val email: String, val link: String) {
        fun isEmpty(): Boolean = phone.isEmpty() && email.isEmpty() && link.isEmpty()
    }

    private val emailRe = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val waRe = Regex("wa\\.me/\\+?(\\d{8,15})", RegexOption.IGNORE_CASE)
    private val phoneRe = Regex("(?:\\+|00)?\\d[\\d\\s().-]{7,18}\\d")
    private val linkRe = Regex(
        "(?:https?://)?(?:www\\.)?[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\." +
            "(?:com|ae|me|io|net|org|link|bio|ee|co|br|app|site|page)(?:/[\\w./?=&%-]*)?",
        RegexOption.IGNORE_CASE
    )

    fun extract(lines: List<String>): Contacts {
        val all = lines.joinToString("\n")
        val email = emailRe.find(all)?.value ?: ""
        val withoutEmails = emailRe.replace(all, " ")

        var phone = waRe.find(withoutEmails)?.groupValues?.get(1)?.let { "+$it" } ?: ""
        if (phone.isEmpty()) {
            phone = phoneRe.findAll(withoutEmails)
                .map { it.value.trim() }
                .firstOrNull { candidate -> candidate.count { it.isDigit() } in 9..15 }
                ?: ""
        }

        val link = linkRe.findAll(withoutEmails)
            .map { it.value }
            .firstOrNull { !it.contains("instagram.com", true) && !it.contains("tiktok.com", true) }
            ?: ""

        return Contacts(cleanPhone(phone), email, link)
    }

    fun cleanPhone(p: String): String {
        if (p.isBlank()) return ""
        val digits = p.filter { it.isDigit() }
        return when {
            p.trim().startsWith("+") -> "+$digits"
            digits.startsWith("00") -> "+" + digits.removePrefix("00")
            else -> digits
        }
    }
}
