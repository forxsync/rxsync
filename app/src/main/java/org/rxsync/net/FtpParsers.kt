package org.rxsync.net

import org.rxsync.net.FtpClient.Entry

/** Разбор ответов и листингов FTP-сервера: чистые функции без состояния и без сети. Сюда перенесены
 * разбор адреса пассивного режима (PASV, EPSV) и строк листинга в форматах MLSD, UNIX и DOS. */
object FtpParsers {

    /** Порт из ответа PASV вида `227 ... (h1,h2,h3,h4,p1,p2)`; -1 — не разобрать. */
    fun parsePasv(text: String): Int {
        val a = text.indexOf('(')
        val b = text.lastIndexOf(')')
        if (a < 0 || b <= a) return -1
        val parts = text.substring(a + 1, b).split(',')
        if (parts.size < 6) return -1
        val hi = parts[4].trim().toIntOrNull() ?: return -1
        val lo = parts[5].trim().toIntOrNull() ?: return -1
        return hi * 256 + lo
    }

    /** Порт из ответа EPSV вида `229 ... (|||port|)`; -1 — не разобрать. */
    fun parseEpsv(text: String): Int {
        val a = text.indexOf("|||")
        if (a < 0) return -1
        val b = text.indexOf('|', a + 3)
        if (b < 0) return -1
        return text.substring(a + 3, b).toIntOrNull() ?: -1
    }

    /** Строка MLSD: `type=file;size=123; имя`. Служебные записи cdir/pdir пропускаются. */
    fun parseMlsx(line: String): Entry? {
        val sp = line.indexOf(' ')
        if (sp <= 0) return null
        val facts = line.substring(0, sp).lowercase()
        val name = line.substring(sp + 1).trim()
        if (name.isEmpty() || name == "." || name == "..") return null
        val e = Entry()
        e.name = name
        val type = fact(facts, "type")
        if (type == "cdir" || type == "pdir") return null
        // Ссылку сервер может пометить как OS.unix=slink или OS.unix=symlink.
        e.link = type != null && (type.contains("slink") || type.contains("symlink"))
        e.dir = type == "dir"
        fact(facts, "size")?.toLongOrNull()?.let { e.size = it }
        return e
    }

    private fun fact(facts: String, key: String): String? {
        for (part in facts.split(';')) {
            val eq = part.indexOf('=')
            if (eq > 0 && part.substring(0, eq).trim() == key) return part.substring(eq + 1).trim()
        }
        return null
    }

    /** Строка LIST: сначала как UNIX, затем как DOS. */
    fun parseListLine(line: String): Entry? {
        val t = line.trimEnd()
        if (t.isEmpty()) return null
        return parseUnixLine(t) ?: parseDosLine(t)
    }

    /** Строка LIST в формате UNIX: `drwxr-xr-x 2 user group 4096 Jan 01 12:00 name`. */
    fun parseUnixLine(t: String): Entry? {
        if (t.isEmpty()) return null
        val c = t[0]
        if (c != 'd' && c != '-' && c != 'l') return null
        // perms links owner group size month day time|year name
        val fields = ArrayList<String>(8)
        var i = 0
        while (fields.size < 8 && i < t.length) {
            while (i < t.length && t[i] == ' ') i++
            if (i >= t.length) break
            val start = i
            while (i < t.length && t[i] != ' ') i++
            fields.add(t.substring(start, i))
        }
        if (fields.size < 8) return null
        var name = t.substring(i).trim()
        if (c == 'l') {
            val arrow = name.indexOf(" -> ")
            if (arrow > 0) name = name.substring(0, arrow)
        }
        if (name.isEmpty() || name == "." || name == "..") return null
        val e = Entry()
        e.name = name
        e.link = c == 'l'
        e.dir = c == 'd'
        e.size = fields[4].toLongOrNull() ?: -1L
        return e
    }

    /** Строка LIST в формате DOS/Windows: `01-02-24  10:30AM       <DIR>  name`. */
    fun parseDosLine(t: String): Entry? {
        val m = DOS_LINE.matchEntire(t) ?: return null
        val name = m.groupValues[2].trim()
        if (name.isEmpty() || name == "." || name == "..") return null
        val e = Entry()
        e.name = name
        val kind = m.groupValues[1]
        if (kind.equals("<DIR>", true)) {
            e.dir = true
        } else {
            e.dir = false
            e.size = kind.toLongOrNull() ?: -1L
        }
        return e
    }

    private val DOS_LINE = Regex(
        "^\\d\\d-\\d\\d-\\d\\d\\s+\\d\\d:\\d\\d(?::\\d\\d)?(?:\\s*[AP]M)?\\s+(<DIR>|\\d+)\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )
}
