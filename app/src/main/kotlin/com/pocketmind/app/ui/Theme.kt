package com.pocketmind.app.ui

import android.app.ActivityManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.pocketmind.app.R

/** The whole look lives in this file and in res/values/colors.xml. */
object Look {
    val ink @Composable get() = colorResource(R.color.pm_ink)
    val inkSoft @Composable get() = colorResource(R.color.pm_ink_secondary)
    val action @Composable get() = colorResource(R.color.pm_action)
    val onAction @Composable get() = colorResource(R.color.pm_on_action)
    val mind @Composable get() = colorResource(R.color.pm_mind)

    private fun figtree(weight: FontWeight) =
        Font(R.font.figtree, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    private val family = FontFamily(figtree(FontWeight.Normal), figtree(FontWeight.Medium), figtree(FontWeight.SemiBold))

    val title = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, letterSpacing = (-0.02).em, lineHeight = 38.sp)
    val heading = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = (-0.01).em)
    val cardTitle = TextStyle(fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
    val body = TextStyle(fontFamily = family, fontSize = 17.sp, lineHeight = 1.45.em)
    val label = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 1.35.em)

    val card = RoundedCornerShape(26.dp)
    val round = RoundedCornerShape(percent = 50)
    val fromUser = RoundedCornerShape(24.dp, 24.dp, 8.dp, 24.dp)
    val fromAgent = RoundedCornerShape(24.dp, 24.dp, 24.dp, 8.dp)
}

enum class Glass { BLUR, TINT, SOLID }

val LocalGlass = staticCompositionLocalOf { Glass.TINT }

/** What is behind the glass bars, kept so that they can blur it. */
class Backdrop(val layer: GraphicsLayer)

@Composable
fun rememberBackdrop(): Backdrop? = if (LocalGlass.current == Glass.BLUR) Backdrop(rememberGraphicsLayer()) else null

/** Put this on the content that scrolls under a glass bar. */
fun Modifier.behindGlass(backdrop: Backdrop?): Modifier = if (backdrop == null) this else drawWithContent {
    backdrop.layer.record { this@drawWithContent.drawContent() }
    drawLayer(backdrop.layer)
}

@Composable
fun Modifier.glass(shape: Shape, backdrop: Backdrop? = null): Modifier {
    val style = LocalGlass.current
    val fill = colorResource(
        when {
            backdrop != null -> R.color.pm_glass_blur
            style == Glass.SOLID -> R.color.pm_glass_solid
            else -> R.color.pm_glass_tint
        },
    )
    val edge = colorResource(R.color.pm_glass_edge)
    var at by remember { mutableStateOf(Offset.Zero) }
    val blurred = if (backdrop != null) rememberGraphicsLayer() else null
    val shadowed = shadow(10.dp, shape, ambientColor = Look.ink.copy(alpha = 0.25f), spotColor = Look.ink.copy(alpha = 0.18f)).clip(shape)
    val filled = if (backdrop == null || blurred == null) shadowed.background(fill)
    else shadowed.onGloballyPositioned { at = it.positionInRoot() }.drawBehind {
        val radius = 24.dp.toPx()
        blurred.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
        blurred.record { translate(-at.x, -at.y) { drawLayer(backdrop.layer) } }
        drawLayer(blurred)
        drawRect(fill)
    }
    return filled.border(1.dp, edge, shape)
}

@Composable
fun PocketMindTheme(glass: Glass? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val style = glass ?: remember {
        val lowMemory = context.getSystemService(ActivityManager::class.java).isLowRamDevice
        val saving = context.getSystemService(PowerManager::class.java).isPowerSaveMode
        when {
            lowMemory -> Glass.SOLID
            Build.VERSION.SDK_INT >= 31 && !saving -> Glass.BLUR
            else -> Glass.TINT
        }
    }
    CompositionLocalProvider(LocalGlass provides style, LocalContentColor provides Look.ink, LocalTextStyle provides Look.body, content = content)
}

/** The screen's background, with one soft glow. */
@Composable
fun Ground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val top = colorResource(R.color.pm_ground_top)
    val bottom = colorResource(R.color.pm_ground_bottom)
    val mind = Look.mind
    Box(
        modifier.fillMaxSize().drawBehind {
            drawRect(Brush.verticalGradient(listOf(top, bottom)))
            val center = Offset(size.width * 0.86f, size.height * 0.1f)
            drawRect(Brush.radialGradient(listOf(mind.copy(alpha = 0.55f), mind.copy(alpha = 0f)), center, size.width * 0.5f))
        },
        content = content,
    )
}
