package red.line.mersana.actions

/** Splits "به رضا پیام بده سلام" or "پیام بده به رضا سلام" into recipient and text. */
object MessageText {
    private val verb = Regex("(^| )((پیام|پیامک|اس ام اس) (بده|بفرست)|بده|بفرست|بنویس)( |$)")
    private val fillers = setOf("که", "بنویس", "بگو")

    /** [recipient] is null when the name comes after the verb; [rest] then starts with the name. */
    data class Parts(val recipient: String?, val rest: String, val app: String? = null)

    private val appName = Regex(
        "(^| )(تو|توی|در|داخل|با|از طریق) (تلگرام|واتساپ|واتس اپ|ایتا|بله|اینستاگرام|اینستا|روبیکا)(?= |$)" +
            "|^(تلگرام|واتساپ|واتس اپ|ایتا|اینستاگرام|اینستا|روبیکا)(?= |$)"
    )

    fun split(text: String): Parts {
        val found = appName.find(text) ?: return splitText(text)
        val send = verb.find(text)
        // "به رضا پیام بده تو تلگرام ..." : after a complete command the app name is message text.
        if (send != null && found.range.first > send.range.first &&
            " به " in " ${text.substring(0, send.range.first)} "
        ) return splitText(text)
        val name = found.groupValues[3].ifEmpty { found.groupValues[4] }
        val without = text.removeRange(found.range).replace(Regex(" +"), " ").trim()
        return splitText(without).copy(app = name)
    }

    private fun splitText(text: String): Parts {
        val match = verb.find(text) ?: return Parts(text, "")
        val before = text.substring(0, match.range.first).trim()
        val after = text.substring(match.range.last + 1).trim()
        val first = after.substringBefore(' ')
        return if (first in setOf("به", "برای") && " به " !in " $before ") Parts(null, after.substringAfter(' ', ""))
        else Parts(before, clean(after))
    }

    fun clean(body: String): String = body.split(" ").dropWhile { it in fillers }.joinToString(" ").trim()

    fun hasBody(text: String): Boolean = split(text).let {
        if (it.recipient != null) it.rest.isNotEmpty() else it.rest.split(" ").size > 1
    }
}
