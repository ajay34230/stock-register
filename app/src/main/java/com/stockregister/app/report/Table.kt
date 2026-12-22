package com.stockregister.app.report

/** A report as plain data, shared by the screen and both exporters. */
data class Column(val title: String, val numeric: Boolean = false)

sealed interface Cell {
    data class Text(val value: String) : Cell
    data class Number(val micro: Long) : Cell
}

data class Table(val title: String, val subtitle: List<String>, val columns: List<Column>, val rows: List<List<Cell>>)
