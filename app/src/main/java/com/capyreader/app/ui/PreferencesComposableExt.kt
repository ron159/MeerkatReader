package com.capyreader.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jocmp.capy.preferences.Preference

@Composable
fun <T> Preference<T>.collectChangesWithDefault(): State<T> {
    val flow = remember(this) { changes() }
    val initial = remember(this) { defaultValue() }
    return flow.collectAsStateWithLifecycle(initialValue = initial)
}

@Composable
fun <T> Preference<T>.collectChangesWithDefault(initial: T): State<T> {
    val flow = remember(this) { changes() }
    return flow.collectAsStateWithLifecycle(initialValue = initial)
}

@Composable
fun <T> Preference<T>.collectChangesWithCurrent(): State<T> {
    val flow = remember(this) { changes() }
    val initial = remember(this) { get() }
    return flow.collectAsStateWithLifecycle(initialValue = initial)
}

@Composable
fun <T> Preference<T>.collectChangesWithCurrent(initial: T): State<T> {
    val flow = remember(this) { changes() }
    return flow.collectAsStateWithLifecycle(initialValue = initial)
}
