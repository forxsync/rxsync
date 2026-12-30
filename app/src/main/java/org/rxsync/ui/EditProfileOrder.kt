package org.rxsync.ui

import android.view.View
import android.view.ViewGroup

/**
 * Порядок блоков редактора профиля. При типе доступа «Rsync (демон)» блок входа в демон
 * (способ входа, порт, логин, пароль) и дополнительные опции rsync стоят выше выбора
 * источника и назначения: сначала настройки подключения, затем папки. В остальных случаях
 * сохраняется обычный порядок разметки.
 */
internal fun EditProfileBlocks.arrangeRsync(rsyncFirst: Boolean) {
    val parent = binding.blockOptions.parent as? ViewGroup ?: return
    val auth = vRsyncAuth ?: binding.stubRsyncAuth
    val opts = binding.blockOptions
    // Подпись «Источники» лежит в строке-обёртке со значком «i» (InfoTipUi) — берём
    // саму строку, а не подпись.
    val source = childIn(parent, binding.labelSource) ?: return
    if (rsyncFirst) {
        // Уже на месте: блок входа и опции — прямо перед выбором источника.
        val at = parent.indexOfChild(source)
        if (auth.parent === parent && opts.parent === parent &&
            parent.indexOfChild(auth) == at - 2 && parent.indexOfChild(opts) == at - 1
        ) return
        parent.removeView(auth)
        parent.removeView(opts)
        parent.addView(auth, at)
        parent.addView(opts, at + 1)
    } else {
        // Обычный порядок: блок входа — после протокола, опции — после блока rsync через SSH.
        val protocol = childIn(parent, binding.blockProtocol) ?: return
        val rssh = childIn(parent, vRssh ?: binding.stubRsyncSsh) ?: return
        if (auth.parent === parent && opts.parent === parent &&
            parent.indexOfChild(auth) == parent.indexOfChild(protocol) + 1 &&
            parent.indexOfChild(opts) == parent.indexOfChild(rssh) + 1
        ) return
        parent.removeView(auth)
        parent.removeView(opts)
        parent.addView(auth, parent.indexOfChild(protocol) + 1)
        parent.addView(opts, parent.indexOfChild(rssh) + 1)
    }
}

/** Самый верхний предок [view], который лежит прямо в [parent] (мимо строк-обёрток). */
private fun childIn(parent: ViewGroup, view: View): View? {
    var v: View = view
    while (true) {
        val p = v.parent
        if (p === parent) return v
        v = p as? View ?: return null
    }
}
