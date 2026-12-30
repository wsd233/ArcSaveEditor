package moe.wsd.arcsave.ui

import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun <T : Any> rememberComputed(vararg inputs: Any?, compute: () -> T): T? {
    val result = remember(*inputs) { mutableStateOf<T?>(null) }
    LaunchedEffect(result) { result.value = withContext(Dispatchers.Default) { compute() } }
    return result.value
}

@Composable
internal fun <T> rememberFiltered(
    entries: List<T>?,
    query: String,
    filter: (List<T>, String) -> List<T>,
): List<T>? {
    if (entries == null) return null
    // 只在同一份列表内保留上次结果，避免连续输入时反复显示加载提示
    var result by remember(entries) {
        mutableStateOf(if (query.isBlank()) entries else null)
    }
    LaunchedEffect(entries, query) {
        result =
            if (query.isBlank()) entries
            else withContext(Dispatchers.Default) { filter(entries, query) }
    }
    return if (query.isBlank()) entries else result
}
