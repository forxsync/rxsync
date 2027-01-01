package org.rxsync.data

import android.content.Context
import org.rxsync.crypto.KeystoreSecret

class AndroidBackupStore(context: Context) : BackupStore {

    private val ctx: Context = context.applicationContext

    override fun settings(): Backup.Settings = Backup.Settings(
        notificationsEnabled = AppSettings.notificationsEnabled(ctx),
        notificationsSilent = AppSettings.notificationsSilent(ctx),
        showFiles = AppSettings.showFiles(ctx),
        hideHidden = AppSettings.hideHidden(ctx),
        scheduleEnabled = AppSettings.scheduleEnabled(ctx),
        scheduleRows = AppSettings.scheduleRows(ctx),
        wifiOnly = AppSettings.wifiOnly(ctx),
        wifiSsidOnly = AppSettings.wifiSsidOnly(ctx),
        wifiSsids = AppSettings.wifiSsids(ctx)
    )

    override fun saveSettings(s: Backup.Settings) {
        AppSettings.setNotificationsEnabled(ctx, s.notificationsEnabled)
        AppSettings.setNotificationsSilent(ctx, s.notificationsSilent)
        AppSettings.setShowFiles(ctx, s.showFiles)
        AppSettings.setHideHidden(ctx, s.hideHidden)
        AppSettings.setScheduleEnabled(ctx, s.scheduleEnabled)
        AppSettings.setScheduleRows(ctx, s.scheduleRows)
        AppSettings.setWifiOnly(ctx, s.wifiOnly)
        AppSettings.setWifiSsidOnly(ctx, s.wifiSsidOnly)
        AppSettings.setWifiSsids(ctx, s.wifiSsids)
    }

    override fun newProfileId(): String = ProfileStore.newId()

    override fun profiles(): List<Profile> = ProfileStore.all()

    override fun replaceProfiles(list: List<Profile>) = ProfileStore.replaceAll(list)

    override fun addProfiles(list: List<Profile>) = ProfileStore.addAll(list)

    override fun sanitizeLinks() = ProfileStore.sanitizeLinks()

    override fun secret(profileId: String, kind: BackupStore.Secret): CharArray = when (kind) {
        BackupStore.Secret.RSYNC -> Secrets.rsyncPassword(ctx, profileId)
        BackupStore.Secret.FTP -> Secrets.ftpPassword(ctx, profileId)
        BackupStore.Secret.SMB -> Secrets.smbPassword(ctx, profileId)
        BackupStore.Secret.SSH -> Secrets.sshPassword(ctx, profileId)
        BackupStore.Secret.RSYNC_SSH -> Secrets.rsyncSshPassword(ctx, profileId)
        BackupStore.Secret.ENC -> Secrets.encPassword(ctx, profileId)
    }

    override fun setSecret(profileId: String, kind: BackupStore.Secret, value: CharArray) {
        when (kind) {
            BackupStore.Secret.RSYNC -> Secrets.setRsyncPassword(ctx, profileId, value)
            BackupStore.Secret.FTP -> Secrets.setFtpPassword(ctx, profileId, value)
            BackupStore.Secret.SMB -> Secrets.setSmbPassword(ctx, profileId, value)
            BackupStore.Secret.SSH -> Secrets.setSshPassword(ctx, profileId, value)
            BackupStore.Secret.RSYNC_SSH -> Secrets.setRsyncSshPassword(ctx, profileId, value)
            BackupStore.Secret.ENC -> Secrets.setEncPassword(ctx, profileId, value)
        }
    }

    override fun encKey(profileId: String): ByteArray = Secrets.encKey(ctx, profileId)

    override fun setEncKey(profileId: String, key: ByteArray) = Secrets.setEncKey(ctx, profileId, key)

    override fun removeProfileData(profileId: String) {
        Secrets.remove(ctx, profileId)
        org.rxsync.sync.ProfileData.purge(ctx, profileId)
    }

    override fun keyPassphrase(keyId: String): CharArray = Secrets.keyPassphrase(ctx, keyId)

    override fun setKeyPassphrase(keyId: String, value: CharArray) =
        Secrets.setKeyPassphrase(ctx, keyId, value)

    override fun knownHosts(): List<SshKnownHosts.Entry> = SshKnownHosts.all(ctx)

    override fun replaceKnownHosts(list: List<SshKnownHosts.Entry>) =
        SshKnownHosts.replaceAll(ctx, list)

    override fun mergeKnownHosts(list: List<SshKnownHosts.Entry>) =
        SshKnownHosts.mergeMissing(ctx, list)

    override fun sshKeys(): List<SshKey> = SshKeys.all(ctx)

    override fun sshKey(id: String): SshKey? = SshKeys.get(ctx, id)

    override fun findSshKey(fingerprint: String): SshKey? = SshKeys.findByFingerprint(ctx, fingerprint)

    override fun saveSshKey(key: SshKey) = SshKeys.save(ctx, key)

    override fun privateKeyPem(key: SshKey): String? = SshKeys.privatePem(ctx, key)

    override fun sealPrivateKey(pem: String, keyId: String): String =
        KeystoreSecret.seal(pem.toCharArray(), "sshkey:" + keyId)
}
