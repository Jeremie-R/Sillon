package com.roberrini.sillon.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** One icon set with one thin line, drawn to match the design. Transport buttons are solid, as there. */
object Ic {
    private fun icon(line: String? = null, fill: String? = null, width: Float = 1.5f): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            val ink = SolidColor(Color.White)
            if (fill != null) addPath(addPathNodes(fill), fill = ink)
            if (line != null) {
                addPath(
                    addPathNodes(line), stroke = ink, strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Down = icon("M5 9l7 7l7 -7", width = 1.8f)
    val Back = icon("M15 5l-7 7l7 7", width = 1.8f)
    val Right = icon("M9.5 6l6 6l-6 6")
    val More = icon(fill = "M12 4a1.5 1.5 0 1 1 0 3a1.5 1.5 0 1 1 0 -3zM12 10.5a1.5 1.5 0 1 1 0 3a1.5 1.5 0 1 1 0 -3zM12 17a1.5 1.5 0 1 1 0 3a1.5 1.5 0 1 1 0 -3z")
    private const val HEART = "M12 20.2C6.2 15.9 3 12.7 3 9.1C3 6.4 5.1 4.4 7.6 4.4C9.4 4.4 11.1 5.4 12 7.1C12.9 5.4 14.6 4.4 16.4 4.4C18.9 4.4 21 6.4 21 9.1C21 12.7 17.8 15.9 12 20.2z"
    val Heart = icon(HEART)
    val HeartFull = icon(HEART, HEART)
    val Play = icon(fill = "M8 5.2v13.6l11 -6.8z")
    val Pause = icon(fill = "M7.6 6h2.9v12h-2.9zM13.5 6h2.9v12h-2.9z")
    val Next = icon(fill = "M6 5.8v12.4l9.6 -6.2zM16.8 5.8h1.7v12.4h-1.7z")
    val Previous = icon(fill = "M18 5.8v12.4l-9.6 -6.2zM5.5 5.8h1.7v12.4h-1.7z")
    val Shuffle = icon("M3 7.5h2.6c1.7 0 2.9 .9 3.8 2.3l3.2 4.6c.9 1.4 2.1 2.1 3.8 2.1h4.2M3 16.5h2.6c1.3 0 2.3 -.5 3.1 -1.4M12.9 8.7c.8 -.8 1.9 -1.2 3.5 -1.2h4.2M18 4.8l2.7 2.7l-2.7 2.7M18 13.8l2.7 2.7l-2.7 2.7")
    val Repeat = icon("M4.5 13.5v-1.8a4.2 4.2 0 0 1 4.2 -4.2h8.8M14.8 4.8l2.7 2.7l-2.7 2.7M19.5 10.5v1.8a4.2 4.2 0 0 1 -4.2 4.2h-8.8M9.2 19.2l-2.7 -2.7l2.7 -2.7")
    val RepeatOne = icon("M4.5 13.5v-1.8a4.2 4.2 0 0 1 4.2 -4.2h8.8M14.8 4.8l2.7 2.7l-2.7 2.7M19.5 10.5v1.8a4.2 4.2 0 0 1 -4.2 4.2h-8.8M9.2 19.2l-2.7 -2.7l2.7 -2.7M11.3 11l1.2 -.8v3.7")
    val Forward30 = icon("M12 4.6a7.8 7.8 0 1 0 7.8 7.8M12 4.6h3.6M12.9 1.8l2.9 2.8l-2.9 2.8M8.1 10.4h2.7l-1.6 1.8a1.5 1.5 0 1 1 -1.3 2.3M14.4 10.3a1.4 1.4 0 0 1 1.4 1.4v1.6a1.4 1.4 0 0 1 -2.8 0v-1.6a1.4 1.4 0 0 1 1.4 -1.4z", width = 1.3f)
    val Back10 = icon("M12 4.6a7.8 7.8 0 1 1 -7.8 7.8M12 4.6h-3.6M11.1 1.8l-2.9 2.8l2.9 2.8M8.7 11.2l1.4 -.9v4.5M14 10.3a1.4 1.4 0 0 1 1.4 1.4v1.6a1.4 1.4 0 0 1 -2.8 0v-1.6a1.4 1.4 0 0 1 1.4 -1.4z", width = 1.3f)
    val Library = icon("M4.5 5v14M9 5v14M13.2 5.6l3.4 -.9l3.6 13.4l-3.4 .9z")
    val Radio = icon("M12 10.6a1.4 1.4 0 1 1 0 2.8a1.4 1.4 0 1 1 0 -2.8zM8.5 8.5a5 5 0 0 0 0 7M15.5 8.5a5 5 0 0 1 0 7M5.6 5.6a9 9 0 0 0 0 12.8M18.4 5.6a9 9 0 0 1 0 12.8")
    val Compass = icon("M12 4a8 8 0 1 1 0 16a8 8 0 1 1 0 -16zM15.2 8.8l-1.9 4.5l-4.5 1.9l1.9 -4.5z")
    val Search = icon("M10.8 4.5a6.3 6.3 0 1 1 0 12.6a6.3 6.3 0 1 1 0 -12.6zM15.4 15.4l4.3 4.3")
    val Close = icon("M6 6l12 12M18 6l-12 12")
    val Check = icon("M5 12.5l4.6 4.6l9.4 -10")
    val Plus = icon("M12 5v14M5 12h14")
    val Download = icon("M12 4.5v10.6M7.6 11l4.4 4.4l4.4 -4.4M5 19.5h14")
    val Drag = icon("M5 9.5h14M5 14.5h14")
    val Trash = icon("M4.5 7h15M9.5 7v-2.3h5v2.3M6.5 7l.9 12.5h9.2l.9 -12.5M10.3 10.8v5M13.7 10.8v5")
    val Edit = icon("M4.5 19.5l.9 -4l10.6 -10.6a1.6 1.6 0 0 1 2.3 0l.8 .8a1.6 1.6 0 0 1 0 2.3l-10.6 10.6zM14 7l3 3")
    val Folder = icon("M3.5 7.2a1.7 1.7 0 0 1 1.7 -1.7h4l2 2.3h7.6a1.7 1.7 0 0 1 1.7 1.7v7.3a1.7 1.7 0 0 1 -1.7 1.7h-13.6a1.7 1.7 0 0 1 -1.7 -1.7z")
    val ListAdd = icon("M4 7h11M4 12h11M4 17h6.5M17.5 13.5v7M14 17h7")
    val PlayNext = icon("M4 7h16M4 12h9M4 17h9", "M16 11.6v7l5 -3.5z")
    val Open = icon("M13.5 5h5.5v5.5M19 5l-8.5 8.5M17 14v3.5a1.5 1.5 0 0 1 -1.5 1.5h-9a1.5 1.5 0 0 1 -1.5 -1.5v-9a1.5 1.5 0 0 1 1.5 -1.5h3.5")
    val Phone = icon("M8.5 3.5h7a1.5 1.5 0 0 1 1.5 1.5v14a1.5 1.5 0 0 1 -1.5 1.5h-7a1.5 1.5 0 0 1 -1.5 -1.5v-14a1.5 1.5 0 0 1 1.5 -1.5zM11 17.6h2")
    val Bluetooth = icon("M7 7.7l10 8.6l-5 4.2v-17l5 4.2l-10 8.6")
    val Headphones = icon("M4.5 15.5v-3a7.5 7.5 0 0 1 15 0v3M4.5 14.5h2.6v5h-1.3a1.3 1.3 0 0 1 -1.3 -1.3zM19.5 14.5h-2.6v5h1.3a1.3 1.3 0 0 0 1.3 -1.3z")
    val Cast = icon("M4 8.5v-1.8a1.5 1.5 0 0 1 1.5 -1.5h13a1.5 1.5 0 0 1 1.5 1.5v10.6a1.5 1.5 0 0 1 -1.5 1.5h-4.7M4 12.2a6.6 6.6 0 0 1 6.6 6.6M4 15.6a3.2 3.2 0 0 1 3.2 3.2M4 18.8h.01")
    val Speaker = icon("M7.5 3.5h9a1.5 1.5 0 0 1 1.5 1.5v14a1.5 1.5 0 0 1 -1.5 1.5h-9a1.5 1.5 0 0 1 -1.5 -1.5v-14a1.5 1.5 0 0 1 1.5 -1.5zM12 11a3.3 3.3 0 1 1 0 6.6a3.3 3.3 0 1 1 0 -6.6zM12 7h.01")
    val Volume = icon("M4.5 9.8v4.4h3l4 3.4v-11.2l-4 3.4zM15 9.3a3.8 3.8 0 0 1 0 5.4M17.5 6.8a7.3 7.3 0 0 1 0 10.4")
    val Settings = icon("M4 7.5h9M17 7.5h3M15 5.5a2 2 0 1 1 0 4a2 2 0 1 1 0 -4zM4 16.5h3M11 16.5h9M9 14.5a2 2 0 1 1 0 4a2 2 0 1 1 0 -4z")
    val Sparkle = icon("M11 4.5l1.7 4.8l4.8 1.7l-4.8 1.7l-1.7 4.8l-1.7 -4.8l-4.8 -1.7l4.8 -1.7zM18 15.5v4M16 17.5h4")
    val Ear = icon("M7.5 10a4.7 4.7 0 0 1 9.4 0c0 3.8 -3.4 4 -3.4 7a2.6 2.6 0 0 1 -5 .9M10 10.2a2.2 2.2 0 0 1 4.4 0c0 1.6 -1.6 1.9 -1.9 3.3")
    val Sort = icon("M7.5 5v14M4.5 16l3 3l3 -3M13 7h7M13 12h5M13 17h3")
    val Image = icon("M5.5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1 -1.5 1.5h-13a1.5 1.5 0 0 1 -1.5 -1.5v-12a1.5 1.5 0 0 1 1.5 -1.5zM4.5 16l4.4 -4.4l4 4l2.6 -2.6l4 4M15.3 8.8h.01")
    val Note = icon("M9.5 17.5v-11l9 -2v11M7 15a2.5 2.5 0 1 1 0 5a2.5 2.5 0 1 1 0 -5zM16 13a2.5 2.5 0 1 1 0 5a2.5 2.5 0 1 1 0 -5z")
}
