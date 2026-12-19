package com.yourkeys.leadscanner

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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
    private val scanRunnable = Runnable { scanScreen() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        store = LeadStore(this)
        bubble = BubbleOverlay(this, this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !::bubble.isInitialized) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        if (pkg in TARGETS) {
            currentPkg = pkg
            bubble.show()
            handler.removeCallbacks(scanRunnable)
            handler.postDelayed(scanRunnable, 700)
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            pkg != "com.android.systemui" &&
            !pkg.contains("inputmethod") &&
            !pkg.contains("keyboard")
        ) {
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

    private fun readScreen(): List<TextNode> {
        val out = mutableListOf<TextNode>()
        val root = rootInActiveWindow
        if (root != null && (root.packageName?.toString() ?: "") in TARGETS) {
            collect(root, out, 0)
        } else {
            for (w in windows) {
                val r = w.root ?: continue
                if ((r.packageName?.toString() ?: "") in TARGETS) collect(r, out, 0)
            }
        }
        return out
    }

    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<TextNode>, depth: Int) {
        if (node == null || depth > 60 || out.size > 800) return
        if (node.isVisibleToUser) {
            var txt = node.text?.toString()
            if (txt.isNullOrBlank() && node.childCount == 0) txt = node.contentDescription?.toString()
            if (!txt.isNullOrBlank()) {
                val r = Rect()
                node.getBoundsInScreen(r)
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
        val parsed = CommentParser.parse(nodes, triggers)
        // Respostas do autor do post (o concorrente) não são leads
        val authors = parsed.filter { it.isAuthor }.map { Lead.normalizeUser(it.user) }.toSet()
        val comments = parsed.filter { !it.isAuthor && Lead.normalizeUser(it.user) !in authors }

        // Mesmo comentário curto escrito por 2+ pessoas = palavra-gatilho do post (ex.: "Dubai")
        val shortKeyUsers = comments
            .filter { val k = IntentClassifier.normalize(it.text).trim(); k.isNotEmpty() && k.split(" ").size <= 3 }
            .groupBy { IntentClassifier.normalize(it.text).trim() }
            .mapValues { e -> e.value.map { it.user }.distinct().size }

        screenLeads = comments.map { c ->
            val key = IntentClassifier.normalize(c.text).trim()
            val repeated = (shortKeyUsers[key] ?: 0) >= 2
            c to IntentClassifier.classify(c.text, triggers, repeated)
        }
        val hot = screenLeads.count { it.second.level == "QUENTE" }
        val warm = screenLeads.count { it.second.level == "MORNO" }
        bubble.update(hot, warm)
        store.addCommentsRead(comments.map { (it.user + "|" + it.text).hashCode() })
        store.lastDiagnostic = buildDiagnostic(nodes)
    }

    private fun buildDiagnostic(nodes: List<TextNode>): String {
        val sb = StringBuilder()
        sb.append("Lead Scanner v1.1 | ")
        sb.append("App: ").append(sourceName(currentPkg)).append(" (").append(currentPkg).append(")\n")
        sb.append("--- textos lidos (viewId | texto) ---\n")
        nodes.take(250).forEach { n ->
            sb.append(n.viewId.substringAfter(":id/", n.viewId)).append(" | ").append(n.text.take(160)).append("\n")
        }
        sb.append("--- comentários classificados ---\n")
        screenLeads.forEach { (c, r) ->
            sb.append(r.level).append(" ").append(r.score).append(" @").append(c.user).append(": ").append(c.text.take(160)).append("\n")
        }
        return sb.toString()
    }

    // ---------- Ações da bolha ----------

    override fun onSaveScreen() {
        val toSave = screenLeads.filter { it.second.level != "FRIO" }
        if (toSave.isEmpty()) {
            toast("Nenhum lead quente ou morno nesta tela")
            return
        }
        val newIds = mutableListOf<String>()
        for ((c, r) in toSave) {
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
        toast("${newIds.size} novo(s) lead(s) salvo(s) · ${toSave.size - newIds.size} já estavam salvos")
        AiClassifier.enrichAsync(this, newIds)
    }

    override fun onCaptureProfile() {
        val nodes = try { readScreen() } catch (e: Exception) { emptyList() }
        if (nodes.isEmpty()) {
            toast("Não consegui ler a tela. Abra o perfil e tente de novo.")
            return
        }
        val screenH = resources.displayMetrics.heightPixels
        val user = nodes
            .filter { it.top < screenH * 0.25 }
            .map { it.text.trim() }
            .map { it.split(" ", "•", "·").first().trim() }
            .firstOrNull { CommentParser.isUsername(it, store.triggerSet()) }
            ?.removePrefix("@")
            ?: "?"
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
        bubble.hide()
        val i = Intent(this, LeadsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
    }

    private fun toast(msg: String) {
        handler.post { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
    }
}
