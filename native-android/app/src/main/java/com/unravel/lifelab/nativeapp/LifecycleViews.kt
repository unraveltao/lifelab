package com.unravel.lifelab.nativeapp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

// Wait for all three first emissions before checking a selection retained across rotation.
// The screen and drawer filter this same snapshot, never a list from the previous destination.
@Composable
internal fun <T> lifecycleRows(dao: Any, observe: (String) -> Flow<List<T>>): List<T>? {
    val rows by remember(dao) {
        combine(
            observe(LifecycleState.ACTIVE),
            observe(LifecycleState.ARCHIVED),
            observe(LifecycleState.TRASH),
        ) { active, archived, trash -> active + archived + trash }
    }.collectAsStateWithLifecycle(initialValue = null)
    return rows
}

@Composable
internal fun <T> collectionRows(dao: Any, observe: (String) -> Flow<List<T>>): List<T>? {
    val rows by remember(dao) {
        combine(observe(LifecycleState.ACTIVE), observe(LifecycleState.TRASH)) { active, trash -> active + trash }
    }.collectAsStateWithLifecycle(initialValue = null)
    return rows
}
