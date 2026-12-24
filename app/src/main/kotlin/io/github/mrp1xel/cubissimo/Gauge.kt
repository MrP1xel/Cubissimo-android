package io.github.mrp1xel.cubissimo

import android.animation.ValueAnimator
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val SMOOTH = 250          // durées en ms
const val RING = 600

/** Score de mélange : verdict, pourcentage, et jauge avec un repère au seuil qui débloque le chrono. */
@Composable
fun Gauge(mix: MixUi) {
    val (ink, fill) = when (mix.tone) {
        Tone.GREEN -> colors.good to colors.goodBar
        Tone.ORANGE -> colors.warn to colors.warnBar
        Tone.RED -> colors.bad to colors.badBar
    }
    val shown by animateFloatAsState(mix.score / 100f, tween(SMOOTH))
    val color by animateColorAsState(fill, tween(SMOOTH))
    val track = colors.line
    val mark = colors.text
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text("MÉLANGE", color = colors.dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(mix.verdict, color = if (mix.active) ink else colors.dim, fontSize = 14.sp)
        }
        Text(
            "${mix.score} %", color = if (mix.active) ink else colors.dim, maxLines = 1,
            style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
        )
    }
    Canvas(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).height(22.dp).semantics {
            contentDescription = "Score de mélange"
            progressBarRangeInfo = ProgressBarRangeInfo(mix.score.toFloat(), 0f..100f)
        },
    ) {
        val thick = 12.dp.toPx()
        val length = size.width - thick
        fun bar(color: Color, part: Float) = drawLine(
            color, Offset(thick / 2, center.y), Offset(thick / 2 + length * part, center.y), thick, StrokeCap.Round,
        )
        bar(track, 1f)
        if (shown > 0) bar(color, shown)
        val width = 3.dp.toPx()
        drawRect(mark, Offset(thick / 2 + length * Mix.UNLOCK / 100 - width / 2, 0f), Size(width, size.height))
    }
}

/** Anneau qui se propage une fois quand unlocked devient vrai ; rien si l'écran s'ouvre alors qu'il l'est déjà. */
@Composable
fun Modifier.ring(unlocked: Boolean, color: Color): Modifier {
    val t = remember { Animatable(1f) }
    var before by remember { mutableStateOf(unlocked) }
    LaunchedEffect(unlocked) {
        val crossed = unlocked && !before
        before = unlocked
        if (crossed && ValueAnimator.areAnimatorsEnabled()) {
            t.snapTo(0f)
            t.animateTo(1f, tween(RING))
        } else {
            t.snapTo(1f)
        }
    }
    return drawWithContent {
        drawContent()
        if (t.value < 1) {
            drawCircle(color, size.height * (.4f + .4f * t.value), alpha = 1 - t.value, style = Stroke((8 - 5 * t.value).dp.toPx()))
        }
    }
}
