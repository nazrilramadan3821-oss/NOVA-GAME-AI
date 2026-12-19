package com.novagame.ai.chat

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.novagame.ai.ai.AiAssistant
import com.novagame.ai.ai.LocalRuleAssistant
import com.novagame.ai.monitor.SystemMonitor
import com.novagame.ai.util.dp
import java.util.concurrent.Executors

/**
 * Chat singkat dengan asisten. Berupa jendela dialog terpisah karena panel overlay
 * tidak bisa menerima keyboard. Status: memuat, galat, dan coba lagi.
 */
class ChatActivity : Activity() {

    private companion object {
        const val REQUEST_SPEECH = 5001
        const val ACCENT = 0xFF00E5FF.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val GRAY = 0xFF9AA7B5.toInt()
    }

    private val assistant: AiAssistant = LocalRuleAssistant()
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var store: ChatStore

    private lateinit var scroll: ScrollView
    private lateinit var messages: LinearLayout
    private lateinit var input: EditText
    private lateinit var statusView: TextView
    private lateinit var retryButton: Button
    private lateinit var sendButton: Button

    private var lastQuestion: String? = null

    @Volatile
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Chat NOVA"
        store = ChatStore(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(
            textView("Chat NOVA", 16f, ACCENT, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(smallButton("Hapus riwayat") {
            store.clear()
            messages.removeAllViews()
            setStatus("Riwayat dihapus")
        })
        root.addView(header)
        root.addView(textView(assistant.status.label, 10f, GRAY))

        messages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(messages) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        statusView = textView("", 11f, GRAY)
        root.addView(statusView)
        retryButton = smallButton("Coba lagi") { lastQuestion?.let { ask(it) } }.apply {
            visibility = android.view.View.GONE
        }
        root.addView(retryButton)

        val inputRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        input = EditText(this).apply {
            hint = "Tanya RAM, suhu, grafis, tips…"
            setTextColor(WHITE)
            setHintTextColor(0xFF6B7785.toInt())
            inputType = InputType.TYPE_CLASS_TEXT
            maxLines = 3
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        inputRow.addView(smallButton("🎤") { startSpeech() })
        sendButton = smallButton("Kirim") { send(input.text.toString()) }
        inputRow.addView(sendButton)
        root.addView(inputRow)

        setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(460)))

        val history = store.load()
        if (history.isEmpty()) {
            addBubble(
                ChatMessage(false, "Halo! Saya asisten lokal NOVA. Tanya soal RAM, suhu, FPS, saran grafis, atau tips bermain.")
            )
        } else {
            history.forEach { addBubble(it) }
        }
    }

    private fun send(raw: String) {
        val question = raw.trim()
        if (question.isEmpty()) return
        input.setText("")
        val message = ChatMessage(true, question)
        store.add(message)
        addBubble(message)
        lastQuestion = question
        ask(question)
    }

    private fun ask(question: String) {
        setLoading(true)
        executor.execute {
            try {
                val snapshot = SystemMonitor(applicationContext).sample().toSnapshot()
                val answer = assistant.answer(question, snapshot)
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    val reply = ChatMessage(false, answer)
                    store.add(reply)
                    addBubble(reply)
                    setLoading(false)
                    setStatus("")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    setLoading(false)
                    setStatus("Gagal menjawab: ${e.message ?: "kesalahan tidak diketahui"}")
                    retryButton.visibility = android.view.View.VISIBLE
                }
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        sendButton.isEnabled = !loading
        retryButton.visibility = android.view.View.GONE
        if (loading) setStatus("Menjawab…")
    }

    private fun setStatus(text: String) {
        statusView.text = text
    }

    private fun addBubble(message: ChatMessage) {
        val bubble = textView(message.text, 13f, if (message.fromUser) 0xFF0B1220.toInt() else WHITE).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(if (message.fromUser) ACCENT else 0x33FFFFFF)
            }
        }
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(6)
            gravity = if (message.fromUser) Gravity.END else Gravity.START
        }
        messages.addView(bubble, params)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    @Suppress("DEPRECATION")
    private fun startSpeech() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Silakan bicara")
        }
        try {
            startActivityForResult(intent, REQUEST_SPEECH)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Pengenalan suara tidak didukung di HP ini", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SPEECH && resultCode == RESULT_OK) {
            val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) send(text)
        }
    }

    override fun onDestroy() {
        destroyed = true
        executor.shutdown()
        super.onDestroy()
    }

    private fun textView(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun smallButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(ACCENT)
        setOnClickListener { onClick() }
    }
}
