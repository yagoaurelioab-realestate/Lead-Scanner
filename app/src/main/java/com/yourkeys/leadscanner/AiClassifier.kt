package com.yourkeys.leadscanner

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Opcional: com uma chave da API do Claude, refina a nota do lead
 * e escreve uma mensagem de abertura personalizada.
 */
object AiClassifier {

    private const val MODEL = "claude-haiku-5-5"

    data class AiResult(val score: Int?, val level: String?, val opener: String)

    fun enrichAsync(ctx: Context, leadIds: List<String>) {
        val store = LeadStore(ctx)
        val key = store.apiKey
        if (key.isBlank() || leadIds.isEmpty()) return
        Thread {
            for (id in leadIds) {
                val lead = store.all().firstOrNull { it.id == id } ?: continue
                try {
                    val res = call(key, prompt(lead))
                    store.update(id) { l ->
                        res.score?.let { l.score = it.coerceIn(0, 100) }
                        res.level?.let { l.level = it }
                        if (res.opener.isNotBlank()) l.opener = res.opener
                    }
                    store.lastAiError = ""
                } catch (e: Exception) {
                    Log.w("LeadScanner", "Falha na IA", e)
                    store.lastAiError = e.message ?: e.toString()
                }
            }
        }.start()
    }

    private fun prompt(l: Lead): String =
        "Você ajuda um corretor de imóveis em Dubai (vilas e off-plan, por exemplo em Meydan) a qualificar leads.\n" +
            "Comentário de @${l.user} em um post de imóvel: \"${l.comment}\"\n\n" +
            "Responda SOMENTE com um JSON neste formato:\n" +
            "{\"score\": número de 0 a 100 indicando a intenção de compra, " +
            "\"nivel\": \"QUENTE\" ou \"MORNO\" ou \"FRIO\", " +
            "\"abertura\": \"primeira mensagem curta e natural, no mesmo idioma do comentário, citando o que a pessoa perguntou\"}"

    private fun call(key: String, prompt: String): AiResult {
        val conn = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.doOutput = true
            conn.setRequestProperty("content-type", "application/json")
            conn.setRequestProperty("x-api-key", key)
            conn.setRequestProperty("anthropic-version", "2023-06-01")

            val body = JSONObject()
                .put("model", MODEL)
                .put("max_tokens", 300)
                .put(
                    "messages",
                    JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
                )
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code: ${resp.take(200)}")

            val text = JSONObject(resp).getJSONArray("content").getJSONObject(0).optString("text")
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start < 0 || end <= start) throw IllegalStateException("Resposta da IA sem JSON")
            val j = JSONObject(text.substring(start, end + 1))

            val score = if (j.has("score")) j.optInt("score") else null
            val level = j.optString("nivel").uppercase().takeIf { it in setOf("QUENTE", "MORNO", "FRIO") }
            return AiResult(score, level, j.optString("abertura"))
        } finally {
            conn.disconnect()
        }
    }
}
