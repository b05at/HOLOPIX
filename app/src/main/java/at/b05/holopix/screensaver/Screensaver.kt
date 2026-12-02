package at.b05.holopix.screensaver

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.b05.holopix.data.LoadedPhoto
import kotlinx.coroutines.delay

/**
 * Overlay-Einstellungen des Bildschirmschoners.
 * position: "bl" unten links, "bc" unten Mitte, "br" unten rechts, "tl" oben links, "tr" oben rechts,
 *           "split" = Uhr unten links, Infos unten rechts.
 * size: 0 klein, 1 mittel, 2 groß.
 * shift: Einbrennschutz – Uhr, Datum und Wetter wandern langsam und ruckfrei über eine größere Fläche
 *        (Bahn wiederholt sich erst nach vielen Stunden, also keine festen Positionen, die einbrennen).
 * swap:  Einbrennschutz – alle 30 Minuten wechseln Uhr und Infos die Seite (links ↔ rechts).
 */
data class OverlayStyle(
    val position: String = "bl", val size: Int = 1, val showCaption: Boolean = true,
    val shift: Boolean = true, val swap: Boolean = true,
)

/** Gespiegelte Position (links ↔ rechts) für den Seitenwechsel. */
private fun mirrored(pos: String) = when (pos) {
    "bl" -> "br"; "br" -> "bl"; "tl" -> "tr"; "tr" -> "tl"; "split" -> "split-r"; else -> pos
}

/**
 * Wander-Bahn gegen Einbrennen: Überlagerung mehrerer langsamer Schwingungen mit "krummen" Perioden
 * (in Sekunden) – die Bahn wiederholt sich praktisch nie. Ergebnis je Achse zwischen -1 und 1.
 */
private fun drift(ms: Long): Pair<Float, Float> {
    val s = ms / 1000.0
    fun w(period: Double, phase: Double = 0.0) = kotlin.math.sin(2 * Math.PI * s / period + phase)
    val x = 0.6 * w(1733.0) + 0.4 * w(617.0, 1.3)
    val y = 0.6 * w(1291.0, 0.7) + 0.4 * w(443.0, 2.1)
    return x.toFloat() to y.toFloat()
}

