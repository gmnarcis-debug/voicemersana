package red.line.mersana.domain.model

import red.line.mersana.commands.CommandLanguage

enum class ThemeMode(
    val code: String,
    val isDark: Boolean,
    val titleFa: String,
    val titleEn: String,
    val subtitleFa: String,
    val subtitleEn: String
) {
    OBSIDIAN_CRIMSON(
        code = "obsidian_crimson",
        isDark = true,
        titleFa = "ابسیدین قرمز",
        titleEn = "Obsidian Crimson",
        subtitleFa = "مشکی عمیق با تأکید قرمز کلاسیک مرسانا",
        subtitleEn = "Deep obsidian with signature Mersana crimson"
    ),
    MIDNIGHT_CYAN(
        code = "midnight_cyan",
        isDark = true,
        titleFa = "نیمه‌شب فیروزه‌ای",
        titleEn = "Midnight Cyan",
        subtitleFa = "سرمه‌ای تاریک و تکنولوژیک با نور فیروزه‌ای",
        subtitleEn = "Tech slate-navy with electric cyan glow"
    ),
    EMERALD_STEALTH(
        code = "emerald_stealth",
        isDark = true,
        titleFa = "زمردی مخفی",
        titleEn = "Emerald Stealth",
        subtitleFa = "گرافیت سبز تیره با حس تاکتیکی و آرام",
        subtitleEn = "Deep graphite green with tactical emerald"
    ),
    ROYAL_AMBER(
        code = "royal_amber",
        isDark = true,
        titleFa = "کهربایی لوکس",
        titleEn = "Royal Amber",
        subtitleFa = "قهوه‌ای‌ذغالی گرم با درخشش طلایی کهربایی",
        subtitleEn = "Warm espresso-charcoal with amber gold"
    ),
    MINIMAL_LIGHT(
        code = "minimal_light",
        isDark = false,
        titleFa = "روشن مینیمال (پیش‌فرض)",
        titleEn = "Light Minimal (Default)",
        subtitleFa = "پس‌زمینه بسیار روشن، کارت سفید و قرمز مدرن",
        subtitleEn = "Ultra-light background, white cards, crisp red"
    );

    companion object {
        val DARK = OBSIDIAN_CRIMSON
        val LIGHT = MINIMAL_LIGHT

        fun fromCode(code: String): ThemeMode {
            return when (code.lowercase()) {
                "dark", "obsidian_crimson" -> OBSIDIAN_CRIMSON
                "light", "minimal_light" -> MINIMAL_LIGHT
                "midnight_cyan" -> MIDNIGHT_CYAN
                "emerald_stealth" -> EMERALD_STEALTH
                "royal_amber" -> ROYAL_AMBER
                else -> MINIMAL_LIGHT
            }
        }
    }
}

data class AppSettings(
    val language: CommandLanguage = CommandLanguage.FA,
    val themeMode: ThemeMode = ThemeMode.MINIMAL_LIGHT,
    val notificationsEnabled: Boolean = true,
    val saveCommandHistory: Boolean = true,
    val showOfflineGuardBadge: Boolean = true,
    val requireConfirmationForSensitive: Boolean = true,
    val persistentServiceNotification: Boolean = true
)
