package org.rxsync.app

import android.app.Application
import java.util.Locale
import org.rxsync.data.ProfileStore
import org.rxsync.net.FtpTls
import org.rxsync.ui.Lang
import org.rxsync.ui.LangPick
import org.rxsync.ui.Str

/**
 * Приложение целиком. Нужно, чтобы язык и строки для фона ([Str]) были готовы до
 * первого экрана: будильник и служба синхронизации могут поднять процесс, не открывая
 * Activity (после перезагрузки, по расписанию, после обновления).
 */
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        Str.remember(this)
        Locale.setDefault(LangPick.localeOf(Lang.active(this)))
        // «Режим совместимости» FTPS (TLS 1.0/1.1): BCJSSE читает послабления один раз
        // при загрузке классов и не умеет разрешать их отдельному сокету, поэтому включаем
        // их при каждом запуске — галочка в профиле тогда действует сразу, без перезапуска.
        // Современные подключения по-прежнему предлагают только TLS 1.3/1.2 (FtpTls.MODERN).
        ProfileStore.init(this)
        FtpTls.ensureLegacy()
    }
}
