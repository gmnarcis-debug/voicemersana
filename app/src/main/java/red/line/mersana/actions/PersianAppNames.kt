package red.line.mersana.actions

/** Persian equivalents of common English app names, e.g. «تقویم» -> Calendar. */
object PersianAppNames {
    /** [persian] spoken names, [labels] English app labels, [packages] known ids, [category] the phone's default app. */
    private class Entry(
        val persian: String, val labels: String = "", val packages: String = "", val category: String? = null
    )

    private fun cat(name: String) = "android.intent.category.APP_$name"

    // Alternatives are separated by "|". To add an app, add one line here.
    private val entries = listOf(
        // Phone tools
        Entry("تقویم", "calendar", category = cat("CALENDAR")),
        Entry("ماشین حساب|حسابگر", "calculator", category = cat("CALCULATOR")),
        Entry("مخاطبین|مخاطبها|مخاطب ها|دفترچه تلفن", "contacts", category = cat("CONTACTS")),
        Entry("تلفن|شماره گیر", "phone|dialer", "com.google.android.dialer|com.samsung.android.dialer|com.android.dialer"),
        Entry("پیام|پیامها|پیام ها|پیامک|پیامک ها", "messages|messaging|sms", category = cat("MESSAGING")),
        Entry("ساعت", "clock", "com.google.android.deskclock|com.sec.android.app.clockpackage|com.android.deskclock"),
        Entry("گالری|عکس ها|عکسها|تصاویر", "gallery|photos", category = cat("GALLERY")),
        Entry("فایل منیجر|مدیریت فایل|مدیر فایل|فایل منیجر من", "files|myfiles|filemanager", category = cat("FILES")),
        Entry("مرورگر|اینترنت گردی", "browser|internet|chrome", category = cat("BROWSER")),
        Entry("ایمیل|رایانامه", "email|mail|gmail", "com.google.android.gm", cat("EMAIL")),
        Entry("موسیقی|موزیک|پخش کننده موسیقی|موزیک پلیر", "music|musicplayer", category = cat("MUSIC")),
        Entry("ویدیو|ویدئو|پخش کننده ویدیو|فیلم", "video|videos|videoplayer|videoplayer"),
        Entry("ضبط صدا|ضبط کننده صدا|صدا ضبط کن", "recorder|voicerecorder|soundrecorder"),
        Entry("یادداشت|دفترچه یادداشت|نوت", "notes|note|keep|samsungnotes", "com.google.android.keep"),
        Entry("هوا|هواشناسی|آب و هوا", "weather"),
        Entry("قطب نما", "compass"),
        Entry("رادیو", "radio|fmradio"),
        Entry("دانلودها|دانلود ها", "downloads"),
        Entry("مترجم|ترجمه", "translate|translator", "com.google.android.apps.translate"),
        Entry("سلامت|سلامتی", "health|samsunghealth"),
        Entry("امنیت|امنیتی", "security"),
        // Stores and Google apps
        Entry("فروشگاه|پلی استور|گوگل پلی", "playstore|googleplaystore", "com.android.vending", cat("MARKET")),
        Entry("مایکت", "myket", "ir.mservices.market"),
        Entry("بازار|کافه بازار", "cafebazaar|bazaar", "com.farsitel.bazaar"),
        Entry("نقشه|گوگل مپ|مپ", "maps", "com.google.android.apps.maps", cat("MAPS")),
        Entry("درایو|گوگل درایو", "drive", "com.google.android.apps.docs"),
        Entry("یوتیوب", "youtube", "com.google.android.youtube"),
        Entry("کروم|گوگل کروم", "chrome", "com.android.chrome"),
        // Social
        Entry("تلگرام", "telegram", "org.telegram.messenger|org.telegram.messenger.web"),
        Entry("واتساپ|واتس اپ", "whatsapp", "com.whatsapp|com.whatsapp.w4b"),
        Entry("اینستاگرام|اینستا", "instagram", "com.instagram.android"),
        Entry("توییتر|ایکس", "x|twitter", "com.twitter.android"),
        Entry("فیسبوک|فیس بوک", "facebook", "com.facebook.katana"),
        Entry("اسنپچت|اسنپ چت", "snapchat", "com.snapchat.android"),
        Entry("تیک تاک", "tiktok", "com.zhiliaoapp.musically"),
        Entry("لینکدین", "linkedin", "com.linkedin.android"),
        Entry("اسکایپ", "skype", "com.skype.raider"),
        Entry("زوم", "zoom", "us.zoom.videomeetings"),
    )

    private fun clean(s: String) = s.lowercase().replace('ي', 'ی').replace('ك', 'ک').replace('آ', 'ا')
        .filterNot { it == ' ' || it == '\u200C' }

    private fun entry(name: String): Entry? {
        val names = listOf(clean(name), clean(name).removeSuffix("و"))
        return names.firstNotNullOfOrNull { n -> entries.firstOrNull { e -> e.persian.split("|").any { clean(it) == n } } }
    }

    /**
     * [apps] are (label, package) pairs; [defaults] returns the packages that handle a category.
     * Returns the index of the matching app, or null.
     */
    fun find(name: String, apps: List<Pair<String, String>>, defaults: (String) -> List<String>): Int? {
        val e = entry(name) ?: return null
        val labels = e.labels.split("|").filter { it.isNotEmpty() }
        fun byPackage(ids: List<String>) = ids.firstNotNullOfOrNull { id -> apps.indexOfFirst { it.second == id }.takeIf { it >= 0 } }
        fun byLabel(keys: (String) -> List<String>) = labels.firstNotNullOfOrNull { wanted ->
            apps.indices.filter { wanted in keys(apps[it].first).map(::clean) }.minByOrNull { apps[it].first.length }
        }
        return byPackage(e.packages.split("|"))
            ?: byLabel { listOf(it) }
            ?: e.category?.let { byPackage(defaults(it)) }
            ?: byLabel { it.split(' ', '-') }
    }
}
