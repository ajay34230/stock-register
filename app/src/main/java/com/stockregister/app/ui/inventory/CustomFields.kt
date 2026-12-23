package com.stockregister.app.ui.inventory

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.stockregister.app.R
import com.stockregister.app.ui.components.Field
import com.stockregister.app.ui.components.isCompact
import org.json.JSONObject

fun readCustom(json: String): List<Pair<String, String>> = runCatching {
    val o = JSONObject(json)
    o.keys().asSequence().map { it to o.getString(it) }.toList()
}.getOrDefault(emptyList())

fun writeCustom(fields: List<Pair<String, String>>): String {
    val o = JSONObject()
    fields.filter { it.first.isNotBlank() && it.second.isNotBlank() }.forEach { o.put(it.first.trim(), it.second.trim()) }
    return o.toString()
}

/** False when [writeCustom] would lose something typed: a value without a name, or a name used twice. */
fun customValid(flat: List<String>): Boolean {
    val filled = flat.chunked(2).filter { it[1].isNotBlank() }.map { it[0].trim() }
    return filled.none { it.isEmpty() } && filled.distinct().size == filled.size
}

/** Editor over the JSON form of custom fields; blank rows are dropped on save. */
@Composable
fun CustomFields(value: List<String>, onChange: (List<String>) -> Unit) {
    // Flat list: name, value, name, value … (saveable without a custom saver).
    for (i in value.indices step 2) {
        fun set(at: Int, text: String) = onChange(value.toMutableList().also { it[at] = text })
        val name = @Composable { modifier: Modifier -> Field(value[i], { set(i, it) }, stringResource(R.string.custom_name), modifier) }
        val text = @Composable { modifier: Modifier -> Field(value[i + 1], { set(i + 1, it) }, stringResource(R.string.custom_value), modifier) }
        if (isCompact()) {
            name(Modifier)
            text(Modifier)
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            name(Modifier.weight(1f))
            text(Modifier.weight(1f))
        }
    }
    if (value.size < 40) TextButton({ onChange(value + listOf("", "")) }) { Text(stringResource(R.string.custom_add)) }
}
