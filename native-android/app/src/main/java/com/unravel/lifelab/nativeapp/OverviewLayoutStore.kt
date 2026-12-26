package com.unravel.lifelab.nativeapp

import android.content.Context

internal class OverviewLayoutStore(context: Context) {
    private val prefs = context.getSharedPreferences("overview_layout", Context.MODE_PRIVATE)

    fun load(): OverviewLayout {
        val order = prefs.getString(KEY_ORDER, null) ?: return OverviewLayoutPolicy.default
        val hidden = prefs.getString(KEY_HIDDEN, null).orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        val persisted = PersistedOverviewLayout(order.split(',').filter { it.isNotBlank() }, hidden)
        return runCatching { OverviewLayoutAdapter.decode(persisted) }.getOrDefault(OverviewLayoutPolicy.default)
    }

    fun save(layout: OverviewLayout): Boolean {
        val persisted = OverviewLayoutAdapter.encode(layout)
        return prefs.edit()
            .putString(KEY_ORDER, persisted.order.joinToString(","))
            .putString(KEY_HIDDEN, persisted.hidden.joinToString(","))
            .commit()
    }

    private companion object {
        const val KEY_ORDER = "order"
        const val KEY_HIDDEN = "hidden"
    }
}
