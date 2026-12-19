package com.yourkeys.leadscanner

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class LeadsActivity : Activity() {

    private lateinit var store: LeadStore
    private lateinit var listBox: LinearLayout
    private lateinit var countText: TextView
    private var filter = "all"
    private val filterButtons = linkedMapOf<String, TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = LeadStore(this)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun buildUi(): ScrollView {
        val root = Ui.vertical(this, 14).apply {
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }

        val header = Ui.horizontal(this, 12)
        val back = TextView(this).apply {
            text = "‹"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(Ui.TEXT)
            background = Ui.rounded(this@LeadsActivity, Ui.CARD, 22, Ui.BORDER)
            contentDescription = "Voltar"
            isClickable = true
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        val titles = Ui.vertical(this, 2)
        titles.addView(Ui.text(this, "Leads salvos", 24f, Ui.TEXT, true))
        countText = Ui.text(this, "", 12f, Ui.MUTED)
        titles.addView(countText)
        header.addView(titles, Ui.weight())
        root.addView(header)

        val chips = Ui.horizontal(this, 8)
        val defs = listOf("all" to "Todos", "hot" to "Quentes", "warm" to "Mornos", "contact" to "Com contato")
        for ((key, label) in defs) {
            val chip = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                minHeight = dp(40)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                isClickable = true
                setOnClickListener {
                    filter = key
                    render()
                }
            }
            filterButtons[key] = chip
            chips.addView(chip)
        }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        })

        listBox = Ui.vertical(this, 10)
        root.addView(listBox, Ui.matchWidth())
        root.addView(Ui.button(this, "Limpar todos os leads") { confirmClearAll() }, Ui.matchWidth())

        return ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            addView(root)
        }
    }

    private fun render() {
        for ((key, chip) in filterButtons) {
            val on = key == filter
            chip.setTextColor(if (on) Ui.DARK else Ui.TEXT)
            chip.background = Ui.rounded(this, if (on) Ui.GOLD else Ui.CARD, 999, if (on) Ui.GOLD else Ui.BORDER)
        }

        val all = store.all()
        val shown = all.filter {
            when (filter) {
                "hot" -> it.level == "QUENTE"
                "warm" -> it.level == "MORNO"
                "contact" -> it.hasContact()
                else -> true
            }
        }.sortedByDescending { it.score }

        countText.text = "${shown.size} de ${all.size} leads"
        listBox.removeAllViews()
        if (shown.isEmpty()) {
            listBox.addView(
                Ui.text(
                    this,
                    "Nenhum lead aqui ainda. Abra os comentários de um post, toque na bolha e escolha \"Salvar leads desta tela\".",
                    14f, Ui.MUTED
                )
            )
            return
        }
        for (lead in shown) listBox.addView(leadCard(lead), Ui.matchWidth())
    }

    private fun leadCard(l: Lead): LinearLayout {
        val card = Ui.card(this, 8)
        val top = Ui.horizontal(this, 8)
        top.addView(Ui.text(this, l.displayUser(), 15f, Ui.TEXT, true), Ui.weight())
        val (bg, fg) = Ui.levelColors(l.level)
        val badgeText = if (l.level == "PERFIL") "PERFIL" else "${l.level} · ${l.score}%"
        top.addView(Ui.badge(this, badgeText, bg, fg))
        card.addView(top)

        card.addView(Ui.text(this, "“${l.comment}”", 14f, 0xFFC9CDD4.toInt()))

        val meta = listOf(
            if (l.lang.isNotEmpty()) "Idioma: ${l.lang}" else "",
            l.source
        ).filter { it.isNotEmpty() }.joinToString(" · ")
        if (meta.isNotEmpty()) card.addView(Ui.text(this, meta, 12f, Ui.MUTED))

        val contacts = mutableListOf<String>()
        if (l.phone.isNotEmpty()) contacts.add("Tel: ${l.phone}")
        if (l.email.isNotEmpty()) contacts.add("E-mail: ${l.email}")
        if (l.link.isNotEmpty()) contacts.add("Link: ${l.link}")
        if (contacts.isNotEmpty()) {
            card.addView(Ui.text(this, contacts.joinToString("\n"), 13f, Ui.GOLD))
        } else {
            card.addView(Ui.text(this, "Sem contato ainda: abra o perfil e use \"Capturar contato do perfil\".", 12f, Ui.MUTED))
        }

        if (l.opener.isNotEmpty()) {
            card.addView(Ui.text(this, "Abertura: ${l.opener}", 12f, 0xFFC9CDD4.toInt()))
        }

        card.isClickable = true
        card.setOnClickListener { actions(l) }
        return card
    }

    private fun actions(l: Lead) {
        val options = arrayOf(
            "Ligar",
            "WhatsApp com a abertura",
            "Abrir perfil",
            "Copiar abertura",
            "Excluir lead"
        )
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("${l.displayUser()} · ${l.level} ${l.score}%")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> call(l)
                    1 -> whatsapp(l)
                    2 -> openProfile(l)
                    3 -> copy(l.opener)
                    4 -> confirmDelete(l)
                }
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun call(l: Lead) {
        if (l.phone.isEmpty()) return toast("Esse lead ainda não tem telefone")
        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + l.phone)))
    }

    private fun whatsapp(l: Lead) {
        val digits = l.phone.filter { it.isDigit() }
        if (digits.isEmpty()) return toast("Esse lead ainda não tem telefone")
        val uri = Uri.parse("https://wa.me/$digits?text=" + Uri.encode(l.opener))
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: Exception) {
            toast("Não consegui abrir o WhatsApp")
        }
    }

    private fun openProfile(l: Lead) {
        if (l.user == "?") return toast("Usuário não identificado")
        val url = when (l.source) {
            "TikTok" -> "https://www.tiktok.com/@${l.user}"
            "Facebook" -> "https://www.facebook.com/${l.user}"
            "YouTube" -> "https://www.youtube.com/@${l.user}"
            else -> "https://www.instagram.com/${l.user}/"
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            toast("Não consegui abrir o perfil")
        }
    }

    private fun copy(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("abertura", text))
        toast("Abertura copiada")
    }

    private fun confirmDelete(l: Lead) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Excluir ${l.displayUser()}?")
            .setPositiveButton("Excluir") { _, _ ->
                store.delete(l.id)
                render()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmClearAll() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Apagar todos os leads salvos?")
            .setPositiveButton("Apagar tudo") { _, _ ->
                store.clearAll()
                render()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
