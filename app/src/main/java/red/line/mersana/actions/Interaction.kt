package red.line.mersana.actions

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.widget.Toast

/** A question waiting for the user: answered by tapping the list or by voice. */
object Pending {
    private var options: List<Pair<String, () -> String>> = emptyList()
    var title = ""
        private set
    private var until = 0L
    val active get() = options.isNotEmpty() && System.currentTimeMillis() < until
    val labels get() = options.map { it.first }

    fun ask(question: String, choices: List<Pair<String, () -> String>>) {
        title = question
        options = choices
        until = System.currentTimeMillis() + 30_000
    }

    private val order = listOf("اولی", "دومی", "سومی", "چهارمی", "پنجمی")

    fun isReply(text: String) = text.contains("لغو") || (active &&
        (text.split(" ").any { it in order || it in listOf("بله", "آره", "تایید", "تأیید", "نه", "خیر") } || text.trim() in labels))

    fun answer(text: String): String {
        val words = text.split(" ")
        if (words.any { it in listOf("لغو", "نه", "خیر") }) {
            options = emptyList()
            return "لغو شد."
        }
        var index = order.indexOfFirst { it in words }
        if (index < 0) index = labels.indexOf(text.trim())
        if (index < 0 && options.size == 1) index = 0
        return pick(index)
    }

    fun pick(index: Int): String {
        val choice = options.getOrNull(index).takeIf { active } ?: return "بگویید اولی، دومی یا لغو."
        options = emptyList()
        return choice.second()
    }
}

class PromptActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Pending.active) return finish()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(Pending.title)
            .setItems(Pending.labels.toTypedArray()) { _, i -> Toast.makeText(this, Pending.pick(i), Toast.LENGTH_SHORT).show() }
            .setNegativeButton("لغو") { _, _ -> Pending.answer("لغو") }
            .setOnDismissListener { finish() }
            .show()
    }
}

/** Personal commands: one phrase runs several steps, separated by "،". */
object Routines {
    var all: Map<String, String> = emptyMap()
        private set

    private fun prefs(c: Context) = c.getSharedPreferences("routines", Context.MODE_PRIVATE)

    fun load(c: Context) {
        val saved = prefs(c).all.mapValues { it.value.toString() }
        all = if (prefs(c).contains("حالت خواب")) saved.filterValues { it.isNotEmpty() }
        else mapOf("حالت خواب" to "سایلنت کن، چراغ قوه رو خاموش کن، نور صفحه رو کم کن") + saved.filterValues { it.isNotEmpty() }
    }

    fun save(c: Context, name: String, steps: String) {
        prefs(c).edit().putString(name.trim(), steps.trim()).apply()
        load(c)
    }
}
