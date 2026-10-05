package cn.guoyujie666.music.compose.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val ExpressiveCornerRadius = 12.dp
val ExpressiveConnectionRadius = 8.dp

val ExpressiveSingleShape = RoundedCornerShape(ExpressiveCornerRadius)
val ExpressiveTopShape = RoundedCornerShape(
    topStart = ExpressiveCornerRadius,
    topEnd = ExpressiveCornerRadius,
    bottomStart = ExpressiveConnectionRadius,
    bottomEnd = ExpressiveConnectionRadius
)
val ExpressiveMiddleShape = RoundedCornerShape(ExpressiveConnectionRadius)
val ExpressiveBottomShape = RoundedCornerShape(
    topStart = ExpressiveConnectionRadius,
    topEnd = ExpressiveConnectionRadius,
    bottomStart = ExpressiveCornerRadius,
    bottomEnd = ExpressiveCornerRadius
)

val LxMusicShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(12.dp)
)