/** Vollbild-Bildschirmschoner: Collage + Uhr + Infozeilen. Tippen beendet ihn. */
@Composable
fun ScreensaverView(
    slide: Slide?,
    clock: String?,
    date: String?,
    info: List<Pair<ImageVector, String>>,
    status: String? = null,
    style: OverlayStyle = OverlayStyle(),
    onDismiss: () -> Unit,
) {
    val top = style.position.startsWith("t")
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0B1220))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() }
    ) {
        if (slide == null) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1E3A6E), Color(0xFF0B1220)))))
        } else {
            Crossfade(targetState = slide, animationSpec = tween(1600), label = "collage") { s -> CollageView(s) }
        }
        val captionLine = if (style.showCaption) slide?.caption else null
        Overlay(style, clock, date, info, captionLine)

        if (status != null) {
            Text(
                status, color = Color.White.copy(alpha = 0.9f), fontSize = 16.sp,
                modifier = Modifier.align(if (top) Alignment.BottomStart else Alignment.TopStart).padding(24.dp)
                    .background(Color(0x66000000), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Overlay(
    style: OverlayStyle,
    clock: String?,
    date: String?,
    info: List<Pair<ImageVector, String>>,
    caption: String?,
) {
    val phone = LocalConfiguration.current.screenWidthDp < 600
    val scale = listOf(0.72f, 1f, 1.3f)[style.size.coerceIn(0, 2)] * (if (phone) 0.75f else 1f)
    val pad = (if (phone) 20 else 32).dp

    // Einbrennschutz 1: langsames, ruckfreies Wandern (bis ca. ±28 dp quer, ±18 dp hoch – innerhalb des Rands)
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(15_000); value = System.currentTimeMillis() } }
    val (fx, fy) = if (style.shift) drift(now) else 0f to 0f
    val rangeX = (pad.value - 4f).coerceAtMost(28f)
    val rangeY = (pad.value - 4f).coerceAtMost(18f)
    val dx by animateFloatAsState(fx * rangeX, tween(14_000, easing = LinearEasing), label = "dx")
    val dy by animateFloatAsState(fy * rangeY, tween(14_000, easing = LinearEasing), label = "dy")

    // Einbrennschutz 2: alle 30 Minuten Seitenwechsel (weich überblendet)
    val mirror = style.swap && (now / 1_800_000L) % 2L == 1L
    Crossfade(targetState = mirror, animationSpec = tween(2500), label = "seite", modifier = Modifier.fillMaxSize()) { m ->
        Box(Modifier.fillMaxSize()) {
            OverlayContent(if (m) mirrored(style.position) else style.position, phone, scale, pad, dx, dy, clock, date, info, caption)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.OverlayContent(
    position: String, phone: Boolean, scale: Float, pad: androidx.compose.ui.unit.Dp, dx: Float, dy: Float,
    clock: String?, date: String?, info: List<Pair<ImageVector, String>>, caption: String?,
) {

    val align = when (position) {
        "br" -> Alignment.BottomEnd; "bc" -> Alignment.BottomCenter
        "tl" -> Alignment.TopStart; "tr" -> Alignment.TopEnd
        else -> Alignment.BottomStart
    }
    val hAlign = when (position) {
        "br", "tr" -> Alignment.End; "bc" -> Alignment.CenterHorizontally; else -> Alignment.Start
    }
    val textAlign = when (hAlign) { Alignment.End -> TextAlign.End; Alignment.CenterHorizontally -> TextAlign.Center; else -> TextAlign.Start }

    val lines = info + listOfNotNull(caption?.let { Icons.Rounded.PhotoLibrary to it })

    if (position.startsWith("split") && !phone) {
        // geteilt: Uhr links, Infos rechts – beim Seitenwechsel ("split-r") umgekehrt
        val right = position == "split-r"
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(pad).offset(dx.dp, dy.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            if (right) {
                InfoBlock(lines, scale, Alignment.Start)
                ClockBlock(clock, date, scale, Alignment.End, TextAlign.End)
            } else {
                ClockBlock(clock, date, scale, Alignment.Start, TextAlign.Start)
                InfoBlock(lines, scale, Alignment.End)
            }
        }
    } else {
        Column(
            Modifier.align(align).padding(pad).offset(dx.dp, dy.dp),
            horizontalAlignment = hAlign,
        ) {
            ClockBlock(clock, date, scale, hAlign, textAlign)
            InfoBlock(lines, scale, hAlign)
        }
    }
}

/** Weicher Schatten hinter der Schrift – lesbar auch auf hellen Fotos, ohne das Bild abzudunkeln. */
private val TextShadow = TextStyle(shadow = Shadow(Color(0x99000000), Offset(0f, 2f), 8f))

@Composable
private fun ClockBlock(clock: String?, date: String?, scale: Float, hAlign: Alignment.Horizontal, textAlign: TextAlign) {
    Column(horizontalAlignment = hAlign) {
        if (clock != null) Text(clock, color = Color.White, fontSize = (88 * scale).sp, fontWeight = FontWeight.Light, style = TextShadow)
        if (date != null) Text(date, color = Color.White, fontSize = (26 * scale).sp, textAlign = textAlign, style = TextShadow)
    }
}

@Composable
private fun InfoBlock(lines: List<Pair<ImageVector, String>>, scale: Float, hAlign: Alignment.Horizontal) {
    Column(horizontalAlignment = hAlign) {
        lines.forEach { (icon, text) ->
            Row(Modifier.padding(top = (6 * scale).dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size((24 * scale).dp))
                Spacer(Modifier.width((10 * scale).dp))
                Text(text, color = Color.White, fontSize = (22 * scale).sp, style = TextShadow)
            }
        }
    }
}

@Composable
private fun CollageView(slide: Slide) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp)) {
        val screenAspect = (maxWidth.value / maxHeight.value).toDouble()
        // Passt die Collage nicht gut (z. B. nur ein einzelnes Hochformatfoto) oder würde der Zuschnitt
        // Gesichter kosten, statt Beschnitt das ganze Foto zeigen – mit weichgezeichnetem Hintergrund
        // statt schwarzer Ränder.
        val fit = slide.fit || CollageLayout.usesFit(slide.root, screenAspect)
        var counter = 0
        val order = HashMap<String, Int>()
        slide.root.leaves.forEach { order[it.photo.url] = counter++ }
        NodeView(slide.root, slide.images, order, Modifier.fillMaxSize(), fit = fit)
    }
}

/** Zeichnet den Collage-Baum: Breiten/Höhen exakt nach den Seitenverhältnissen der Fotos. */
@Composable
private fun NodeView(node: CNode, images: Map<String, LoadedPhoto>, order: Map<String, Int>, modifier: Modifier, fit: Boolean) {
    val gap = 4.dp
    when (node) {
        is CLeaf -> images[node.photo.url]?.let { Tile(it, modifier, fit, order[node.photo.url] ?: 0) } ?: Box(modifier)
        is CSplit -> if (node.horizontal) {
            Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap)) {
                node.children.forEach { NodeView(it, images, order, Modifier.weight(it.aspect.toFloat()).fillMaxHeight(), fit) }
            }
        } else {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
                node.children.forEach { NodeView(it, images, order, Modifier.weight((1.0 / it.aspect).toFloat()).fillMaxWidth(), fit) }
            }
        }
    }
}

