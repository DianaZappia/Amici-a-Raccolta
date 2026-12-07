package it.diana.amiciaraccolta.service

import org.springframework.web.util.HtmlUtils
import java.time.LocalDate
import java.time.LocalTime

/** What the booking confirmation line says: "Conferma *1 campo, pal. Vigone, v. Vigone 70, Sab. 05/12/26, ore 16/18* a nome ...". */
data class Booking(
    val venueName: String?,
    val venueAddress: String?,
    val date: LocalDate?,
    val start: LocalTime?,
    val end: LocalTime?,
)

/**
 * The gym owner's message (pasted by the admin): shown as safe HTML (*bold*, "- " / "* " bullets, paragraphs)
 * and read to fill in the gym and the time of the match.
 */
object GymMessage {
    const val MAX_LENGTH = 4000

    private val bold = Regex("[*]([^*]+)[*]")
    private val bullet = Regex("^[-*] +(.*)$")
    private val confirm = Regex("Conferma +[*]([^*]+)[*]", RegexOption.IGNORE_CASE)
    private val courts = Regex("^[0-9]+ +camp.*", RegexOption.IGNORE_CASE)
    private val dateRe = Regex("([0-9]{1,2})/([0-9]{1,2})/([0-9]{2,4})")
    private val timeRe = Regex("(?:ore +)?([0-9]{1,2})(?:[:.]([0-9]{2}))? *[/-] *([0-9]{1,2})(?:[:.]([0-9]{2}))?", RegexOption.IGNORE_CASE)

    private val STREET_ABBREVIATIONS = mapOf(
        "v" to "Via", "p.za" to "Piazza", "p.zza" to "Piazza", "pza" to "Piazza", "c.so" to "Corso", "cso" to "Corso",
        "str" to "Strada", "l.go" to "Largo", "vle" to "Viale", "v.le" to "Viale", "s.da" to "Strada",
    )
    private val NAME_ABBREVIATIONS = mapOf("pal" to "Palestra", "pale" to "Palestra")

    /** "v. Vigone 70" -> "Via Vigone 70": the first word is replaced when it is a known abbreviation (with or without the final dot). */
    private fun expand(text: String, abbreviations: Map<String, String>): String {
        val first = text.substringBefore(' ')
        val rest = text.substring(first.length)
        val full = abbreviations[first.trimEnd('.').lowercase()] ?: abbreviations[first.lowercase()] ?: return text
        return full + rest.ifBlank { "" }
    }

    fun toHtml(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val out = StringBuilder()
        var inList = false
        for (raw in text.lines()) {
            val line = raw.trim()
            val item = bullet.matchEntire(line)?.groupValues?.get(1)
            if (item == null && inList) { out.append("</ul>"); inList = false }
            if (item != null) {
                if (!inList) { out.append("<ul>"); inList = true }
                out.append("<li>").append(inline(item)).append("</li>")
            } else if (line.isNotEmpty()) {
                out.append("<p>").append(inline(line)).append("</p>")
            }
        }
        if (inList) out.append("</ul>")
        return out.toString()
    }

    /** Escapes first, then turns *text* into bold: nothing typed by the admin can become markup. */
    private fun inline(s: String) = bold.replace(HtmlUtils.htmlEscape(s, "UTF-8")) { "<strong>${it.groupValues[1]}</strong>" }

    /**
     * Reads the confirmation line: parts separated by commas, in this order:
     * courts, gym name, address (optional), day and date, time ("ore 16/18").
     * Returns null when the line is missing; each field is null when it cannot be read.
     */
    fun parseBooking(text: String?): Booking? {
        val body = confirm.find(text ?: return null)?.groupValues?.get(1) ?: return null
        var parts = body.split(",").map { it.trim() }.filter { it.isNotEmpty() }

        val timeAt = parts.indexOfLast { it.startsWith("ore", ignoreCase = true) }.takeIf { it >= 0 }
        val dateAt = parts.indexOfFirst { dateRe.containsMatchIn(it) }.takeIf { it >= 0 }

        val date = dateAt?.let { dateRe.find(parts[it]) }?.let { m ->
            val (d, mo, y) = m.destructured
            val year = y.toInt().let { if (it < 100) 2000 + it else it }
            runCatching { LocalDate.of(year, mo.toInt(), d.toInt()) }.getOrNull()
        }
        val times = timeAt?.let { timeRe.find(parts[it]) }?.let { m ->
            val g = m.groupValues
            runCatching {
                LocalTime.of(g[1].toInt(), g[2].ifEmpty { "0" }.toInt()) to LocalTime.of(g[3].toInt(), g[4].ifEmpty { "0" }.toInt())
            }.getOrNull()
        }?.takeIf { it.first < it.second }

        // What is left, without the number of courts, is the gym: first the name, then the address.
        parts = parts.filterIndexed { i, p -> i != timeAt && i != dateAt && !courts.matches(p) }
        return Booking(
            venueName = parts.firstOrNull()?.let { expand(it, NAME_ABBREVIATIONS) },
            venueAddress = parts.drop(1).joinToString(", ") { expand(it, STREET_ABBREVIATIONS) }.ifBlank { null },
            date = date,
            start = times?.first,
            end = times?.second,
        )
    }
}
