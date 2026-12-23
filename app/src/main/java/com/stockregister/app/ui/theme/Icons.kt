package com.stockregister.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()

val ChevronIcon = icon("chevron", "M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z")
val InIcon = icon("in", "M20,5.41L18.59,4 7,15.59V9H5v10h10v-2H8.41z")
val OutIcon = icon("out", "M9,5v2h6.59L4,18.59 5.41,20 17,8.41V15h2V5z")
