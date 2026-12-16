package app.balancetracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * English (res/values) and Vietnamese (res/values-vi) must have the same strings with the same
 * placeholders, so no screen shows a missing text or crashes on a format argument.
 * Unit tests run with the module directory (app/) as working directory.
 */
class StringResourcesTest {
    private val res = File("src/main/res")

    /** name → placeholders, for one language; plurals as "plurals:name". */
    private fun read(dir: String): Map<String, Set<String>> {
        val files = File(res, dir).listFiles { f -> f.name.startsWith("strings") && f.extension == "xml" }.orEmpty()
        val out = mutableMapOf<String, Set<String>>()
        val dbf = DocumentBuilderFactory.newInstance()
        for (f in files) {
            val doc = dbf.newDocumentBuilder().parse(f)
            val strings = doc.getElementsByTagName("string")
            for (i in 0 until strings.length) {
                val e = strings.item(i) as Element
                if (e.getAttribute("translatable") == "false") continue
                val name = e.getAttribute("name")
                assertTrue("$dir/${f.name}: $name twice", out.put(name, placeholders(e.textContent)) == null)
            }
            val plurals = doc.getElementsByTagName("plurals")
            for (i in 0 until plurals.length) {
                val e = plurals.item(i) as Element
                val items = e.getElementsByTagName("item")
                val ph = (0 until items.length).flatMap { placeholders(items.item(it).textContent) }.toSet()
                assertTrue("$dir/${f.name}: ${e.getAttribute("name")} twice", out.put("plurals:" + e.getAttribute("name"), ph) == null)
            }
        }
        return out
    }

    private fun placeholders(text: String): Set<String> =
        Regex("""%(\d+\$)?[sdf]""").findAll(text).map { it.value }.toSet()

    @Test
    fun vietnamese_has_every_english_string_with_the_same_placeholders() {
        val en = read("values")
        val vi = read("values-vi")
        assertTrue("found ${en.size} English strings", en.size > 50)
        assertEquals("missing in Vietnamese", emptySet<String>(), en.keys - vi.keys)
        assertEquals("only in Vietnamese (or translatable=false in English)", emptySet<String>(), vi.keys - en.keys)
        val different = en.keys.filter { en[it] != vi[it] }.map { "$it: ${en[it]} vs ${vi[it]}" }
        assertEquals("placeholders differ", emptyList<String>(), different)
    }

    /** Date patterns are text in the resources: a typo would only show when the screen opens. */
    @Test
    fun date_patterns_are_valid_in_both_languages() {
        val dbf = DocumentBuilderFactory.newInstance()
        fun strings(dir: String): Map<String, String> =
            File(res, dir).listFiles { f -> f.name.startsWith("strings") }.orEmpty().flatMap { f ->
                val list = dbf.newDocumentBuilder().parse(f).getElementsByTagName("string")
                (0 until list.length).map { list.item(it) as Element }
            }.associate { it.getAttribute("name") to it.textContent.replace("\\'", "'") } // Android's \' escape
        val en = strings("values")
        val vi = en + strings("values-vi") // a string without a Vietnamese copy uses the English one
        val day = YearMonth.of(2026, 12).atDay(16)
        fun fmt(all: Map<String, String>, name: String, locale: Locale) = DateTimeFormatter.ofPattern(all.getValue(name), locale).format(day)
        val viLocale = Locale.forLanguageTag("vi")
        for (name in listOf("fmt_month_year", "fmt_day_short", "fmt_day_title", "export_month_sheet")) {
            fmt(en, name, Locale.ENGLISH)
            fmt(vi, name, viLocale)
        }
        assertEquals("December 2026", fmt(en, "fmt_month_year", Locale.ENGLISH))
        assertEquals("Tháng 12/2026", fmt(vi, "fmt_month_year", viLocale))
        assertEquals("Tháng 12", fmt(vi, "export_month_sheet", viLocale))
    }
}
