package org.rxsync.ui

/**
 * Чистые правила видимости блоков и подсказок редактора профиля: какие поля видны
 * при текущем направлении, типе доступа и протоколе, когда показывать напоминание
 * о пароле SSH, какую строку показать у расписания и сводку парольной фразы ключа.
 * Без Android — проверяются юнит-тестом на JVM.
 */
object ProfileVisibility {

    /** Положение в списке типа доступа. */
    const val ACCESS_FTP = 0
    const val ACCESS_FTPS = 1
    const val ACCESS_SFTP = 2

    /** Обзор по rsync-демону: лишние поля скрыты, остаются настройки демона. */
    const val ACCESS_RSYNC = 3

    /** Положение в списке протокола: rsync-демон или rsync через SSH. */
    const val PROTO_DAEMON = 0
    const val PROTO_SSH = 1

    /** Что видно в форме при текущих значениях. */
    data class Plan(
        val ftpAuth: Boolean,
        val ftpCert: Boolean,
        val ftpCompatTip: Boolean,
        val ftpPlainNote: Boolean,
        val sshBlock: Boolean,
        val protocolBlock: Boolean,
        val rsyncAuthBlock: Boolean,
        val rsshBlock: Boolean,
        val browseChecks: Boolean,
        val rsshLogin: Boolean,
        val rsshAuth: Boolean,
        val rsshHostKey: Boolean,
        val advanced: Boolean,
        val sshRoot: Boolean,
        val rsshRoot: Boolean,
        val remoteRsync: Boolean,
        /** Блоки rsync-демона и опции rsync — выше выбора источника и назначения. */
        val rsyncFirst: Boolean
    )

    /**
     * Видимость блоков: [serverVisible] — направление не «только на устройстве»;
     * [access] — тип доступа (FTP/FTPS/SFTP/Rsync (демон)); [protocolPos] — протокол;
     * [rsshLoginChecked] / [rsshAuthChecked] — галочки «взять из SFTP-обзора».
     */
    fun plan(
        serverVisible: Boolean,
        access: Int,
        protocolPos: Int,
        rsshLoginChecked: Boolean,
        rsshAuthChecked: Boolean
    ): Plan {
        val sftp = access == ACCESS_SFTP
        // Обзор по rsync-демону: тип доступа сам задаёт протокол, выбор протокола скрыт.
        val rsync = access == ACCESS_RSYNC
        val sshRsync = protocolPos == PROTO_SSH && !rsync
        val useBrowseLogin = sftp && rsshLoginChecked
        val useBrowseAuth = sftp && rsshAuthChecked
        // Логин и вход взяты из обзора — отдельный корень путей для rsync не нужен.
        val sameConn = useBrowseLogin && useBrowseAuth
        val ftps = serverVisible && !sftp && !rsync && access == ACCESS_FTPS
        return Plan(
            ftpAuth = serverVisible && !sftp && !rsync,
            ftpCert = ftps,
            ftpCompatTip = ftps,
            ftpPlainNote = serverVisible && !sftp && !rsync && access == ACCESS_FTP,
            sshBlock = serverVisible && sftp,
            protocolBlock = serverVisible && !rsync,
            rsyncAuthBlock = serverVisible && !sshRsync,
            rsshBlock = serverVisible && sshRsync,
            browseChecks = sftp,
            rsshLogin = !useBrowseLogin,
            rsshAuth = !useBrowseAuth,
            rsshHostKey = !useBrowseLogin,
            advanced = serverVisible && (sftp || sshRsync),
            sshRoot = serverVisible && sftp,
            rsshRoot = serverVisible && sshRsync && !sameConn,
            remoteRsync = serverVisible && sshRsync,
            rsyncFirst = serverVisible && rsync
        )
    }

    /** Напоминание под паролем SSH-обзора: в интернете вход по ключу безопаснее. */
    fun sshPassNote(internet: Boolean, access: Int, sshAuthPos: Int): Boolean =
        internet && access == ACCESS_SFTP && sshAuthPos == 1

    /**
     * Напоминание под паролем rsync через SSH: вход по паролю используется, но не взят
     * из SFTP-обзора (тогда пароль относится к обзору).
     */
    fun rsshPassNote(internet: Boolean, access: Int, rsshAuthPos: Int, rsshAuthChecked: Boolean): Boolean =
        internet && rsshAuthPos == 1 && !(access == ACCESS_SFTP && rsshAuthChecked)

    /** Вход по ключу ли в списке входа SSH (0 — ключ, 1 — пароль). */
    fun byKey(authPos: Int): Boolean = authPos == 0

    /** Вход в rsync-демон анонимный (0 — логин, 1 — анонимно): логин неактивен, пароль не нужен. */
    fun rsyncAnonymous(authPos: Int): Boolean = authPos == 1

    /** Видимость блока расписания: строка «после ведущего», выбор режима, своё расписание. */
    data class ScheduleUi(val afterLeader: Boolean, val modeGroup: Boolean, val ownBlock: Boolean)

    fun scheduleUi(follower: Boolean, enabled: Boolean, own: Boolean): ScheduleUi = ScheduleUi(
        afterLeader = follower,
        modeGroup = enabled,
        ownBlock = enabled && own
    )

    /** Какую строку показать под блоком расписания. */
    enum class SchedNote { LINKED_AFTER, LINKED_OFF, OFF, OWN, GENERAL_OFF, GENERAL }

    fun scheduleNote(
        follower: Boolean,
        enabled: Boolean,
        own: Boolean,
        afterLeader: Boolean,
        generalEnabled: Boolean
    ): SchedNote = when {
        follower && !enabled -> if (afterLeader) SchedNote.LINKED_AFTER else SchedNote.LINKED_OFF
        !enabled -> SchedNote.OFF
        own -> SchedNote.OWN
        !generalEnabled -> SchedNote.GENERAL_OFF
        else -> SchedNote.GENERAL
    }

    /** Сводка парольной фразы ключа: не задана, сохранена (маска) или задана. */
    enum class Phrase { NONE, KEPT, SET }

    fun passPhrase(text: String?, mask: String): Phrase = when {
        text.isNullOrEmpty() -> Phrase.NONE
        text == mask -> Phrase.KEPT
        else -> Phrase.SET
    }
}
