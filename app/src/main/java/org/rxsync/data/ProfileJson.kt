package org.rxsync.data

import org.json.JSONArray
import org.json.JSONObject

internal object ProfileJson {

    fun toJson(p: Profile): JSONObject {
        val o = JSONObject()
        o.put("id", p.id)
        o.put("name", p.name)
        o.put("direction", p.direction)
        o.put("network", p.network)
        o.put("host", p.host)
        o.put("port", p.port)
        o.put("rsyncUser", p.rsyncUser)
        o.put("rsyncAuth", p.rsyncAuth)
        o.put("protocol", p.protocol)
        o.put("ftpUser", p.ftpUser)
        o.put("ftpPort", p.ftpPort)
        o.put("ftpsPort", p.ftpsPort)
        o.put("ftpSecure", p.access == Access.FTPS)
        o.put("ftpCompatTls", p.ftpCompatTls)
        o.put("smbPort", p.smbPort)
        o.put("smbDomain", p.smbDomain)
        o.put("access", p.access)
        o.put("sshPort", p.sshPort)
        o.put("sshUser", p.sshUser)
        o.put("sshAuth", p.sshAuth)
        o.put("sshKeyId", p.sshKeyId)
        o.put("sshRsyncPath", p.sshRsyncPath)
        o.put("sshRoot", p.sshRoot)
        o.put("rsyncSshUseBrowseLogin", p.rsyncSshUseBrowseLogin)
        o.put("rsyncSshUseBrowseAuth", p.rsyncSshUseBrowseAuth)
        // Совместимость с 0.8.1: старый общий флаг = оба новых включены.
        o.put("sshRsyncSame", p.rsyncSshUseBrowseLogin && p.rsyncSshUseBrowseAuth)
        o.put("rsyncSshPort", p.rsyncSshPort)
        o.put("rsyncSshUser", p.rsyncSshUser)
        o.put("rsyncSshAuth", p.rsyncSshAuth)
        o.put("rsyncSshKeyId", p.rsyncSshKeyId)
        o.put("rsyncSshRoot", p.rsyncSshRoot)
        o.put("sshPassWarned", p.sshPassWarned)
        o.put("ftpFingerprint", p.ftpFingerprint)
        o.put("sources", JSONArray(p.sources))
        o.put("destination", p.destination)
        o.put("options", JSONArray(p.options))
        o.put("optionsSet", p.optionsSet)
        o.put("filters", JSONArray(p.filters))
        o.put("trashDir", p.trashDir)
        o.put("deleteWarned", p.deleteWarned)
        o.put("schedEnabled", p.schedEnabled)
        o.put("schedOwn", p.schedOwn)
        o.put("schedRows", p.schedRows)
        o.put("active", p.active)
        o.put("lastStatus", p.lastStatus)
        o.put("lastRun", p.lastRun)
        o.put("lastOk", p.lastOk)
        o.put("lastStopped", p.lastStopped)
        o.put("lastOkRun", p.lastOkRun)
        o.put("lastFiles", p.lastFiles)
        o.put("lastDeleted", p.lastDeleted)
        o.put("lastBytes", p.lastBytes)
        o.put("linkLeaderId", p.linkLeaderId)
        o.put("runAfterLeader", p.runAfterLeader)
        o.put("lastOkDest", p.lastOkDest)
        o.put("encrypt", p.encrypt)
        o.put("deletePlain", p.deletePlain)
        o.put("plainWarn", p.plainWarn)
        o.put("plainDeleted", p.plainDeleted)
        val sl = JSONObject()
        for ((k, v) in p.slots) sl.put(k, v.toJson())
        o.put("slots", sl)
        return o
    }

