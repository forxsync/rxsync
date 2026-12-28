package org.rxsync.ui

import org.rxsync.app.R

/**
 * Пояснения к настройкам экрана профиля (значок «i» у подписи).
 * Подсказки разделены по блокам: блоки формы лежат в отдельных макетах и раздуваются
 * по требованию (ViewStub), поэтому значки «i» ставятся при раздувании блока.
 */
object ProfileTips {

    /** Поля, которые есть на экране всегда. */
    val FORM: List<InfoTipUi.Tip> = listOf(
        InfoTipUi.Tip(R.id.edit_direction, R.string.tip_edit_direction_title, R.string.tip_edit_direction_text),
        InfoTipUi.Tip(R.id.label_where, R.string.profile_where_title, R.string.tip_label_where_text),
        InfoTipUi.Tip(R.id.label_name, R.string.profile_name_label, R.string.tip_label_name_text),
        InfoTipUi.Tip(R.id.label_host, R.string.profile_host_label, R.string.tip_label_host_text),
        InfoTipUi.Tip(R.id.label_access, R.string.profile_access_label, R.string.tip_label_access_text),
        InfoTipUi.Tip(R.id.ftp_compat, R.string.tip_ftp_compat_title, R.string.tip_ftp_compat_text),
        InfoTipUi.Tip(R.id.label_source, R.string.profile_source_label, R.string.tip_label_source_text),
        InfoTipUi.Tip(R.id.label_dest, R.string.profile_dest_label, R.string.tip_label_dest_text),
        InfoTipUi.Tip(R.id.label_protocol, R.string.profile_protocol_label, R.string.tip_label_protocol_text),
        InfoTipUi.Tip(R.id.label_schedule, R.string.profile_schedule_title, R.string.tip_label_schedule_text),
        InfoTipUi.Tip(R.id.label_transit, R.string.profile_transit_title, R.string.tip_label_transit_text)
    )

    /** Блок FTP/FTPS. */
    val FTP: List<InfoTipUi.Tip> = listOf(
        InfoTipUi.Tip(R.id.label_ftp_port, R.string.tip_label_ftp_port_title, R.string.tip_label_ftp_port_text),
        InfoTipUi.Tip(R.id.label_ftp_user, R.string.tip_label_ftp_user_title, R.string.tip_label_ftp_user_text),
        InfoTipUi.Tip(R.id.label_ftp_pass, R.string.tip_label_ftp_pass_title, R.string.tip_label_ftp_pass_text)
    )

    /** Блок SSH (SFTP-обзор). */
    val SSH: List<InfoTipUi.Tip> = listOf(
        InfoTipUi.Tip(R.id.label_ssh_port, R.string.tip_label_ssh_port_title, R.string.tip_label_ssh_port_text),
        InfoTipUi.Tip(R.id.label_ssh_user, R.string.tip_label_ssh_user_title, R.string.tip_label_ssh_user_text),
        InfoTipUi.Tip(R.id.label_ssh_auth, R.string.profile_ssh_auth_label, R.string.tip_label_ssh_auth_text),
        InfoTipUi.Tip(R.id.label_ssh_key, R.string.tip_label_ssh_key_title, R.string.tip_label_ssh_key_text),
        InfoTipUi.Tip(R.id.label_ssh_pass, R.string.tip_label_ssh_pass_title, R.string.tip_label_ssh_pass_text)
    )

    /** Блок rsync-демона. */
    val RSYNC: List<InfoTipUi.Tip> = listOf(
        InfoTipUi.Tip(R.id.label_rsync_auth, R.string.profile_rsync_auth_label, R.string.tip_label_rsync_auth_text),
        InfoTipUi.Tip(R.id.label_rsync_port, R.string.tip_label_rsync_port_title, R.string.tip_label_rsync_port_text),
        InfoTipUi.Tip(R.id.label_rsync_user, R.string.tip_label_rsync_user_title, R.string.tip_label_rsync_user_text),
        InfoTipUi.Tip(R.id.label_rsync_pass, R.string.tip_label_rsync_pass_title, R.string.tip_label_rsync_pass_text)
    )

    /** Блок rsync через SSH. */
    val RSSH: List<InfoTipUi.Tip> = listOf(
        InfoTipUi.Tip(R.id.rsync_browse_login, R.string.tip_rsync_browse_login_title, R.string.tip_rsync_browse_login_text),
        InfoTipUi.Tip(R.id.rsync_browse_auth, R.string.tip_rsync_browse_auth_title, R.string.tip_rsync_browse_auth_text),
        InfoTipUi.Tip(R.id.label_rssh_port, R.string.tip_label_rssh_port_title, R.string.tip_label_rssh_port_text),
        InfoTipUi.Tip(R.id.label_rssh_user, R.string.profile_rssh_user_label, R.string.tip_label_rssh_user_text),
        InfoTipUi.Tip(R.id.label_rssh_auth, R.string.profile_rssh_auth_label, R.string.tip_label_rssh_auth_text),
        InfoTipUi.Tip(R.id.label_rssh_key, R.string.tip_label_rssh_key_title, R.string.tip_label_rssh_key_text),
        InfoTipUi.Tip(R.id.label_rssh_pass, R.string.tip_label_rssh_pass_title, R.string.tip_label_rssh_pass_text)
    )

    /** Все подсказки экрана профиля (для проверок и перечисления). */
    val ALL: List<InfoTipUi.Tip> = FORM + FTP + SSH + RSYNC + RSSH
}
