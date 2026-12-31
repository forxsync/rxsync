package org.rxsync.ops

import org.rxsync.data.Profile

/**
 * Содержимое буфера операций: копировать или вырезать, профиль, сторона и объекты.
 * Папка [dir] и сторона [local] — откуда взяты объекты.
 */
class OpsClip(
    val mode: Mode,
    val profileId: String,
    /** Сторона источника: true — устройство, false — сервер профиля. */
    val local: Boolean,
    val dir: String,
    val items: List<OpsItem>
) {
    enum class Mode {
        /** Копировать: буфер остаётся после вставки. */
        COPY,

        /** Вырезать: перенести, после полного переноса буфер очищается. */
        CUT
    }
}

/**
 * Буфер операций один на приложение и не привязан к открытому профилю: скопированное
 * на одном сервере вставляется на другом сервере или на устройстве и наоборот.
 * Сбрасывается новым копированием, после полного переноса вырезанного, при удалении
 * профиля-источника, при смене его адреса или типа доступа, а также командой
 * «Очистить буфер». В памяти: при закрытии приложения буфер пуст.
 */
object OpsClipboard {

    @Volatile
    private var clip: OpsClip? = null

    fun put(c: OpsClip) {
        clip = c
    }

    /** Текущее содержимое буфера; null — буфер пуст. */
    fun get(): OpsClip? = clip

    /**
     * Сбрасывает буфер, если он взят из профиля [profileId]: профиль удалён или его
     * настройки подключения изменились, и прежние пути к объектам больше не годятся.
     */
    fun dropProfile(profileId: String) {
        if (clip?.profileId == profileId) clip = null
    }

    fun clear() {
        clip = null
    }

    /**
     * Настройки профиля, от которых зависят пути объектов в буфере и подключение за ними:
     * адрес, тип доступа, порты обзора, логины и корень путей. Пока подпись та же, буфер
     * из этого профиля годится для вставки.
     */
    fun connKey(p: Profile): String = listOf(
        p.host, p.access, p.ftpSecure, p.ftpPort, p.ftpsPort, p.ftpCompatTls, p.ftpUser,
        p.sshPort, p.sshUser, p.sshAuth, p.sshKeyId, p.sshRoot
    ).joinToString("|")

    /** Сбрасывает буфер, если настройки подключения профиля [profileId] изменились. */
    fun dropIfConnChanged(profileId: String, before: String, after: String) {
        if (before != after) dropProfile(profileId)
    }
}
