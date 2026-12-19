package com.yourkeys.leadscanner

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast

/**
 * Lê o texto que já está visível na tela enquanto VOCÊ rola.
 * Não clica, não rola, não curte e não envia nada sozinho.
 */
class LeadScannerService : AccessibilityService(), BubbleOverlay.Listener {

    companion object {
        @Volatile
        var instance: LeadScannerService? = null

        val TARGETS = setOf(
            "com.instagram.android",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.facebook.katana",
            "com.google.android.youtube"
        )

        fun sourceName(pkg: String): String = when (pkg) {
            "com.instagram.android" -> "Instagram"
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill" -> "TikTok"
            "com.facebook.katana" -> "Facebook"
            "com.google.android.youtube" -> "YouTube"
            else -> pkg
        }
    }

    private lateinit var store: LeadStore
    private lateinit var bubble: BubbleOverlay
    private val handler = Handler(Looper.getMainLooper())
    private var currentPkg = ""
    private var screenLeads: List<Pair<ParsedComment, IntentClassifier.Result>> = emptyList()
    private val scanRunnable = Runnable { safe("leitura") { scanScreen() } }
    private val visibilityRunnable = Runnable { safe("bolha") { updateBubbleVisibility() } }

    /** Um erro nunca derruba o serviço: fica registrado e aparece na tela inicial do app. */
    private fun safe(where: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            val frame = e.stackTrace.firstOrNull { it.className.contains("leadscanner") }
            val at = if (frame != null) " em ${frame.fileName}:${frame.lineNumber}" else ""
            val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date())
            if (::store.isInitialized) store.lastServiceError = "$time · $where: ${e.javaClass.simpleName} ${e.message ?: ""}$at"
        }
    }

    private fun showBubble() {
        bubble.show()
        if (!bubble.isShowing() && bubble.lastError.isNotEmpty() && ::store.isInitialized) {
            store.lastServiceError = "Bolha não abriu: ${bubble.lastError}"
        }
    }

    /** Chamado pelo botão "Testar bolha" da tela inicial. */
    fun testBubble(): String {
        if (!::bubble.isInitialized) return "Serviço ainda não iniciou"
        showBubble()
        return if (bubble.isShowing()) "" else bubble.lastError.ifEmpty { "Não foi possível abrir a bolha" }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        store = LeadStore(this)
        bubble = BubbleOverlay(this, this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        safe("evento") { handleEvent(event) }
    }

    private fun handleEvent(event: AccessibilityEvent?) {
        if (event == null || !::bubble.isInitialized) return
        val pkg = event.packageName?.toString() ?: return

        if (pkg in TARGETS) {
            currentPkg = pkg
            showBubble()
            handler.removeCallbacks(scanRunnable)
            handler.postDelayed(scanRunnable, 600)
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            // Não esconde na hora: confere depois se o Instagram/TikTok ainda está na tela
            // (teclado, avisos do sistema e tela dividida não devem sumir com a bolha)
            handler.removeCallbacks(visibilityRunnable)
            handler.postDelayed(visibilityRunnable, 900)
        }
    }

    private fun targetVisible(): Boolean {
        val active = rootInActiveWindow?.packageName?.toString() ?: ""
        if (active in TARGETS) return true
        return try {
            windows.any { w ->
                w.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    (w.root?.packageName?.toString() ?: "") in TARGETS
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun updateBubbleVisibility() {
        if (targetVisible()) {
            showBubble()
        } else {
            handler.removeCallbacks(scanRunnable)
            bubble.hide()
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        handler.removeCallbacks(scanRunnable)
        if (::bubble.isInitialized) bubble.hide()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        if (::bubble.isInitialized) bubble.hide()
        super.onDestroy()
    }

    // ---------- Leitura da tela ----------

    private var lastWindows = 0
    private var lastDescs: MutableList<String> = mutableListOf()

    /** Lê TODAS as janelas do Instagram/TikTok (a aba de comentários pode ser uma janela separada). */
    private fun readScreen(): List<TextNode> {
        val out = mutableListOf<TextNode>()
        lastDescs = mutableListOf()
        var found = 0
        try {
            for (w in windows) {
                val r = w.root ?: continue
                if ((r.packageName?.toString() ?: "") in TARGETS) {
                    collect(r, out, 0)
                    found++
                }
            }
        } catch (e: Exception) {
            // segue para a janela ativa
        }
        if (found == 0) {
            val root = rootInActiveWindow
            if (root != null && (root.packageName?.toString() ?: "") in TARGETS) {
                collect(root, out, 0)
                found = 1
            }
        }
        lastWindows = found
        return sortByPosition(out.distinctBy { "${it.text}|${it.top}|${it.left}" })
    }

    /**
     * Ordena os textos como aparecem na tela (de cima para baixo, da esquerda para a direita).
     * A ordem interna das listas do Instagram nem sempre é a ordem visual.
     */
    private fun sortByPosition(nodes: List<TextNode>): List<TextNode> {
        if (nodes.isEmpty()) return nodes
        val tolerance = (10 * resources.displayMetrics.density).toInt()
        val byTop = nodes.sortedBy { it.top }
        val result = mutableListOf<TextNode>()
        var row = mutableListOf<TextNode>()
        var rowTop = byTop.first().top
        for (n in byTop) {
            if (n.top - rowTop > tolerance) {
                result.addAll(row.sortedBy { it.left })
                row = mutableListOf()
                rowTop = n.top
            }
            row.add(n)
        }
        result.addAll(row.sortedBy { it.left })
        return result
    }

    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<TextNode>, depth: Int) {
        if (node == null || depth > 80 || out.size > 1500) return
        val r = Rect()
        node.getBoundsInScreen(r)
        val screenH = resources.displayMetrics.heightPixels
        // Alguns apps marcam a aba de comentários como "não visível"; aceita também quem tem posição real na tela
        val onScreen = node.isVisibleToUser || (r.bottom > r.top && r.bottom > 0 && r.top < screenH)
        if (onScreen) {
            var txt = node.text?.toString()
            val desc = node.contentDescription?.toString()
            if (txt.isNullOrBlank() && node.childCount == 0) txt = desc
            // Descrição de um bloco inteiro (ex.: "jonas.campos88 Dubai 1w Reply")
            if (!desc.isNullOrBlank() && (node.childCount > 0 || !node.text.isNullOrBlank()) && lastDescs.size < 200) {
                lastDescs.add(desc.replace('\n', ' ').trim().take(300))
            }
            if (!txt.isNullOrBlank()) {
                out.add(TextNode(txt.replace('\n', ' ').trim(), node.viewIdResourceName ?: "", r.top, r.left))
            }
        }
        for (i in 0 until node.childCount) {
            collect(node.getChild(i), out, depth + 1)
        }
    }

    private fun scanScreen() {
        val nodes = try { readScreen() } catch (e: Exception) { emptyList() }
        if (nodes.isEmpty()) return
        val triggers = store.triggerSet()
        val parsed = (CommentParser.parse(nodes, triggers) + CommentParser.parseDescriptions(lastDescs, triggers))
            .distinctBy { Lead.normalizeUser(it.user) + "|" + it.text.trim().lowercase() }
        // Respostas do autor do post (o concorrente) não são leads.
        // Textos sem nome de usuário (localização, legenda) também não: não dá para contatar.
        val authors = parsed.filter { it.isAuthor }.map { Lead.normalizeUser(it.user) }.toSet()
        val comments = parsed.filter { !it.isAuthor && it.user != "?" && Lead.normalizeUser(it.user) !in authors }

        // Mesmo comentário curto escrito por 2+ pessoas = palavra-gatilho do post (ex.: "Dubai")
        val shortKeyUsers = comments
            .filter { val k = IntentClassifier.normalize(it.text).trim(); k.isNotEmpty() && k.split(" ").size <= 3 }
            .groupBy { IntentClassifier.normalize(it.text).trim() }
            .mapValues { e -> e.value.map { it.user }.distinct().size }

        screenLeads = comments.map { c ->
            val key = IntentClassifier.normalize(c.text).trim()
            val repeated = (shortKeyUsers[key] ?: 0) >= 2
            val local = IntentClassifier.classify(c.text, triggers, repeated)
            val ai = aiCache[aiKey(c)]
            val result = if (ai != null && ai > local.score) IntentClassifier.Result(ai, IntentClassifier.levelFor(ai)) else local
            c to result
        }
        val hot = screenLeads.count { it.second.level == "QUENTE" }
        val warm = screenLeads.count { it.second.level == "MORNO" }
        val preview = screenLeads
            .sortedByDescending { it.second.score }
            .take(6)
            .map { (c, r) -> "${r.score}% ${r.level} · @${c.user}: ${c.text.take(38)}" }
        bubble.update(hot, warm, comments.size, preview)
        store.addCommentsRead(comments.map { (it.user + "|" + it.text).hashCode() })
        store.lastDiagnostic = buildDiagnostic(nodes)

        // Salva sozinho os leads QUENTES (sem precisar tocar na bolha)
        if (store.autoSave) {
            // Salva QUENTES e MORNOS (35% ou mais)
            val newIds = saveLeads(screenLeads.filter { it.second.score >= 35 })
            if (newIds.isNotEmpty()) {
                toast("+${newIds.size} lead(s) salvo(s)")
                AiClassifier.enrichAsync(this, newIds)
            }
        }

        askAiForUnclear()
        autoCaptureProfile(nodes)
    }

    // ---------- IA para os comentários da tela ----------

    private val aiCache = HashMap<String, Int>()
    private val aiPending = HashSet<String>()

    private fun aiKey(c: ParsedComment): String = (Lead.normalizeUser(c.user) + "|" + c.text.trim().lowercase())

    private fun askAiForUnclear() {
        if (store.apiKey.isBlank()) return
        val items = screenLeads
            .filter { (c, r) -> r.level != "QUENTE" && c.text.length >= 3 }
            .map { (c, _) -> aiKey(c) to c.text }
            .filter { (k, _) -> k !in aiCache && k !in aiPending }
            .distinctBy { it.first }
            .take(25)
        if (items.isEmpty()) return
        items.forEach { aiPending.add(it.first) }
        AiClassifier.classifyBatchAsync(this, items) { results ->
            handler.post {
                items.forEach { aiPending.remove(it.first) }
                aiCache.putAll(results)
                if (results.values.any { it >= 35 }) scanScreen()
            }
        }
    }

    // ---------- Captura automática no perfil ----------

    private val capturedToday = HashSet<String>()

    private fun isProfileScreen(nodes: List<TextNode>): Boolean {
        val all = nodes.joinToString(" ") { IntentClassifier.normalize(it.text) }
        val hasFollowers = all.contains(" followers ") || all.contains(" seguidores ")
        val hasFollowing = all.contains(" following ") || all.contains(" seguindo ")
        return hasFollowers && hasFollowing
    }

    private fun profileUser(nodes: List<TextNode>): String {
        val screenH = resources.displayMetrics.heightPixels
        return nodes
            .filter { it.top < screenH * 0.25 }
            .map { it.text.trim().split(" ", "•", "·").first().trim() }
            .firstOrNull { CommentParser.isUsername(it, store.triggerSet()) }
            ?.removePrefix("@")
            ?: "?"
    }

    /** Ao abrir o perfil de um lead salvo, os contatos públicos da bio são guardados sozinhos. */
    private fun autoCaptureProfile(nodes: List<TextNode>) {
        if (!isProfileScreen(nodes)) return
        val user = profileUser(nodes)
        val key = Lead.normalizeUser(user)
        if (key == "?" || key in capturedToday) return
        val isLead = store.all().any { Lead.normalizeUser(it.user) == key }
        if (!isLead) return
        capturedToday.add(key)
        val count = store.incrementProfilesToday()
        val limit = store.dailyLimit
        val c = ContactExtractor.extract(nodes.map { it.text })
        if (c.isEmpty()) {
            toast("@$user: sem contato público na bio  ($count/$limit hoje)")
            return
        }
        store.attachContacts(user, c, sourceName(currentPkg))
        val parts = listOf(c.phone, c.email, c.link).filter { it.isNotEmpty() }
        var msg = "Contato salvo · @$user: ${parts.joinToString(" · ")}  ($count/$limit hoje)"
        if (count >= limit) msg += "\nLimite do dia atingido: faça uma pausa."
        toast(msg)
    }

    private fun saveLeads(list: List<Pair<ParsedComment, IntentClassifier.Result>>): List<String> {
        val newIds = mutableListOf<String>()
        for ((c, r) in list) {
            val lang = IntentClassifier.detectLang(c.text)
            val lead = Lead(
                id = Lead.makeId(c.user, c.text),
                user = c.user,
                comment = c.text,
                score = r.score,
                level = r.level,
                lang = lang,
                source = sourceName(currentPkg),
                opener = Openers.default(lang)
            )
            if (store.upsert(lead)) newIds.add(lead.id)
        }
        return newIds
    }

    private fun buildDiagnostic(nodes: List<TextNode>): String {
        val sb = StringBuilder()
        sb.append("Lead Scanner v").append(AppInfo.VERSION).append(" | ")
        sb.append("App: ").append(sourceName(currentPkg)).append(" (").append(currentPkg).append(")\n")
        sb.append("Janelas lidas: ").append(lastWindows).append(" | textos: ").append(nodes.size).append("\n")
        sb.append("--- textos lidos (viewId | texto) ---\n")
        nodes.take(250).forEach { n ->
            sb.append(n.viewId.substringAfter(":id/", n.viewId)).append(" | ").append(n.text.take(160)).append("\n")
        }
        sb.append("--- descrições de blocos ---\n")
        lastDescs.take(80).forEach { sb.append(it.take(160)).append("\n") }
        sb.append("--- comentários classificados ---\n")
        screenLeads.forEach { (c, r) ->
            sb.append(r.score).append("% ").append(r.level).append(" @").append(c.user).append(": ").append(c.text.take(160)).append("\n")
        }
        return sb.toString()
    }

    // ---------- Ações da bolha ----------

    override fun onSaveScreen() {
        safe("onSaveScreen") { onSaveScreenImpl() }
    }

    private fun onSaveScreenImpl() {
        val toSave = screenLeads.filter { it.second.level != "FRIO" }
        if (toSave.isEmpty()) {
            toast("Nenhum lead quente ou morno nesta tela")
            return
        }
        val newIds = saveLeads(toSave)
        toast("${newIds.size} novo(s) lead(s) salvo(s) · ${toSave.size - newIds.size} já estavam salvos")
        AiClassifier.enrichAsync(this, newIds)
    }

    override fun onCaptureProfile() {
        safe("onCaptureProfile") { onCaptureProfileImpl() }
    }

    private fun onCaptureProfileImpl() {
        val nodes = try { readScreen() } catch (e: Exception) { emptyList() }
        if (nodes.isEmpty()) {
            toast("Não consegui ler a tela. Abra o perfil e tente de novo.")
            return
        }
        val user = profileUser(nodes)
        capturedToday.add(Lead.normalizeUser(user))
        val count = store.incrementProfilesToday()
        val limit = store.dailyLimit
        val c = ContactExtractor.extract(nodes.map { it.text })
        if (c.isEmpty()) {
            toast("Nenhum contato público em @$user  ($count/$limit hoje)")
            return
        }
        val lead = store.attachContacts(user, c, sourceName(currentPkg))
        val parts = listOf(c.phone, c.email, c.link).filter { it.isNotEmpty() }
        var msg = "${lead.displayUser()}: ${parts.joinToString(" · ")}  ($count/$limit hoje)"
        if (count >= limit) msg += "\nLimite do dia atingido: faça uma pausa."
        toast(msg)
    }

    override fun onOpenApp() {
        safe("onOpenApp") { onOpenAppImpl() }
    }

    private fun onOpenAppImpl() {
        bubble.hide()
        val i = Intent(this, LeadsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
    }

    private fun toast(msg: String) {
        handler.post { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
    }
}
