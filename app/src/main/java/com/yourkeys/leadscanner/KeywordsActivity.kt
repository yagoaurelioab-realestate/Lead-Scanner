package com.yourkeys.leadscanner

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Palavras-chave: digite a palavra e uma vírgula, e ela vira um quadradinho.
 * Qualquer comentário com uma dessas palavras vira lead QUENTE, mesmo que só uma pessoa a escreva.
 */
class KeywordsActivity : Activity() {

    private lateinit var store: LeadStore
    private lateinit var chips: FlowLayout
    private lateinit var suggestionBox: FlowLayout
    private lateinit var countText: TextView
    private lateinit var input: EditText

    // Incorporadoras e termos comuns de Dubai, para adicionar com um toque
    private val suggestions = listOf(
        "Sobha", "Emaar", "Damac", "Nakheel", "Meraas", "Binghatti", "Danube", "Ellington",
        "Azizi", "Omniyat", "Meydan", "Off-plan", "Golden Visa", "Emirados", "Eu quero", "Info"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = LeadStore(this)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        setContentView(buildUi())
        render()
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun buildUi(): ScrollView {
        val root = Ui.vertical(this, 16).apply { setPadding(dp(16), dp(24), dp(16), dp(32)) }

        val header = Ui.horizontal(this, 12)
        val back = TextView(this).apply {
            text = "‹"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(Ui.TEXT)
            background = Ui.rounded(this@KeywordsActivity, Ui.CARD, 22, Ui.BORDER)
            contentDescription = "Voltar"
            isClickable = true
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        val titles = Ui.vertical(this, 2)
        titles.addView(Ui.text(this, "Palavras-chave", 24f, Ui.TEXT, true))
        countText = Ui.text(this, "", 12f, Ui.MUTED)
        titles.addView(countText)
        header.addView(titles, Ui.weight())
        root.addView(header)

        val addCard = Ui.card(this, 10)
        addCard.addView(
            Ui.text(
                this,
                "Digite a palavra e coloque uma vírgula. Comentários com qualquer uma dessas palavras viram leads QUENTES, mesmo que só uma pessoa comente.",
                13f, Ui.MUTED
            )
        )
        input = EditText(this).apply {
            hint = "Ex.: Sobha, Emaar, eu quero"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
            textSize = 16f
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.MUTED)
            background = Ui.rounded(this@KeywordsActivity, Ui.BG, 12, Ui.BORDER)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minHeight = dp(52)
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val t = s?.toString() ?: return
                val cut = t.lastIndexOf(',')
                if (cut >= 0) {
                    addFrom(t.substring(0, cut))
                    val rest = t.substring(cut + 1).trimStart()
                    input.setText(rest)
                    input.setSelection(rest.length)
                }
            }
        })
        input.setOnEditorActionListener { _, _, _ ->
            addFrom(input.text.toString())
            input.setText("")
            true
        }
        addCard.addView(input, Ui.matchWidth())
        addCard.addView(Ui.button(this, "Adicionar", primary = true) {
            addFrom(input.text.toString())
            input.setText("")
        }, Ui.matchWidth())
        root.addView(addCard)

        root.addView(Ui.text(this, "Suas palavras (toque para remover)", 13f, Ui.MUTED, true))
        chips = FlowLayout(this, dp(8), dp(8))
        root.addView(chips, Ui.matchWidth())

        root.addView(Ui.text(this, "Sugestões (toque para adicionar)", 13f, Ui.MUTED, true))
        suggestionBox = FlowLayout(this, dp(8), dp(8))
        root.addView(suggestionBox, Ui.matchWidth())

        root.addView(Ui.button(this, "Restaurar palavras padrão") { confirmRestore() }, Ui.matchWidth())

        return ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(root)
        }
    }

    private fun key(w: String): String = IntentClassifier.normalize(w).trim()

    private fun words(): MutableList<String> =
        store.triggers.split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { key(it) }
            .toMutableList()

    private fun save(list: List<String>) {
        store.triggers = list.joinToString(", ")
    }

    private fun addFrom(text: String) {
        val list = words()
        val keys = list.map { key(it) }.toMutableSet()
        var added = 0
        text.split(',', ';', '\n').map { it.trim() }.filter { it.length >= 2 }.forEach { w ->
            val k = key(w)
            if (k.isNotEmpty() && k !in keys) {
                list.add(w)
                keys.add(k)
                added++
            }
        }
        if (added > 0) {
            save(list)
            render()
        }
    }

    private fun remove(word: String) {
        val k = key(word)
        save(words().filter { key(it) != k })
        render()
    }

    private fun chip(label: String, active: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        if (active) {
            setTextColor(0xFFE8C98A.toInt())
            background = Ui.rounded(this@KeywordsActivity, 0xFF2A2416.toInt(), 12, Ui.GOLD)
        } else {
            setTextColor(Ui.TEXT)
            background = Ui.rounded(this@KeywordsActivity, Ui.CARD, 12, Ui.BORDER)
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun render() {
        val list = words()
        countText.text = "${list.size} palavras-chave ativas"
        chips.removeAllViews()
        if (list.isEmpty()) {
            chips.addView(Ui.text(this, "Nenhuma palavra ainda.", 13f, Ui.MUTED))
        }
        for (w in list) {
            chips.addView(chip("$w  ✕", true) { remove(w) }.apply { contentDescription = "Remover $w" })
        }
        val keys = list.map { key(it) }.toSet()
        suggestionBox.removeAllViews()
        for (s in suggestions.filter { key(it) !in keys }) {
            suggestionBox.addView(chip("+ $s", false) { addFrom(s) }.apply { contentDescription = "Adicionar $s" })
        }
    }

    private fun confirmRestore() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Voltar para as palavras padrão?")
            .setPositiveButton("Restaurar") { _, _ ->
                store.triggers = LeadStore.DEFAULT_TRIGGERS
                render()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
