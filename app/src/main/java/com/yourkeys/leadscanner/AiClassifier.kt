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

    /**
     * Classifica vários comentários da tela de uma vez (só os que a regra local não marcou como QUENTE).
     * O resultado volta pela callback, em outra thread.
     */
    fun classifyBatchAsync(ctx: Context, items: List<Pair<String, String>>, done: (Map<String, Int>) -> Unit) {
        val store = LeadStore(ctx)
        val key = store.apiKey
        if (key.isBlank() || items.isEmpty()) return
        Thread {
            try {
                val list = StringBuilder()
                items.forEachIndexed { i, (_, text) -> list.append(i + 1).append(". ").append(text.take(200)).append("\n") }
                val prompt =
                    "Você analisa comentários em posts de imóveis em Dubai para um corretor.\n" +
                        "Para cada comentário, dê a TEMPERATURA (0 a 100) do interesse em comprar ou investir:\n" +
                        "90-100 = pede ação: contato, privado, preço, mais informações, como comprar.\n" +
                        "70-89 = declara interesse: \"tenho interesse\", \"quero\", palavra-chave pedida no post.\n" +
                        "35-69 = interesse fraco ou hipotético: \"eu compraria\", \"interessante\".\n" +
                        "10-34 = só elogio: \"lindo\", \"muito legal\".\n0-9 = sem relação.\n\n" +
                        list.toString() +
                        "\nResponda SOMENTE com um JSON: [{\"i\": 1, \"score\": 80}, ...]"
                val text = rawCall(key, prompt, 600)
                val start = text.indexOf('[')
                val end = text.lastIndexOf(']')
                if (start < 0 || end <= start) throw IllegalStateException("Resposta da IA sem lista")
                val arr = JSONArray(text.substring(start, end + 1))
                val out = HashMap<String, Int>()
                for (k in 0 until arr.length()) {
                    val o = arr.optJSONObject(k) ?: continue
                    val idx = o.optInt("i") - 1
                    if (idx in items.indices) out[items[idx].first] = o.optInt("score").coerceIn(0, 100)
                }
                store.lastAiError = ""
                done(out)
            } catch (e: Exception) {
                Log.w("LeadScanner", "Falha na IA (lote)", e)
                store.lastAiError = e.message ?: e.toString()
            }
        }.start()
    }

    private fun prompt(l: Lead): String =
        "Você ajuda um corretor de imóveis em Dubai (vilas e off-plan, por exemplo em Meydan) a qualificar leads.\n" +
            "Comentário de @${l.user} em um post de imóvel: \"${l.comment}\"\n\n" +
            "Responda SOMENTE com um JSON neste formato:\n" +
            "{\"score\": temperatura de 0 a 100 (90+ pede contato/preço/informação; 70+ declara interesse; 35+ interesse fraco; abaixo disso elogio), " +
            "\"nivel\": \"QUENTE\" (70+) ou \"MORNO\" (35-69) ou \"FRIO\", " +
            "\"abertura\": \"primeira mensagem curta e natural, no mesmo idioma do comentário, citando o que a pessoa perguntou\"}"

    private fun call(key: String, prompt: String): AiResult {
        val text = rawCall(key, prompt, 300)
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) throw IllegalStateException("Resposta da IA sem JSON")
        val j = JSONObject(text.substring(start, end + 1))
        val score = if (j.has("score")) j.optInt("score") else null
        val level = j.optString("nivel").uppercase().takeIf { it in setOf("QUENTE", "MORNO", "FRIO") }
        return AiResult(score, level, j.optString("abertura"))
    }

    private fun rawCall(key: String, prompt: String, maxTokens: Int): String {
        val conn = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 40000
            conn.doOutput = true
            conn.setRequestProperty("content-type", "application/json")
            conn.setRequestProperty("x-api-key", key)
            conn.setRequestProperty("anthropic-version", "2023-06-01")

            val body = JSONObject()
                .put("model", MODEL)
                .put("max_tokens", maxTokens)
                .put(
                    "messages",
                    JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
                )
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code: ${resp.take(200)}")
            return JSONObject(resp).getJSONArray("content").getJSONObject(0).optString("text")
        } finally {
            conn.disconnect()
        }
    }
}
