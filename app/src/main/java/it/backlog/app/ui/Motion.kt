package it.backlog.app.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Il movimento dell'app, in un posto solo: stesse curve e stesse durate ovunque. Se sul telefono le animazioni sono
 * spente (impostazioni di Android), qui non c'è niente da fare: Compose le salta da solo.
 */
private val OUT = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val IN = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
private const val LONG = 380
private const val SHORT = 160

/** Si entra in una schermata: arriva da destra di poco, mentre quella di prima arretra. Tornando indietro, il contrario. */
object Nav {
    val enter: EnterTransition = slideInHorizontally(tween(LONG, easing = OUT)) { it / 7 } + fadeIn(tween(LONG - SHORT, 60))
    val exit: ExitTransition = slideOutHorizontally(tween(LONG, easing = OUT)) { -it / 14 } + fadeOut(tween(SHORT, easing = IN))
    val popEnter: EnterTransition = slideInHorizontally(tween(LONG, easing = OUT)) { -it / 14 } + fadeIn(tween(LONG - SHORT, 40))
    val popExit: ExitTransition = slideOutHorizontally(tween(LONG, easing = OUT)) { it / 7 } + fadeOut(tween(SHORT, easing = IN))
    /** Tra le sezioni in basso non c'è un prima e un dopo: una sfuma e l'altra cresce appena. */
    val tabIn: EnterTransition = fadeIn(tween(240, 70)) + scaleIn(tween(300, 70, OUT), initialScale = 0.97f)
    val tabOut: ExitTransition = fadeOut(tween(90))
    /** Una finestra che si apre dal basso o dal centro. */
    val popIn: EnterTransition = fadeIn(tween(200)) + scaleIn(spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow), initialScale = 0.9f)
    val popOut: ExitTransition = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.95f)
}

// ---------------------------------------------------------------- la copertina che "vola" da una schermata all'altra
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalScreen = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Lo stesso elemento in due schermate (stessa [key]): passando dall'una all'altra si sposta e si ridimensiona. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.shared(key: String?): Modifier {
    val s = LocalShared.current; val v = LocalScreen.current
    if (key == null || s == null || v == null) return this
    val self = this
    return with(s) { self.sharedElement(rememberSharedContentState(key), v, boundsTransform = BoundsTransform { _, _ -> spring(0.86f, 380f) }) }
}

// ---------------------------------------------------------------- tocco
/** Toccabile: cede appena sotto il dito e torna su come una molla; l'onda resta dentro gli angoli arrotondati. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tap(shape: Shape = RoundedCornerShape(16.dp), enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val k by animateFloatAsState(if (down) 0.965f else 1f, spring(0.55f, 700f), label = "tocco")
    graphicsLayer { scaleX = k; scaleY = k }.clip(shape).combinedClickable(src, ripple(), enabled = enabled, onLongClick = onLongClick, onClick = onClick)
}

/** Compare salendo di poco; [i] è il posto nella pagina: ogni riquadro parte un attimo dopo il precedente. Una volta sola. */
fun Modifier.appear(i: Int = 0): Modifier = composed {
    var seen by rememberSaveable { mutableStateOf(false) }
    val a = remember { Animatable(if (seen) 1f else 0f) }
    LaunchedEffect(Unit) { if (!seen) { a.animateTo(1f, tween(420, (i * 45).coerceAtMost(270), OUT)); seen = true } }
    val dy = with(LocalDensity.current) { 18.dp.toPx() }
    graphicsLayer { alpha = a.value; translationY = (1 - a.value) * dy }
}

// ---------------------------------------------------------------- avanzamento
/** Barra di avanzamento che si riempie in modo morbido, anche la prima volta che si vede. */
@Composable
fun Bar(progress: Float, modifier: Modifier = Modifier, height: Dp = 6.dp, color: Color = MaterialTheme.colorScheme.primary, track: Color = MaterialTheme.colorScheme.surfaceContainerHighest) {
    val p = grow(progress.takeIf { !it.isNaN() }?.coerceIn(0f, 1f) ?: 0f)
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(99.dp)).background(track)) {
        Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(RoundedCornerShape(99.dp)).background(color))
    }
}

/** Un numero che parte da zero la prima volta e poi segue i cambiamenti. */
@Composable
fun grow(target: Float): Float {
    var on by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { on = true }
    val v by animateFloatAsState(if (on) target else 0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessVeryLow), label = "cresce")
    return v
}

// ---------------------------------------------------------------- icone che mancano nel set di base
object Icone {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black)).build()
    val Foto: ImageVector by lazy { icon("foto", "M9,2L7.17,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,8.8a3.2,3.2 0,1 0,0 6.4,3.2 3.2,0 0,0 0,-6.4z") }
}
