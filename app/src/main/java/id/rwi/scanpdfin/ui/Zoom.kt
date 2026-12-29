package id.rwi.scanpdfin.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs

/** Perbesaran cubit: skala + geseran isi (piksel, dari posisi tengah). */
@Stable
class ZoomState(val maxScale: Float = 5f) {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    val zoomed: Boolean get() = scale > 1.01f

    fun reset() { scale = 1f; offset = Offset.Zero }

    /** Perbesar/perkecil dengan titik [centroid] (relatif tengah wadah) tetap di bawah jari. */
    internal fun transform(zoomBy: Float, pan: Offset, centroid: Offset, width: Int, height: Int) {
        val old = scale
        val next = (old * zoomBy).coerceIn(1f, maxScale)
        var o = centroid - (centroid - offset) * (next / old) + pan
        if (next <= 1.01f) { scale = 1f; offset = Offset.Zero; return }
        val mx = width * (next - 1f) / 2f
        val my = height * (next - 1f) / 2f
        o = Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
        scale = next; offset = o
    }

    /** Ketuk dua kali: perbesar ke [to] di titik ketuk, atau kembali ke 100%. */
    fun toggle(at: Offset, width: Int, height: Int, to: Float = 2.5f) {
        if (zoomed) reset() else transform(to, Offset.Zero, at - Offset(width / 2f, height / 2f), width, height)
    }
}

/**
 * Cubit dua jari untuk memperbesar/memperkecil, dua jari menggeser. Sentuhan satu jari tetap diteruskan ke isi
 * (alat gambar, ketuk, usap halaman), kecuali [panWithOneFinger] dan sedang diperbesar: satu jari menggeser gambar.
 * Pasang di wadah yang TIDAK diskalakan; isi yang diskalakan memakai [zoomContent].
 */
fun Modifier.pinchZoom(state: ZoomState, panWithOneFinger: Boolean = false, panXWithOneFinger: Boolean = false): Modifier = pointerInput(state, panWithOneFinger, panXWithOneFinger) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        do {
            // lintasan Initial: gerakan cubit diambil sebelum isi (pager, pena) sempat memakainya
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            val fingers = ev.changes.count { it.pressed }
            if (panXWithOneFinger && fingers == 1 && state.zoomed) {
                // daftar bergulir: satu jari menggeser ke samping di sini, naik/turun dibiarkan untuk gulir daftar
                val dx = ev.changes.first { it.pressed }.let { it.position.x - it.previousPosition.x }
                if (dx != 0f) state.transform(1f, Offset(dx, 0f), Offset.Zero, size.width, size.height)
            } else if (fingers >= 2 || (panWithOneFinger && fingers == 1 && state.zoomed)) {
                val z = ev.calculateZoom()
                val pan = ev.calculatePan()
                val c = ev.calculateCentroid(useCurrent = true)
                if (c != Offset.Unspecified && (abs(z - 1f) > 0.0005f || pan != Offset.Zero)) {
                    state.transform(z, pan, c - Offset(size.width / 2f, size.height / 2f), size.width, size.height)
                }
                ev.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (ev.changes.any { it.pressed })
    }
}

/**
 * Untuk daftar bergulir yang diperbesar: saat gulirnya mentok di atas/bawah, sisa geseran jari memindah
 * jendela pandang, sehingga ujung atas halaman pertama dan ujung bawah halaman terakhir tetap bisa dilihat.
 * Pasang di wadah yang sama dengan [pinchZoom].
 */
fun Modifier.zoomEdgeScroll(state: ZoomState): Modifier = composed {
    var box by remember { mutableStateOf(IntSize.Zero) }
    val link = remember(state) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!state.zoomed || available.y == 0f) return Offset.Zero
                // jarak di dalam daftar dihitung sebelum diperbesar → kalikan skala untuk jarak di layar
                val before = state.offset.y
                state.transform(1f, Offset(0f, available.y * state.scale), Offset.Zero, box.width, box.height)
                return Offset(0f, (state.offset.y - before) / state.scale)
            }
        }
    }
    onSizeChanged { box = it }.nestedScroll(link)
}

/** Terapkan perbesaran ke isi (titik asal di tengah). */
fun Modifier.zoomContent(state: ZoomState): Modifier = graphicsLayer {
    scaleX = state.scale; scaleY = state.scale
    translationX = state.offset.x; translationY = state.offset.y
}
