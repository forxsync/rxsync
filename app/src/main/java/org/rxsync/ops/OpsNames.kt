package org.rxsync.ops

object OpsNames {

    /** Допустимое ли имя: не пустое и не из одних пробелов, не «.», не «..», без косой черты
     * (прямой и обратной) и без управляющих символов. */
    fun valid(name: String): Boolean {
        if (name.isEmpty() || name.isBlank()) return false
        if (name == "." || name == "..") return false
        for (c in name) {
            if (c == '/' || c == '\\') return false
            if (c.code < 0x20 || c.code == 0x7F) return false
        }
        return true
    }
}