        fun fromJson(o: JSONObject): Profile = Profile(
            id = o.optString("id"),
            name = o.optString("name"),
            direction = o.optString("direction", Direction.TO_SERVER),
            network = o.optString("network", Network.LAN),
            host = o.optString("host"),
            port = o.optInt("port", 873),
            rsyncUser = o.optString("rsyncUser"),
            rsyncAuth = o.optString("rsyncAuth", RsyncAuth.LOGIN),
            protocol = o.optString("protocol", Protocol.DAEMON),
            ftpUser = o.optString("ftpUser"),
            ftpPort = o.optInt("ftpPort", 21),
            ftpsPort = if (o.has("ftpsPort")) o.optInt("ftpsPort", 21) else o.optInt("ftpPort", 21),
            ftpSecure = o.optBoolean("ftpSecure", true),
            ftpCompatTls = o.optBoolean("ftpCompatTls", false),
            smbPort = o.optInt("smbPort", 445),
            smbDomain = o.optString("smbDomain", ""),
            access = o.optString("access", if (o.optBoolean("ftpSecure", true)) Access.FTPS else Access.FTP),
            sshPort = o.optInt("sshPort", 22),
            sshUser = o.optString("sshUser", ""),
            sshAuth = o.optString("sshAuth", SshAuth.KEY),
            sshKeyId = o.optString("sshKeyId", ""),
            sshRsyncPath = o.optString("sshRsyncPath", "rsync"),
            sshRoot = o.optString("sshRoot", "/"),
            rsyncSshUseBrowseLogin = legacyUseBrowseLogin(o),
            rsyncSshUseBrowseAuth = legacyUseBrowseAuth(o),
            rsyncSshPort = o.optInt("rsyncSshPort", 22),
            rsyncSshUser = o.optString("rsyncSshUser", ""),
            rsyncSshAuth = o.optString("rsyncSshAuth", SshAuth.KEY),
            rsyncSshKeyId = o.optString("rsyncSshKeyId", ""),
            rsyncSshRoot = o.optString("rsyncSshRoot", "/"),
            sshPassWarned = o.optBoolean("sshPassWarned", false),
            ftpFingerprint = o.optString("ftpFingerprint", ""),
            sources = o.optJSONArray("sources").toStringList(),
            destination = o.optString("destination"),
            options = o.optJSONArray("options").toStringList(),
            optionsSet = o.optBoolean("optionsSet", false),
            filters = o.optJSONArray("filters").toStringList(),
            trashDir = o.optString("trashDir", ""),
            deleteWarned = o.optBoolean("deleteWarned", false),
            // Старые профили со своим расписанием считались участвующими в расписании.
            schedEnabled = o.optBoolean("schedEnabled", o.optBoolean("schedOwn", false)),
            schedOwn = o.optBoolean("schedOwn", false),
            schedRows = o.optString("schedRows", ""),
            active = o.optBoolean("active", true),
            lastStatus = o.optString("lastStatus", ""),
            lastRun = o.optLong("lastRun", 0),
            lastOk = o.optBoolean("lastOk", legacyOk(o)),
            lastStopped = o.optBoolean("lastStopped", legacyStopped(o)),
            lastOkRun = o.optLong("lastOkRun", 0),
            lastFiles = o.optInt("lastFiles", -1),
            lastDeleted = o.optInt("lastDeleted", 0),
            lastBytes = o.optLong("lastBytes", -1),
            linkLeaderId = o.optString("linkLeaderId", ""),
            runAfterLeader = o.optBoolean("runAfterLeader", true),
            lastOkDest = o.optString("lastOkDest", ""),
            encrypt = o.optBoolean("encrypt", false),
            deletePlain = o.optBoolean("deletePlain", false),
            plainWarn = o.optBoolean("plainWarn", false),
            plainDeleted = o.optInt("plainDeleted", 0),
            slots = parseSlots(o.optJSONObject("slots"))
        )

        private fun legacyUseBrowseLogin(o: JSONObject): Boolean =
            if (o.has("rsyncSshUseBrowseLogin")) o.optBoolean("rsyncSshUseBrowseLogin", false)
            else o.optBoolean("sshRsyncSame", true)

        private fun legacyUseBrowseAuth(o: JSONObject): Boolean =
            if (o.has("rsyncSshUseBrowseAuth")) o.optBoolean("rsyncSshUseBrowseAuth", true)
            else o.optBoolean("sshRsyncSame", true)

        private fun parseSlots(o: JSONObject?): Map<String, ProfileSlot> {
            if (o == null) return emptyMap()
            val out = LinkedHashMap<String, ProfileSlot>()
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                val v = o.optJSONObject(k) ?: continue
                out[k] = ProfileSlot.fromJson(v)
            }
            return out
        }

        private fun legacyOk(o: JSONObject): Boolean {
            if (o.has("lastRun")) return false
            val s = o.optString("lastStatus", "")
            return s == "Нет изменений" || s.startsWith("Готово")
        }

        private fun legacyStopped(o: JSONObject): Boolean {
            if (o.has("lastRun")) return false
            return o.optString("lastStatus", "") == "Остановлено"
        }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) out.add(optString(i))
        return out
    }
}

internal fun Profile.toJson(): JSONObject = ProfileJson.toJson(this)
