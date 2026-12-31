package org.rxsync.sync

/**
 * Разбор строк хода и итогов rsync: строка хода передачи файла («to-chk=… 45% …»)
 * и итоговые строки «Number of … files transferred», «Number of deleted files»,
 * «Total transferred file size».
 */
internal object RsyncProgress {

    /** Ход передачи файла: процент, скорость, оставшееся время и переданный объём. */
    class Step(val percent: Int, val speed: String, val eta: String, val done: Long)

    private val progressPattern = Regex(
        "^\\s*(\\S+)\\s+(\\d{1,3})%\\s+(\\S+)\\s+(\\d+:\\d+:\\d+).*$"
    )
    private val statFilesPattern = Regex("^Number of (?:regular )?files transferred:\\s+([\\d.,]+)")
    private val statDeletedPattern = Regex("^Number of deleted files:\\s+([\\d.,]+)")
    private val statSizePattern = Regex("^Total transferred file size:\\s+([\\d.,]+)\\s+bytes")

    /** Строка хода передачи; null — строка не про ход. */
    fun parse(line: String): Step? {
        val m = progressPattern.matchEntire(line) ?: return null
        val pct = m.groupValues[2].toIntOrNull() ?: 0
        val speed = m.groupValues[3].replace(" ", "")
        val eta = m.groupValues[4]
        val done = RsyncArgs.parseSize(m.groupValues[1])
        return Step(pct, speed, eta, done)
    }

    /** Число переданных файлов из итоговой строки rsync; null — строки нет. */
    fun statFiles(line: String): Int? =
        statFilesPattern.find(line)?.let { RsyncArgs.parseNum(it.groupValues[1]).toInt() }

    /** Число удалённых файлов из итоговой строки rsync; null — строки нет. */
    fun statDeleted(line: String): Int? =
        statDeletedPattern.find(line)?.let { RsyncArgs.parseNum(it.groupValues[1]).toInt() }

    /** Общий объём переданных файлов из итоговой строки rsync; null — строки нет. */
    fun statSize(line: String): Long? =
        statSizePattern.find(line)?.let { RsyncArgs.parseNum(it.groupValues[1]) }
}
