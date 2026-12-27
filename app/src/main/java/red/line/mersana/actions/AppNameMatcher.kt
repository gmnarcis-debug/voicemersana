package red.line.mersana.actions

/**
 * Finds an app whose English label (or package name) sounds like a Persian spoken name,
 * e.g. «دیوار» -> "Divar". Persian script omits short vowels, so those are optional.
 */
object AppNameMatcher {
    private val sounds = mapOf(
        'ب' to "b", 'پ' to "p", 'ت' to "t|th", 'ط' to "t", 'ث' to "s|th", 'س' to "s|c", 'ص' to "s|c",
        'ج' to "j|g", 'چ' to "ch", 'ح' to "h", 'خ' to "kh|x", 'د' to "d", 'ذ' to "z", 'ز' to "z|s",
        'ض' to "z", 'ظ' to "z", 'ر' to "r", 'ژ' to "zh|j", 'ش' to "sh|ch", 'غ' to "gh|q|g", 'ق' to "gh|q|g",
        'ف' to "f|ph", 'ک' to "k|ck|c|q", 'گ' to "g", 'ل' to "l", 'م' to "m", 'ن' to "n",
        'و' to "v|w|o|u", 'ی' to "y|i|e"
    )
    private val generic = setOf("com", "ir", "org", "net", "app", "apps", "android", "mobile", "client", "red", "line")
    private const val VOWELS = "[aeiou]*"

    private fun pattern(name: String): Regex? {
        val letters = name.replace('ي', 'ی').replace('ك', 'ک').filter { it != ' ' && it != '\u200C' }
        if (letters.length < 3 || letters.none { it in sounds }) return null
        val body = StringBuilder(VOWELS)
        var previous = ' '
        for (c in letters) {
            val part = when {
                // Alef, ayn and hamza are vowels here; heh is often silent.
                c in "اآأإعئء" -> ""
                c == 'ه' -> "h?"
                c == previous -> ""
                else -> "(?:${sounds[c] ?: return null})"
            }
            body.append(part).append(VOWELS)
            previous = c
        }
        return Regex(body.toString())
    }

    /** Lower-case Latin letters only, with doubled letters collapsed ("Snapp!" -> "snap"). */
    private fun latin(s: String) = s.lowercase().filter { it in 'a'..'z' }.replace(Regex("(.)\\1+"), "$1")

    /** [apps] are (label, package) pairs; returns the index of the best match, or null. */
    fun find(name: String, apps: List<Pair<String, String>>): Int? {
        // Colloquial «دیوارو» means «دیوار رو».
        val names = listOfNotNull(name, name.takeIf { it.endsWith("و") }?.dropLast(1))
        for (candidate in names) {
            val regex = pattern(candidate) ?: continue
            fun best(keys: (Pair<String, String>) -> List<String>) = apps.indices
                .filter { i -> keys(apps[i]).any { regex.matches(latin(it)) } }
                .minByOrNull { apps[it].first.length }
            // Whole label first, then one word of the label, then a part of the package name.
            val found = best { listOf(it.first) }
                ?: best { it.first.split(' ', '-', ':', '|') }
                ?: best { app -> app.second.split('.').filterNot { it in generic } }
            if (found != null) return found
        }
        return null
    }
}
