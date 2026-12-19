package com.yourkeys.leadscanner

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        private const val REQ_EXPORT = 41
    }

    private lateinit var store: LeadStore
    private lateinit var statusBadge: TextView
    private lateinit var statusButton: TextView
    private lateinit var statRead: TextView
    private lateinit var statHot: TextView
    private lateinit var statContact: TextView
    private lateinit var batchText: TextView
    private lateinit var batchBar: ProgressBar
    private lateinit var aiStatus: TextView
    private lateinit var keyInput: EditText
    private lateinit var limitInput: EditText
    private lateinit var triggerInput: EditText
    private lateinit var autoSaveButton: TextView
    private lateinit var serviceInfo: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = LeadStore(this)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun buildUi(): ScrollView {
        val root = Ui.vertical(this, 16).apply {
            setPadding(dp(20), dp(28), dp(20), dp(32))
        }

        // Cabeçalho
        val header = Ui.vertical(this, 2)
        header.addView(Ui.text(this, "YOUR KEYS OF DUBAI", 12f, Ui.MUTED).apply { letterSpacing = 0.08f })
        header.addView(Ui.text(this, "Lead Scanner", 28f, Ui.TEXT, true))
        header.addView(Ui.text(this, "Versão ${AppInfo.VERSION}", 12f, Ui.GOLD))
        root.addView(header)

        // Permissão de leitura de tela
        val perm = Ui.card(this, 12)
        val permRow = Ui.horizontal(this, 12)
        val permTexts = Ui.vertical(this, 2)
        permTexts.addView(Ui.text(this, "Leitura de tela", 15f, Ui.TEXT, true))
        permTexts.addView(Ui.text(this, "Serviço de Acessibilidade", 12f, Ui.MUTED))
        permRow.addView(permTexts, Ui.weight())
        statusBadge = Ui.badge(this, "Inativo", Ui.GRAY, Ui.TEXT)
        permRow.addView(statusBadge)
        perm.addView(permRow)
        statusButton = Ui.button(this, "Ativar leitura de tela", primary = true) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        perm.addView(statusButton, Ui.matchWidth())
        perm.addView(Ui.button(this, "Testar bolha") { testBubble() }, Ui.matchWidth())
        serviceInfo = Ui.text(this, "", 12f, Ui.HOT)
        perm.addView(serviceInfo)
        perm.addView(
            Ui.text(
                this,
                "Se o Android bloquear a ativação: Configurações > Apps > Lead Scanner > menu ⋮ > " +
                    "\"Permitir configurações restritas\". Depois volte e ative.",
                12f, Ui.MUTED
            )
        )
        root.addView(perm)

        // Números do dia
        val stats = Ui.horizontal(this, 10)
        statRead = statNumber(Ui.TEXT)
        statHot = statNumber(Ui.HOT)
        statContact = statNumber(Ui.GOLD)
        stats.addView(statCard(statRead, "comentários lidos hoje"), Ui.weight())
        stats.addView(statCard(statHot, "leads quentes salvos"), Ui.weight())
        stats.addView(statCard(statContact, "leads com contato"), Ui.weight())
        root.addView(stats)

        // Lote do dia
        val batch = Ui.card(this, 8)
        val batchRow = Ui.horizontal(this)
        batchRow.addView(Ui.text(this, "Perfis capturados hoje", 13f, Ui.MUTED), Ui.weight())
        batchText = Ui.text(this, "0 / 40", 13f, Ui.TEXT, true)
        batchRow.addView(batchText)
        batch.addView(batchRow)
        batchBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 40
            progressTintList = ColorStateList.valueOf(Ui.GOLD)
            progressBackgroundTintList = ColorStateList.valueOf(Ui.BORDER)
        }
        batch.addView(batchBar, Ui.matchWidth())
        batch.addView(Ui.text(this, "Ritmo humano: faça pausas entre os lotes.", 12f, Ui.MUTED))
        root.addView(batch)

        // Ações
        root.addView(Ui.button(this, "Ver leads salvos", primary = true) {
            startActivity(Intent(this, LeadsActivity::class.java))
        }, Ui.matchWidth())
        root.addView(Ui.button(this, "Exportar planilha (CSV)") { exportCsv() }, Ui.matchWidth())
        root.addView(Ui.button(this, "Enviar diagnóstico da última tela") { shareDiagnostic() }, Ui.matchWidth())

        // Como usar
        val how = Ui.card(this, 6)
        how.addView(Ui.text(this, "Como usar", 15f, Ui.TEXT, true))
        how.addView(
            Ui.text(
                this,
                "1. Ative a leitura de tela acima.\n" +
                    "2. Abra no Instagram ou TikTok o post de um concorrente ou incorporadora.\n" +
                    "3. Abra os comentários e role devagar. A bolha mostra quantos leads quentes estão na tela.\n" +
                    "4. Os leads QUENTES são salvos sozinhos (ou toque na bolha > \"Salvar leads desta tela\").\n" +
                    "5. Em \"Ver leads salvos\", toque no lead > \"Abrir perfil\": o contato público da bio é salvo sozinho.\n" +
                    "6. Em \"Ver leads salvos\", ligue, chame no WhatsApp ou exporte a planilha.",
                13f, Ui.MUTED
            ).apply { setLineSpacing(0f, 1.25f) }
        )
        root.addView(how)

        // IA e ajustes
        val ai = Ui.card(this, 10)
        ai.addView(Ui.text(this, "IA e ajustes", 15f, Ui.TEXT, true))
        ai.addView(
            Ui.text(
                this,
                "Opcional: com uma chave da API do Claude, a IA também avalia os comentários que a regra local não entendeu (ex.: frases de interesse diferentes) e escreve uma mensagem de abertura para cada lead. Sem chave, o app usa só a classificação local.",
                12f, Ui.MUTED
            )
        )
        keyInput = input("Chave da API (sk-ant-...)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        ai.addView(keyInput, Ui.matchWidth())
        ai.addView(Ui.text(this, "Palavras-gatilho dos posts (separadas por vírgula). Comentários curtos com elas viram leads QUENTES.", 12f, Ui.MUTED))
        triggerInput = input(LeadStore.DEFAULT_TRIGGERS, InputType.TYPE_CLASS_TEXT)
        ai.addView(triggerInput, Ui.matchWidth())
        val limitRow = Ui.horizontal(this, 10)
        limitRow.addView(Ui.text(this, "Limite de perfis por dia", 13f, Ui.MUTED), Ui.weight())
        limitInput = input("40", InputType.TYPE_CLASS_NUMBER).apply { gravity = Gravity.CENTER }
        limitRow.addView(limitInput, LinearLayout.LayoutParams(dp(90), LinearLayout.LayoutParams.WRAP_CONTENT))
        ai.addView(limitRow, Ui.matchWidth())
        autoSaveButton = Ui.button(this, "") {
            store.autoSave = !store.autoSave
            refresh()
        }
        ai.addView(autoSaveButton, Ui.matchWidth())
        ai.addView(Ui.button(this, "Salvar ajustes") { saveSettings() }, Ui.matchWidth())
        aiStatus = Ui.text(this, "", 12f, Ui.MUTED)
        ai.addView(aiStatus)
        root.addView(ai)

        return ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(root)
        }
    }

    private fun statNumber(color: Int): TextView =
        Ui.text(this, "0", 24f, color, true).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }

    private fun statCard(number: TextView, label: String): LinearLayout {
        val c = Ui.card(this, 4)
        c.setPadding(dp(12), dp(14), dp(12), dp(14))
        c.addView(number)
        c.addView(Ui.text(this, label, 11f, Ui.MUTED))
        return c
    }

    private fun input(hint: String, type: Int): EditText = EditText(this).apply {
        this.hint = hint
        inputType = type
        textSize = 14f
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.MUTED)
        background = Ui.rounded(this@MainActivity, Ui.BG, 12, Ui.BORDER)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        minHeight = dp(48)
    }

    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val full = "$packageName/${LeadScannerService::class.java.name}"
        val short = "$packageName/.LeadScannerService"
        return enabled.split(':').any { it.equals(full, true) || it.equals(short, true) }
    }

    private fun refresh() {
        val enabled = isServiceEnabled()
        val running = LeadScannerService.instance != null
        when {
            enabled && running -> {
                statusBadge.text = "Ativo"
                statusBadge.setTextColor(Ui.DARK)
                statusBadge.background = Ui.rounded(this, Ui.GREEN, 999)
            }
            enabled -> {
                statusBadge.text = "Ligado, mas parado"
                statusBadge.setTextColor(Ui.DARK)
                statusBadge.background = Ui.rounded(this, Ui.HOT, 999)
            }
            else -> {
                statusBadge.text = "Inativo"
                statusBadge.setTextColor(Ui.TEXT)
                statusBadge.background = Ui.rounded(this, Ui.GRAY, 999)
            }
        }
        statusButton.text = if (enabled) "Abrir ajustes de acessibilidade" else "Ativar leitura de tela"
        val notes = mutableListOf<String>()
        if (enabled && !running) notes.add("O Android ligou o serviço mas não o iniciou. Desligue e ligue de novo o Lead Scanner em Acessibilidade e confira Autostart e bateria sem restrições.")
        if (store.lastServiceError.isNotEmpty()) notes.add("Último erro: ${store.lastServiceError}")
        serviceInfo.text = notes.joinToString("\n\n")

        val leads = store.all()
        statRead.text = store.commentsReadToday().toString()
        statHot.text = leads.count { it.level == "QUENTE" }.toString()
        statContact.text = leads.count { it.hasContact() }.toString()

        val limit = store.dailyLimit
        val done = store.profilesToday()
        batchText.text = "$done / $limit"
        batchBar.max = limit
        batchBar.progress = done.coerceAtMost(limit)

        if (keyInput.text.isEmpty() && store.apiKey.isNotEmpty()) keyInput.setText(store.apiKey)
        limitInput.setText(limit.toString())
        if (triggerInput.text.isEmpty()) triggerInput.setText(store.triggers)

        autoSaveButton.text = if (store.autoSave) "Salvar leads quentes sozinho: LIGADO" else "Salvar leads quentes sozinho: DESLIGADO"

        val err = store.lastAiError
        aiStatus.text = when {
            store.apiKey.isEmpty() -> "Sem chave: usando a classificação local."
            err.isNotEmpty() -> "Último erro da IA: $err"
            else -> "IA ativa (modelo Claude Haiku)."
        }
    }

    private fun testBubble() {
        val svc = LeadScannerService.instance
        if (svc == null) {
            Toast.makeText(this, "O serviço de leitura não está rodando. Ative em Acessibilidade.", Toast.LENGTH_LONG).show()
            refresh()
            return
        }
        val err = svc.testBubble()
        if (err.isEmpty()) {
            Toast.makeText(this, "A bolha deve aparecer no lado direito da tela.", Toast.LENGTH_LONG).show()
        } else {
            store.lastServiceError = "Bolha não abriu: $err"
            Toast.makeText(this, "A bolha não abriu: $err", Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    private fun saveSettings() {
        store.apiKey = keyInput.text.toString()
        store.dailyLimit = limitInput.text.toString().toIntOrNull() ?: 40
        store.triggers = triggerInput.text.toString().ifBlank { LeadStore.DEFAULT_TRIGGERS }
        store.lastAiError = ""
        Toast.makeText(this, "Ajustes salvos", Toast.LENGTH_SHORT).show()
        refresh()
    }

    private fun shareDiagnostic() {
        val diag = store.lastDiagnostic
        if (diag.isEmpty()) {
            Toast.makeText(this, "Ainda não há leitura. Abra um post e role os comentários.", Toast.LENGTH_LONG).show()
            return
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("diagnostico", diag))
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, diag)
        }
        startActivity(Intent.createChooser(send, "Enviar diagnóstico"))
    }

    private fun exportCsv() {
        if (store.all().isEmpty()) {
            Toast.makeText(this, "Nenhum lead salvo ainda", Toast.LENGTH_SHORT).show()
            return
        }
        val name = "leads-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date()) + ".csv"
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/csv"
            putExtra(Intent.EXTRA_TITLE, name)
        }
        startActivityForResult(i, REQ_EXPORT)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_EXPORT || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.openOutputStream(uri)?.use {
                it.write(Csv.build(store.all()).toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, "Planilha salva", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Erro ao salvar: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
