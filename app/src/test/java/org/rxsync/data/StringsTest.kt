package org.rxsync.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Сверка строковых ресурсов трёх языков (`values`, `values-en`, `values-zh`):
 * имена строк и множественных форм совпадают, плейсхолдеры во всех переводах одни и те же
 * (номер и тип), значение не равно имени ресурса.
 *
 * Заменяет проверку lint StringFormatMatches: под AGP 7.1 она даёт ложные срабатывания
 * на каждый вызов getString с vararg из Kotlin (видит <ErrorType>).
 */
class StringsTest {

    private class Res(
        val strings: Map<String, String>,
        val plurals: Map<String, Map<String, String>>
    )

    /** Папка `res` модуля: тесты запускаются из каталога модуля или из корня проекта. */
    private fun resRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (cand in listOf(File(dir, "src/main/res"), File(dir, "app/src/main/res"))) {
                if (File(cand, "values/strings.xml").exists()) return cand
            }
            dir = dir.parentFile
        }
        throw AssertionError("не найдена папка res")
    }

    private fun parse(lang: String): Res {
        val dir = File(resRoot(), lang)
        val strings = LinkedHashMap<String, String>()
        val plurals = LinkedHashMap<String, Map<String, String>>()
        val stringsFile = File(dir, "strings.xml")
        if (stringsFile.exists()) {
            val text = stringsFile.readText(Charsets.UTF_8)
            // У строки могут быть атрибуты (tools:ignore="…") — они не входят в значение.
            Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
                .findAll(text).forEach { strings[it.groupValues[1]] = it.groupValues[2] }
        }
        val pluralsFile = File(dir, "plurals.xml")
        if (pluralsFile.exists()) {
            val text = pluralsFile.readText(Charsets.UTF_8)
            Regex("""<plurals name="([^"]+)">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL)
                .findAll(text).forEach { m ->
                    val items = LinkedHashMap<String, String>()
                    Regex("""<item quantity="([^"]+)">(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
                        .findAll(m.groupValues[2]).forEach { items[it.groupValues[1]] = it.groupValues[2] }
                    plurals[m.groupValues[1]] = items
                }
        }
        return Res(strings, plurals)
    }

    /** Плейсхолдеры значения: номер аргумента и тип (`%1$d` → «1:d»); без номера — «:d». */
    private fun placeholders(value: String): Set<String> {
        val out = LinkedHashSet<String>()
        val v = value.replace("%%", "")
        val re = Regex("""%(\d+)\$[^a-zA-Z]*([a-zA-Z])|%[^a-zA-Z]*([a-zA-Z])""")
        for (m in re.findAll(v)) {
            if (m.groupValues[1].isNotEmpty()) {
                out.add(m.groupValues[1] + ":" + m.groupValues[2])
            } else {
                out.add(":" + m.groupValues[3])
            }
        }
        return out
    }

    @Test
    fun sameNamesInAllLanguages() {
        val ru = parse("values")
        for (lang in listOf("values-en", "values-zh")) {
            val other = parse(lang)
            assertEquals("строки только в " + lang, emptyList<String>(), other.strings.keys.minus(ru.strings.keys).toList())
            assertEquals("строки только в values", emptyList<String>(), ru.strings.keys.minus(other.strings.keys).toList())
            assertEquals("множественные формы в " + lang, ru.plurals.keys.sorted(), other.plurals.keys.sorted())
        }
        assertTrue("строк в values: " + ru.strings.size, ru.strings.size > 500)
        assertTrue("форм в values: " + ru.plurals.size, ru.plurals.size > 0)
    }

    @Test
    fun samePlaceholdersInAllTranslations() {
        val base = parse("values")
        for (lang in listOf("values-en", "values-zh")) {
            val other = parse(lang)
            for ((name, value) in base.strings) {
                val tr = other.strings[name] ?: continue
                assertEquals("плейсхолдеры строки $name ($lang)", placeholders(value), placeholders(tr))
            }
            for ((name, items) in base.plurals) {
                val trItems = other.plurals[name] ?: continue
                for ((q, v) in items) {
                    val tr = trItems[q] ?: continue
                    assertEquals("плейсхолдеры $name [$q] ($lang)", placeholders(v), placeholders(tr))
                }
            }
        }
    }

    @Test
    fun stringArgumentsAreNumbered() {
        // В обычных строках аргументы всегда с номером: getString с vararg передаёт их по порядку,
        // а перевод может поменять порядок слов.
        val ru = parse("values")
        for ((name, value) in ru.strings) {
            for (p in placeholders(value)) {
                assertTrue("у строки $name аргумент без номера: $p", p.substringBefore(":").isNotEmpty())
            }
        }
    }

    @Test
    fun valueIsNotResourceName() {
        for (lang in listOf("values", "values-en", "values-zh")) {
            val r = parse(lang)
            for ((name, value) in r.strings) {
                assertNotEquals("значение совпадает с именем: $name ($lang)", name, value)
                assertTrue("пустое значение: $name ($lang)", value.isNotBlank())
            }
            for ((name, items) in r.plurals) {
                for ((q, v) in items) {
                    assertTrue("пустая форма: $name [$q] ($lang)", v.isNotBlank())
                }
            }
        }
    }
}
