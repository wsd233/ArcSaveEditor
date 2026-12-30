package moe.wsd.arcsave.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.icon.COUIIcons

// 自己改的 ListViewFill 图标
val COUIIcons.ListViewFill: ImageVector
    get() {
        _listViewFill?.let {
            return it
        }
        return ImageVector.Builder(
                name = "ListViewFill",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                addPath(
                    pathData =
                        addPathNodes(
                            "M3,18.333C3,19.267 3,19.733 3.182,20.09" +
                                "C3.341,20.404 3.596,20.659 3.91,20.818" +
                                "C4.267,21 4.733,21 5.667,21L18.333,21" +
                                "C19.267,21 19.733,21 20.09,20.818" +
                                "C20.404,20.659 20.659,20.404 20.818,20.09" +
                                "C21,19.733 21,19.267 21,18.333V16.667" +
                                "C21,15.733 21,15.267 20.818,14.91" +
                                "C20.659,14.596 20.404,14.341 20.09,14.182" +
                                "C19.733,14 19.267,14 18.333,14L5.667,14" +
                                "C4.733,14 4.267,14 3.91,14.182" +
                                "C3.596,14.341 3.341,14.596 3.182,14.91" +
                                "C3,15.267 3,15.733 3,16.667V18.333Z"
                        ),
                    fill = SolidColor(Color.Black),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.4f,
                    strokeLineCap = StrokeCap.Butt,
                    strokeLineJoin = StrokeJoin.Round,
                )
                addPath(
                    pathData =
                        addPathNodes(
                            "M3,7.333C3,8.267 3,8.733 3.182,9.09" +
                                "C3.341,9.404 3.596,9.659 3.91,9.818C4.267,10 4.733,10 5.667,10" +
                                "L18.333,10C19.267,10 19.733,10 20.09,9.818" +
                                "C20.404,9.659 20.659,9.404 20.818,9.09" +
                                "C21,8.733 21,8.267 21,7.333V5.667" +
                                "C21,4.733 21,4.267 20.818,3.91" +
                                "C20.659,3.596 20.404,3.341 20.09,3.182" +
                                "C19.733,3 19.267,3 18.333,3L5.667,3C4.733,3 4.267,3 3.91,3.182" +
                                "C3.596,3.341 3.341,3.596 3.182,3.91C3,4.267 3,4.733 3,5.667" +
                                "L3,7.333Z"
                        ),
                    fill = SolidColor(Color.Black),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.4f,
                    strokeLineCap = StrokeCap.Butt,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
            .build()
            .also { _listViewFill = it }
    }

private var _listViewFill: ImageVector? = null