/**
 * Ein Foto: Zuschnitt und langsamer Zoom auf die Gesichter (falls erkannt),
 * Kacheln blenden nacheinander ein. fit = ganzes Foto mit unscharfem Hintergrund.
 */
@Composable
private fun Tile(photo: LoadedPhoto, modifier: Modifier, fit: Boolean, index: Int) {
    val img = remember(photo) { photo.bitmap.asImageBitmap() }
    val blurred = remember(photo, fit) {
        if (!fit) null else android.graphics.Bitmap.createScaledBitmap(
            photo.bitmap, 24, (24 / photo.aspect).toInt().coerceAtLeast(1), true,
        ).asImageBitmap()
    }
    val zoom = remember(photo) { Animatable(1f) }
    val alpha = remember(photo) { Animatable(0f) }
    LaunchedEffect(photo) {
        delay(index * 220L)
        alpha.animateTo(1f, tween(700))
    }
    LaunchedEffect(photo) { zoom.animateTo(CollageLayout.ZOOM.toFloat(), tween(20000, easing = LinearEasing)) }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(8.dp)).graphicsLayer { this.alpha = alpha.value }) {
        // Ausschnitt so legen, dass der wichtigste Bereich (Gesichter) mittig in der Kachel liegt –
        // dieselbe Rechnung wie bei der Bewertung der Anordnung (CollageLayout.faceCut).
        val tileAspect = constraints.maxWidth.toDouble() / constraints.maxHeight.coerceAtLeast(1)
        val (vw, vh) = CollageLayout.visible(photo.aspect.toDouble(), tileAspect) // sichtbarer Anteil von Breite/Höhe
        val startX = (photo.focusX - vw / 2).coerceIn(0.0, 1.0 - vw)                // linker/oberer Rand des Ausschnitts
        val startY = (photo.focusY - vh / 2).coerceIn(0.0, 1.0 - vh)
        val bias = BiasAlignment(
            if (vw < 0.999) (startX / (1.0 - vw) * 2 - 1).toFloat() else 0f,
            if (vh < 0.999) (startY / (1.0 - vh) * 2 - 1).toFloat() else 0f,
        )
        // Zoom-Mittelpunkt = Stelle der Kachel, an der die Gesichter liegen (sonst wandern sie beim Zoomen aus dem Bild)
        val originX = ((photo.focusX - startX) / vw).toFloat().coerceIn(0f, 1f)
        val originY = ((photo.focusY - startY) / vh).toFloat().coerceIn(0f, 1f)
        if (blurred != null) {
            Image(
                bitmap = blurred, contentDescription = null, contentScale = ContentScale.Crop,
                filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(0x66000000), androidx.compose.ui.graphics.BlendMode.Darken),
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.2f; scaleY = 1.2f },
            )
        }
        Image(
            bitmap = img,
            contentDescription = null,
            contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
            alignment = if (fit) Alignment.Center else bias,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.value; scaleY = zoom.value
                transformOrigin = if (fit) TransformOrigin.Center else TransformOrigin(originX, originY)
            },
        )
    }
}
