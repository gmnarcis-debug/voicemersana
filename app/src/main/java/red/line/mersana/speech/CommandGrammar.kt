package red.line.mersana.speech

/** Phrases the recognizer is limited to when it re-listens to a command. */
object CommandGrammar {
    private val apps = listOf(
        "تلگرام", "واتساپ", "واتس اپ", "اینستاگرام", "اینستا", "یوتیوب", "کروم", "دوربین", "تنظیمات",
        "گالری", "ساعت", "ماشین حساب", "نقشه", "ایتا", "روبیکا", "بله"
    )
    private val phrases = listOf(
        "چراغ قوه رو روشن کن", "چراغ قوه رو خاموش کن", "چراغ رو روشن کن", "چراغ رو خاموش کن",
        "صدا رو کم کن", "صدا رو زیاد کن", "صدا رو قطع کن", "صدا رو وصل کن", "بی صدا کن",
        "آهنگ بعدی", "آهنگ قبلی", "آهنگ رو قطع کن", "آهنگ رو پخش کن", "موزیک پخش کن",
        "نور صفحه رو کم کن", "نور صفحه رو زیاد کن", "تماس بگیر", "زنگ بزن", "پیام بده"
    ) + listOf("وای فای", "بلوتوث", "اینترنت", "مکان یاب").flatMap {
        listOf("$it روشن کن", "$it رو روشن کن", "$it خاموش کن", "$it رو خاموش کن")
    } + apps.flatMap { listOf("$it رو باز کن", "$it باز کن") }

    val json: String = (phrases + "[unk]").joinToString(",", "[", "]") { "\"$it\"" }

    /** Keeps the constrained result only when it understood the whole command; otherwise [free]. */
    fun choose(constrained: String, free: String): String {
        val words = constrained.split(" ").filter { it.isNotBlank() }.dropWhile { it == "[unk]" }
        val filler = setOf("رو", "باز", "کن")
        // Names and message text are outside the grammar, so keep the free transcript for these.
        if (listOf("زنگ", "تماس", "پیام", "فایل", "تایمر", "هشدار", "آلارم", "یاد", "مسیر", "ببر").any { free.contains(it) }) return free
        val complete = words.isNotEmpty() && "[unk]" !in words && !words.all { it in filler }
        return if (complete) words.joinToString(" ") else free
    }
}
