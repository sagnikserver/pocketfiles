package com.pocketfiles.explorer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object AppIcons {
    val Download by lazy { glyph("Download", "M10 3h4v9h4l-6 6-6-6h4z M4 18h2v2h12v-2h2v4H4z") }
    val Photo by lazy { glyph("Photo", "M4 3h16q2 0 2 2v14q0 2-2 2H4q-2 0-2-2V5q0-2 2-2z M4 18h16l-5-8-4 5-3-3z M6 8a2 2 0 1 0 4 0a2 2 0 1 0-4 0") }
    val Video by lazy { glyph("Video", "M4 4h16q2 0 2 2v12q0 2-2 2H4q-2 0-2-2V6q0-2 2-2z M10 8v8l6-4z") }
    val Music by lazy { glyph("Music", "M10 4l11-2v14a4 4 0 1 1-2-3.46V7L12 8.3V18a4 4 0 1 1-2-3.46z") }
    val Phone by lazy { glyph("Phone", "M7 1h10q2 0 2 2v18q0 2-2 2H7q-2 0-2-2V3q0-2 2-2z M7 4v15h10V4z M10 20v1h4v-1z") }

    private fun glyph(name: String, data: String) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString(data).toNodes(),
                pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black))
        }.build()


    val Folder: ImageVector by lazy {
        vectorIcon("Folder") {
            moveTo(10f, 4f)
            horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f)
            verticalLineTo(18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
            horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
            verticalLineTo(8f)
            curveTo(22f, 6.9f, 21.1f, 6f, 20f, 6f)
            horizontalLineTo(12f)
            lineTo(10f, 4f)
            close()
        }
    }

    val CreateNewFolder: ImageVector by lazy {
        vectorIcon("CreateNewFolder") {
            moveTo(20f, 6f)
            horizontalLineTo(12f)
            lineTo(10f, 4f)
            horizontalLineTo(4f)
            curveTo(2.89f, 4f, 2.01f, 4.89f, 2.01f, 6f)
            lineTo(2f, 18f)
            curveTo(2f, 19.11f, 2.89f, 20f, 4f, 20f)
            horizontalLineTo(20f)
            curveTo(21.11f, 20f, 22f, 19.11f, 22f, 18f)
            verticalLineTo(8f)
            curveTo(22f, 6.89f, 21.11f, 6f, 20f, 6f)
            close()
            moveTo(19f, 14f)
            horizontalLineTo(16f)
            verticalLineTo(17f)
            horizontalLineTo(14f)
            verticalLineTo(14f)
            horizontalLineTo(11f)
            verticalLineTo(12f)
            horizontalLineTo(14f)
            verticalLineTo(9f)
            horizontalLineTo(16f)
            verticalLineTo(12f)
            horizontalLineTo(19f)
            verticalLineTo(14f)
            close()
        }
    }

    val InsertDriveFile: ImageVector by lazy {
        vectorIcon("InsertDriveFile") {
            moveTo(6f, 2f)
            curveTo(4.9f, 2f, 4.01f, 2.9f, 4.01f, 4f)
            lineTo(4f, 20f)
            curveTo(4f, 21.1f, 4.89f, 22f, 5.99f, 22f)
            horizontalLineTo(18f)
            curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f)
            verticalLineTo(8f)
            lineTo(14f, 2f)
            horizontalLineTo(6f)
            close()
            moveTo(13f, 9f)
            verticalLineTo(3.5f)
            lineTo(18.5f, 9f)
            horizontalLineTo(13f)
            close()
        }
    }

    val FolderZip: ImageVector by lazy {
        vectorIcon("FolderZip") {
            moveTo(20f, 6f)
            horizontalLineTo(12f)
            lineTo(10f, 4f)
            horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2.01f, 4.9f, 2.01f, 6f)
            lineTo(2f, 18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
            horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
            verticalLineTo(8f)
            curveTo(22f, 6.9f, 21.1f, 6f, 20f, 6f)
            close()
            moveTo(18f, 12f)
            horizontalLineTo(16f)
            verticalLineTo(14f)
            horizontalLineTo(18f)
            verticalLineTo(16f)
            horizontalLineTo(16f)
            verticalLineTo(18f)
            horizontalLineTo(14f)
            verticalLineTo(16f)
            horizontalLineTo(16f)
            verticalLineTo(14f)
            horizontalLineTo(14f)
            verticalLineTo(12f)
            horizontalLineTo(16f)
            verticalLineTo(10f)
            horizontalLineTo(14f)
            verticalLineTo(8f)
            horizontalLineTo(16f)
            verticalLineTo(10f)
            horizontalLineTo(18f)
            verticalLineTo(12f)
            close()
        }
    }

    val Sort: ImageVector by lazy {
        vectorIcon("Sort") {
            moveTo(3f, 18f)
            horizontalLineTo(9f)
            verticalLineTo(16f)
            horizontalLineTo(3f)
            verticalLineTo(18f)
            close()
            moveTo(3f, 6f)
            verticalLineTo(8f)
            horizontalLineTo(21f)
            verticalLineTo(6f)
            horizontalLineTo(3f)
            close()
            moveTo(3f, 13f)
            horizontalLineTo(15f)
            verticalLineTo(11f)
            horizontalLineTo(3f)
            verticalLineTo(13f)
            close()
        }
    }

    val ContentCopy: ImageVector by lazy {
        vectorIcon("ContentCopy") {
            moveTo(16f, 1f)
            horizontalLineTo(4f)
            curveTo(2.9f, 1f, 2f, 1.9f, 2f, 3f)
            verticalLineTo(17f)
            horizontalLineTo(4f)
            verticalLineTo(3f)
            horizontalLineTo(16f)
            verticalLineTo(1f)
            close()
            moveTo(19f, 5f)
            horizontalLineTo(8f)
            curveTo(6.9f, 5f, 6f, 5.9f, 6f, 7f)
            verticalLineTo(21f)
            curveTo(6f, 22.1f, 6.9f, 23f, 8f, 23f)
            horizontalLineTo(19f)
            curveTo(20.1f, 23f, 21f, 22.1f, 21f, 21f)
            verticalLineTo(7f)
            curveTo(21f, 5.9f, 20.1f, 5f, 19f, 5f)
            close()
            moveTo(19f, 21f)
            horizontalLineTo(8f)
            verticalLineTo(7f)
            horizontalLineTo(19f)
            verticalLineTo(21f)
            close()
        }
    }

    val DriveFileMove: ImageVector by lazy {
        vectorIcon("DriveFileMove") {
            moveTo(20f, 6f)
            horizontalLineTo(12f)
            lineTo(10f, 4f)
            horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f)
            verticalLineTo(18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
            horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
            verticalLineTo(8f)
            curveTo(22f, 6.9f, 21.1f, 6f, 20f, 6f)
            close()
            moveTo(14f, 18f)
            verticalLineTo(15f)
            horizontalLineTo(10f)
            verticalLineTo(11f)
            horizontalLineTo(14f)
            verticalLineTo(8f)
            lineTo(19f, 13f)
            lineTo(14f, 18f)
            close()
        }
    }

    val Unarchive: ImageVector by lazy {
        vectorIcon("Unarchive") {
            moveTo(20.55f, 5.22f)
            lineTo(19.15f, 3.55f)
            curveTo(18.88f, 3.21f, 18.47f, 3f, 18f, 3f)
            horizontalLineTo(6f)
            curveTo(5.53f, 3f, 5.12f, 3.21f, 4.85f, 3.55f)
            lineTo(3.45f, 5.22f)
            curveTo(3.17f, 5.57f, 3f, 6.02f, 3f, 6.5f)
            verticalLineTo(19f)
            curveTo(3f, 20.1f, 3.9f, 21f, 5f, 21f)
            horizontalLineTo(19f)
            curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f)
            verticalLineTo(6.5f)
            curveTo(21f, 6.02f, 20.83f, 5.57f, 20.55f, 5.22f)
            close()
            moveTo(12f, 9.5f)
            lineTo(17.5f, 15f)
            horizontalLineTo(14f)
            verticalLineTo(17f)
            horizontalLineTo(10f)
            verticalLineTo(15f)
            horizontalLineTo(6.5f)
            lineTo(12f, 9.5f)
            close()
            moveTo(5.12f, 5f)
            lineTo(5.93f, 4f)
            horizontalLineTo(17.93f)
            lineTo(18.87f, 5f)
            horizontalLineTo(5.12f)
            close()
        }
    }

    val SystemUpdate: ImageVector by lazy {
        vectorIcon("SystemUpdate") {
            moveTo(17f, 1.01f)
            lineTo(7f, 1f)
            curveTo(5.9f, 1f, 5f, 1.9f, 5f, 3f)
            verticalLineTo(21f)
            curveTo(5f, 22.1f, 5.9f, 23f, 7f, 23f)
            horizontalLineTo(17f)
            curveTo(18.1f, 23f, 19f, 22.1f, 19f, 21f)
            verticalLineTo(3f)
            curveTo(19f, 1.9f, 18.1f, 1.01f, 17f, 1.01f)
            close()
            moveTo(17f, 19f)
            horizontalLineTo(7f)
            verticalLineTo(5f)
            horizontalLineTo(17f)
            verticalLineTo(19f)
            close()
            moveTo(16f, 13f)
            horizontalLineTo(13f)
            verticalLineTo(8f)
            horizontalLineTo(11f)
            verticalLineTo(13f)
            horizontalLineTo(8f)
            lineTo(12f, 17f)
            lineTo(16f, 13f)
            close()
        }
    }

    private fun vectorIcon(
        name: String,
        block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit
    ): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = SolidColor(Color.Black),
                pathFillType = PathFillType.NonZero,
                pathBuilder = block
            )
        }.build()
    }
}
