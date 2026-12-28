package org.rxsync.data

/**
 * Связь «ведущий → связанный (транзитный) профиль».
 * У ведущего не больше одного связанного; у связанного источник — всегда текущее
 * назначение ведущего (динамически, в самом профиле не хранится).
 */
object Links {

    /** Связанный профиль ведущего [leaderId] или null. */
    fun followerOf(leaderId: String): Profile? =
        ProfileStore.all().firstOrNull { it.linkLeaderId == leaderId }

    /**
     * Порядок карточек: связанный профиль стоит сразу под ведущим, одиночный профиль
     * между ними невозможен. Список переставляется: ведомый переносится сразу за ведущим
     * (порядок остальных карточек сохраняется); ведомый без ведущего остаётся на месте.
     */
    fun normalizeOrder(list: List<Profile>): List<Profile> {
        val ids = list.map { it.id }.toSet()
        val followers = list.filter { it.linkLeaderId.isNotEmpty() && it.linkLeaderId in ids }
        if (followers.isEmpty()) return list
        val byLeader = followers.groupBy { it.linkLeaderId }
        val placed = HashSet<String>(list.size)
        val out = ArrayList<Profile>(list.size)
        for (p in list) {
            if (p.id in placed) continue
            if (p.linkLeaderId.isNotEmpty() && p.linkLeaderId in ids) {
                // Ведомый, встретившийся раньше ведущего: его место — за ведущим.
                continue
            }
            placed.add(p.id)
            out.add(p)
            for (f in byLeader[p.id] ?: emptyList()) {
                if (placed.add(f.id)) out.add(f)
            }
        }
        // Ведомые, чьи ведущие не попали в список (на всякий случай) — в конец.
        for (p in list) if (placed.add(p.id)) out.add(p)
        return if (out.map { it.id } == list.map { it.id }) list else out
    }

    /** Ведущий связанного профиля или null (ведущий удалён). */
    fun leaderOf(profile: Profile): Profile? {
        val id = profile.linkLeaderId
        if (id.isEmpty()) return null
        return ProfileStore.get(id)
    }

    fun isFollower(profile: Profile): Boolean = profile.linkLeaderId.isNotEmpty()

    fun hasFollower(profile: Profile): Boolean = followerOf(profile.id) != null

    /** Источники профиля с учётом связи: у связанного — назначение ведущего. */
    fun sources(profile: Profile): List<String> {
        if (!isFollower(profile)) return profile.sources
        val leader = leaderOf(profile) ?: return emptyList()
        val d = leader.destination.trim()
        return if (d.isEmpty()) emptyList() else listOf(d)
    }

    /** Название для показа: у ведущего 🔗 в конце, у связанного — 🔗 + имя ведущего + « — » + своё. */
    fun title(profile: Profile): String {
        val own = profile.name.ifBlank { org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_no_name) }
        if (!isFollower(profile)) return if (hasFollower(profile)) "$own 🔗" else own
        val leader = leaderOf(profile)
        val leaderName = leader?.name?.ifBlank { org.rxsync.ui.Str.get(org.rxsync.app.R.string.ssh_no_name) }
            ?: org.rxsync.ui.Str.get(org.rxsync.app.R.string.link_deleted)
        return "🔗 $leaderName — $own"
    }
}
