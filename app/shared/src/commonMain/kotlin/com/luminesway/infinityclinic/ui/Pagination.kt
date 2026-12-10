package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/*
 * Reusable pagination for any list:
 *
 *     val pagination = rememberPagination(items, pageSize = 10)
 *     pagination.pageItems.forEach { Row(it) }
 *     PaginationBar(pagination)
 */

/** One page of a list: [page] is 0-based, rows are [from] until [to]. */
data class PageInfo(val page: Int, val pageCount: Int, val from: Int, val to: Int)

/** Clamps [page] to the pages that exist; an empty list still has one (empty) page. */
fun pageInfo(total: Int, page: Int, size: Int): PageInfo {
    val pageCount = maxOf(1, (total + size - 1) / size)
    val current = page.coerceIn(0, pageCount - 1)
    val from = current * size
    return PageInfo(current, pageCount, from, minOf(from + size, total))
}

/**
 * Page the user typed (1-based text) as a 0-based page. Beyond the last page, or too large to parse,
 * goes to the last page; 0 goes to the first. Blank or non-numeric input returns null (keep the current page).
 */
fun pageFromInput(text: String, pageCount: Int): Int? {
    val digits = text.trim()
    if (digits.isEmpty() || !digits.all { it.isDigit() }) return null
    val number = digits.toIntOrNull() ?: return pageCount - 1
    return (number - 1).coerceIn(0, pageCount - 1)
}

/** Current page of [items]. Create it with [rememberPagination]; [goTo] clamps to the pages that exist. */
@Stable
class Pagination<T>(val items: List<T>, val pageSize: Int) {
    private var requested by mutableStateOf(0)

    val info: PageInfo get() = pageInfo(items.size, requested, pageSize)
    val pageItems: List<T> get() = info.let { items.subList(it.from, it.to) }

    /** The bar only appears once the list fills a whole page; shorter lists don't need it. */
    val showsBar: Boolean get() = items.size >= pageSize

    fun goTo(page: Int) { requested = page }
}

/** Remembers the current page; it goes back to the first page when [items] or [pageSize] change. */
@Composable
fun <T> rememberPagination(items: List<T>, pageSize: Int): Pagination<T> =
    remember(items, pageSize) { Pagination(items, pageSize) }

/**
 * Pagination footer for any paged list: "Mostrando 1–5 de 12 registros", an editable page number and prev/next.
 * Pair it with [rememberPagination].
 */
@Composable
fun PaginationBar(pagination: Pagination<*>, modifier: Modifier = Modifier) {
    val info = pagination.info
    val total = pagination.items.size
    val onPageChange = pagination::goTo
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (!pagination.showsBar) return
    Column(modifier.fillMaxWidth()) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Res.string.pagination_range, if (total == 0) 0 else info.from + 1, info.to, total),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
            modifier = Modifier.weight(1f),
        )
        Text(stringResource(Res.string.pagination_page), style = MaterialTheme.typography.bodySmall, color = muted)
        Spacer(Modifier.width(6.dp))
        PageField(info, onPageChange)
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(Res.string.pagination_of, info.pageCount),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = { onPageChange(info.page - 1) }, enabled = info.page > 0) {
            Icon(painterResource(Res.drawable.ic_chevron_left), stringResource(Res.string.pagination_prev))
        }
        IconButton(onClick = { onPageChange(info.page + 1) }, enabled = info.page < info.pageCount - 1) {
            Icon(painterResource(Res.drawable.ic_chevron_right), stringResource(Res.string.pagination_next))
        }
    }
    }
}

/** Small numeric field: type a page and press Enter (or leave the field) to go there. */
@Composable
private fun PageField(info: PageInfo, onPageChange: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val current = (info.page + 1).toString()
    var text by remember(info.page) { mutableStateOf(current) }
    val commit = {
        val target = pageFromInput(text, info.pageCount)
        if (target != null && target != info.page) onPageChange(target) else text = current
    }
    val label = stringResource(Res.string.pagination_go_to)
    BasicTextField(
        value = text,
        onValueChange = { value -> text = value.filter { it.isDigit() }.take(6) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { commit() }),
        modifier = Modifier
            .width(44.dp)
            .heightIn(min = 48.dp) // the target; the drawn field stays compact inside it
            .semantics { contentDescription = label }
            .onFocusChanged { if (!it.isFocused) commit() }
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Enter && event.type == KeyEventType.KeyDown) { commit(); true } else false
            },
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceContainerLowest, MaterialTheme.shapes.small)
                        .border(1.dp, colors.outline, MaterialTheme.shapes.small)
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) { inner() }
            }
        },
    )
}

