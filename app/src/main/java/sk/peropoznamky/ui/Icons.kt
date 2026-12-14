package sk.peropoznamky.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Vlastné ikony, ktoré v knižnici Material nie sú. */
object AppIcons {
    val Eraser: ImageVector by lazy {
        ImageVector.Builder("Eraser", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                // otočená gumová kocka
                moveTo(15.1f, 3.6f)
                lineTo(21.0f, 9.5f)
                curveTo(21.6f, 10.1f, 21.6f, 11.0f, 21.0f, 11.6f)
                lineTo(12.6f, 20.0f)
                horizontalLineTo(20f)
                verticalLineTo(22f)
                horizontalLineTo(8.4f)
                lineTo(3.0f, 16.6f)
                curveTo(2.4f, 16.0f, 2.4f, 15.1f, 3.0f, 14.5f)
                lineTo(13.0f, 3.6f)
                curveTo(13.6f, 3.0f, 14.5f, 3.0f, 15.1f, 3.6f)
                close()
                moveTo(9.2f, 20.0f)
                horizontalLineTo(9.8f)
                lineTo(13.3f, 16.5f)
                lineTo(8.6f, 11.8f)
                lineTo(4.4f, 15.6f)
                close()
            }
        }.build()
    }
}
