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
    private val scanRunnable = Runnable {
        scanScheduled = false
        lastScanAt = System.currentTimeMillis()
        safe("leitura") { scanScreen() }
    }
    private var scanScheduled = false
    private var lastScanAt = 0L

    /**
     * Agenda uma leitura no máximo a cada ~0,5 s, mesmo com o Instagram mandando eventos sem parar
     * (vídeo tocando atrás dos comentários). Antes, cada evento novo adiava a leitura e ela nunca acontecia.
     */
    private fun requestScan() {
        if (scanScheduled) return
        val elapsed = System.currentTimeMillis() - lastScanAt
        val wait = (500L - elapsed).coerceIn(150L, 500L)
        scanScheduled = true
        handler.postDelayed(scanRunnable, wait)
    }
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

    override fun onCopyDiagnostic() {
        safe("diagnostico") {
            scanScreen()
            val diag = store.lastDiagnostic
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("diagnostico", diag))
            toast("Diagnóstico desta tela copiado. Cole no chat do Claude.")
        }
    }

    override fun onOpenKeywords() {
        safe("palavras") {
            bubble.hide()
            startActivity(Intent(this, KeywordsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                val src = event.source
                if (src != null) {
                    lastScrollSource = src
                    lastScrollInfo = "${src.className ?: ""} | ${src.viewIdResourceName ?: ""} | filhos=${src.childCount}"
                }
            }
            showBubble()
            requestScan()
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
            scanScheduled = false
            bubble.hide()
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        handler.removeCallbacks(scanRunnable)
        scanScheduled = false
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
    private var lastWindowInfo: MutableList<String> = mutableListOf()

    // A lista que o usuário está rolando (ex.: a lista de comentários), vinda do próprio evento de rolagem
    private var lastScrollSource: AccessibilityNodeInfo? = null
    private var lastScrollInfo = ""
    private var lastMode = ""
    private var lastListNodes: List<TextNode> = emptyList()

    private fun allWindows(): List<AccessibilityWindowInfo> {
        val list = mutableListOf<AccessibilityWindowInfo>()
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val all = windowsOnAllDisplays
                for (i in 0 until all.size()) list.addAll(all.valueAt(i))
            }
        } catch (e: Exception) {
            // usa a lista simples abaixo
        }
        if (list.isEmpty()) {
            try { list.addAll(windows) } catch (e: Exception) { }
        }
        return list
    }

    /** Lê TODAS as janelas do Instagram/TikTok (a aba de comentários pode ser uma janela separada). */
    private fun readScreen(): List<TextNode> {
        val out = mutableListOf<TextNode>()
        lastDescs = mutableListOf()
        lastWindowInfo = mutableListOf()
        var found = 0
        for (w in allWindows()) {
            val r = w.root
            val pkg = r?.packageName?.toString() ?: ""
            val before = out.size
            if (r != null && pkg in TARGETS) {
                collect(r, out, lastDescs, 0)
                found++
            }
            if (lastWindowInfo.size < 12) {
                lastWindowInfo.add("tipo=${w.type} camada=${w.layer} ativa=${w.isActive} app=$pkg título=${w.title ?: ""} textos=${out.size - before}")
            }
        }
        if (found == 0) {
            val root = rootInActiveWindow
            if (root != null && (root.packageName?.toString() ?: "") in TARGETS) {
                collect(root, out, lastDescs, 0)
                found = 1
            }
        }
        lastWindows = found
        return sortByPosition(out.distinctBy { "${it.text}|${it.top}|${it.left}" })
    }

    /** Lê só a lista que está sendo rolada (fonte do último evento de rolagem). */
    private fun readScrollList(descs: MutableList<String>): List<TextNode> {
        val src = lastScrollSource ?: return emptyList()
        val alive = try { src.refresh() } catch (e: Exception) { false }
        if (!alive) {
            lastScrollSource = null
            return emptyList()
        }
        val out = mutableListOf<TextNode>()
        collect(src, out, descs, 0)
        return sortByPosition(out.distinctBy { "${it.text}|${it.top}|${it.left}" })
    }

    private fun hasCommentMarkers(nodes: List<TextNode>, descs: List<String>): Boolean {
        val markers = setOf("reply", "responder", "see translation", "ver traducao", "view replies", "ver respostas")
        if (nodes.any { IntentClassifier.normalize(it.text).trim() in markers }) return true
        return descs.any { d -> val n = IntentClassifier.normalize(d); n.contains(" reply ") || n.contains(" responder ") }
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

    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<TextNode>, descs: MutableList<String>, depth: Int) {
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
            if (!desc.isNullOrBlank() && (node.childCount > 0 || !node.text.isNullOrBlank()) && descs.size < 200) {
                descs.add(desc.replace('\n', ' ').trim().take(300))
            }
            if (!txt.isNullOrBlank()) {
                out.add(TextNode(txt.replace('\n', ' ').trim(), node.viewIdResourceName ?: "", r.top, r.left))
            }
        }
        for (i in 0 until node.childCount) {
            collect(node.getChild(i), out, descs, depth + 1)
        }
    }

    private fun scanScreen() {
        val nodes = try { readScreen() } catch (e: Exception) { emptyList() }
        val listDescs = mutableListOf<String>()
        val listNodes = try { readScrollList(listDescs) } catch (e: Exception) { emptyList() }
        lastListNodes = listNodes
        if (nodes.isEmpty() && listNodes.isEmpty()) return
        val triggers = store.triggerSet()
        if (isProfileScreen(nodes)) {
            // Tela de perfil: não há comentários; só captura o contato (se for um lead salvo)
            screenLeads = emptyList()
            bubble.update(0, 0, 0, listOf("Tela de perfil: contatos da bio são salvos se for um lead."))
            store.lastDiagnostic = buildDiagnostic(nodes)
            autoCaptureProfile(nodes)
            return
        }
        // Só analisa comentários de verdade: prioriza a lista rolada; senão, a tela inteira
        // desde que ela tenha marcas de comentário ("Reply", "Responder"). Feed, notas e legendas ficam de fora.
        val parseNodes: List<TextNode>
        val parseDescs: List<String>
        when {
            listNodes.isNotEmpty() && hasCommentMarkers(listNodes, listDescs) -> {
                parseNodes = listNodes; parseDescs = listDescs; lastMode = "lista de comentários"
            }
            hasCommentMarkers(nodes, lastDescs) -> {
                parseNodes = nodes; parseDescs = lastDescs; lastMode = "tela inteira"
            }
            else -> {
                parseNodes = emptyList(); parseDescs = emptyList(); lastMode = "nenhuma lista de comentários na tela"
            }
        }
        val parsed = (CommentParser.parse(parseNodes, triggers) + CommentParser.parseDescriptions(parseDescs, triggers))
            .distinctBy { Lead.normalizeUser(it.user) + "|" + it.text.trim().lowercase() }
        // Respostas do autor do post (o concorrente) não são leads.
        // Textos sem nome de usuário (localização, legenda) também não: não dá para contatar.
        val owner = nodes.firstOrNull { it.viewId.endsWith("row_feed_photo_profile_name") }?.text?.trim()
        val authors = (parsed.filter { it.isAuthor }.map { Lead.normalizeUser(it.user) } +
            listOfNotNull(owner?.let { Lead.normalizeUser(it) })).toSet()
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
        val preview = if (screenLeads.isEmpty()) listOf("Nenhum comentário lido ($lastMode). Role a lista de comentários.") else screenLeads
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
        if (nodes.any { it.viewId.contains("profile_header_") }) return true
        val all = nodes.joinToString(" ") { IntentClassifier.normalize(it.text) }
        val hasFollowers = all.contains(" followers ") || all.contains(" seguidores ")
        val hasFollowing = all.contains(" following ") || all.contains(" seguindo ")
        return hasFollowers && hasFollowing
    }

    private fun profileUser(nodes: List<TextNode>): String {
        // No Instagram, o @ do perfil fica na barra do topo (action_bar_title)
        nodes.firstOrNull { it.viewId.endsWith("action_bar_title") }?.text?.trim()?.removePrefix("@")?.let { t ->
            if (Regex("^[A-Za-z0-9._]{2,30}$").matches(t)) return t
        }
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
        sb.append("Modo: ").append(lastMode).append("\n")
        sb.append("Lista rolada: ").append(lastScrollInfo.ifEmpty { "(nenhuma rolagem ainda)" })
            .append(" | textos=").append(lastListNodes.size).append("\n")
        sb.append("--- janelas ---\n")
        lastWindowInfo.forEach { sb.append(it).append("\n") }
        sb.append("--- textos da lista rolada ---\n")
        lastListNodes.take(120).forEach { n ->
            sb.append(n.viewId.substringAfter(":id/", n.viewId)).append(" | ").append(n.text.take(120)).append("\n")
        }
        sb.append("--- textos da tela (viewId | texto) ---\n")
        nodes.take(150).forEach { n ->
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
