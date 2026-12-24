package org.rxsync.ui

import android.content.Context
import android.view.View
import org.rxsync.data.Diag

/**
 * Всплывающие окна, которые после показа получают тень текста из темы приложения
 * (как и текст на экранах). Замена обычному AlertDialog.Builder.
 */
class ThemedDialog {
    class Builder(ctx: Context) : android.app.AlertDialog.Builder(ctx) {
        override fun show(): android.app.AlertDialog {
            val d = super.show()
            ThemedDialog.applyTo(d)
            return d
        }

        override fun create(): android.app.AlertDialog {
            val d = super.create()
            d.setOnShowListener { ThemedDialog.applyTo(d) }
            return d
        }
    }

    companion object {
        /** Фон окна по теме карточек, перекраска надписей и тень текста (после показа). */
        fun applyTo(dialog: android.app.AlertDialog) {
            try {
                val density = dialog.context.resources.displayMetrics.density
                dialog.window?.setBackgroundDrawable(AppTheme.dialogBackground(density))
                val decor = dialog.window?.decorView ?: return
                AppTheme.applyShadows(decor, density, true)
                // Строки списков в окне (обзор папок, поиск устройств) создаются после показа —
                // красим каждую новую строку по палитре.
                fixLists(decor, density)
            } catch (ignored: Exception) {
                // Оформление окна: сбой окраски работе не мешает.
            }
        }

        /** Списки внутри вида: каждая новая строка получает цвета и тень текста темы. */
        private fun fixLists(v: View, density: Float) {
            if (v is android.widget.ListView) {
                v.setOnHierarchyChangeListener(object : android.view.ViewGroup.OnHierarchyChangeListener {
                    override fun onChildViewAdded(parent: View?, child: View?) {
                        if (child != null) AppTheme.applyShadows(child, density, true)
                    }
                    override fun onChildViewRemoved(parent: View?, child: View?) {}
                })
                for (i in 0 until v.childCount) {
                    AppTheme.applyShadows(v.getChildAt(i), density, true)
                }
            }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) fixLists(v.getChildAt(i), density)
            }
        }

        /** То же для любого экрана/окна. */
        fun applyTo(view: View?, allowed: Boolean = true) {
            if (view == null) return
            try {
                AppTheme.applyShadows(view, view.resources.displayMetrics.density, allowed)
            } catch (ignored: Exception) {
                // Оформление вида: сбой окраски работе не мешает.
            }
        }
    }
}
