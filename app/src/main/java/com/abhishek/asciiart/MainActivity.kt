package com.abhishek.asciiart

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.media.*
import android.widget.VideoView
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import java.nio.ByteBuffer
import kotlin.random.Random
import kotlin.math.*
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                AsciiAppScreen()
            }
        }
    }
}

@Composable
fun AsciiAppScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var asciiBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cols by remember { mutableFloatStateOf(100f) }
    var useColor by remember { mutableStateOf(true) }
    var isProcessing by remember { mutableStateOf(false) }
    var useText by remember { mutableStateOf(false) }
    var customText by remember { mutableStateOf("") }
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var videoFile by remember { mutableStateOf<File?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var drawIn by remember { mutableStateOf(false) }
    var particles by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(false) }
    var bouquetSeed by remember { mutableStateOf<Int?>(null) }

    // null = normal symbols
    fun words(): String? = if (useText) customText.replace("\n", " ").trim().ifEmpty { null }?.plus(" ") else null

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun makeVideo(uri: Uri?, still: Bitmap? = null, seed: Int? = null) {
        scope.launch {
            isProcessing = true
            progress = 0f
            videoFile = null
            asciiBitmap = null
            try {
                videoFile = withContext(Dispatchers.Default) {
                    convertVideo(context, uri, still, seed, cols.toInt(), useColor, words(), drawIn, particles, zoom) { progress = it }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("Video failed: ${e.message}")
            }
            isProcessing = false
        }
    }

    fun makePhoto(src: Bitmap) {
        // With an effect on, a photo becomes a short video
        if (particles || zoom) {
            makeVideo(null, src)
            return
        }
        scope.launch {
            isProcessing = true
            progress = 0f
            videoFile = null
            asciiBitmap = withContext(Dispatchers.Default) {
                convertToAsciiBitmap(src, cols.toInt(), useColor, words())
            }
            isProcessing = false
        }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let {
            scope.launch {
                isProcessing = true
                val bmp = withContext(Dispatchers.IO) { loadBitmap(context, it) }
                isProcessing = false
                if (bmp != null) {
                    videoUri = null
                    bouquetSeed = null
                    videoFile = null
                    sourceBitmap = bmp
                    makePhoto(bmp)
                } else toast("Could not open photo")
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let {
            sourceBitmap = null
            asciiBitmap = null
            videoUri = it
            bouquetSeed = null
            makeVideo(it)
        }
    }

    fun save() {
        scope.launch {
            val video = videoFile
            val bmp = asciiBitmap
            val ok = withContext(Dispatchers.IO) {
                if (video != null) saveVideoToGallery(context, video)
                else bmp != null && saveBitmapToGallery(context, bmp)
            }
            toast(if (!ok) "Failed to save" else if (video != null) "Saved (Movies/AsciiArt)" else "Saved (Pictures/AsciiArt)")
        }
    }

    val permission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) save() else toast("Storage permission needed to save") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050514))
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "ASCII Art Maker",
            style = MaterialTheme.typography.headlineSmall,
            color = Color(0xFFF0DCCD)
        )
        Spacer(Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(Color(0xFF0C0C24)),
            contentAlignment = Alignment.Center
        ) {
            if (isProcessing) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color(0xFFF0DCCD))
                    if (progress > 0f) Text("${(progress * 100).toInt()}%", color = Color.White)
                }
            } else if (videoFile != null) {
                val path = videoFile!!.absolutePath
                key(path) {
                    AndroidView(factory = { ctx ->
                        VideoView(ctx).apply {
                            setVideoPath(path)
                            setOnPreparedListener { it.isLooping = true; start() }
                        }
                    })
                }
            } else if (asciiBitmap != null) {
                Image(
                    bitmap = asciiBitmap!!.asImageBitmap(),
                    contentDescription = "ASCII Result",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text("Pick a photo or video", color = Color.Gray)
            }
        }

        Spacer(Modifier.height(16.dp))

        Text("Detail (Columns): ${cols.toInt()}", color = Color.White)
        Slider(
            value = cols,
            onValueChange = { cols = it },
            valueRange = 50f..160f,
            steps = 10
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Use Original Colors", color = Color.White)
            Switch(checked = useColor, onCheckedChange = { useColor = it })
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Use My Own Text", color = Color.White)
            Switch(checked = useText, onCheckedChange = { useText = it })
        }
        if (useText) {
            OutlinedTextField(
                value = customText,
                onValueChange = { customText = it },
                label = { Text("Type your text") },
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Video Draw-in Effect", color = Color.White)
            Switch(checked = drawIn, onCheckedChange = { drawIn = it })
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Particle Assemble", color = Color.White)
            Switch(checked = particles, onCheckedChange = { particles = it })
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Slow Zoom", color = Color.White)
            Switch(checked = zoom, onCheckedChange = { zoom = it })
        }

        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = !isProcessing, onClick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) {
                Text("Photo")
            }

            Button(enabled = !isProcessing, onClick = {
                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }) {
                Text("Video")
            }

            Button(
                enabled = (sourceBitmap != null || videoUri != null || bouquetSeed != null) && !isProcessing,
                onClick = {
                    val video = videoUri
                    val seed = bouquetSeed
                    if (seed != null) makeVideo(null, null, seed)
                    else if (video != null) makeVideo(video) else sourceBitmap?.let { makePhoto(it) }
                }
            ) {
                Text("Redo")
            }
        }

        Spacer(Modifier.height(10.dp))

        Button(
            enabled = !isProcessing,
            onClick = {
                val seed = Random.nextInt()
                bouquetSeed = seed
                videoUri = null
                sourceBitmap = null
                makeVideo(null, null, seed)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("New Bouquet")
        }

        Spacer(Modifier.height(10.dp))

        Button(
            enabled = (asciiBitmap != null || videoFile != null) && !isProcessing,
            onClick = {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                    context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                ) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                else save()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save to Gallery")
        }
    }
}

private const val RAMP = " .:-=+*#%@"
private const val CHAR_W = 10
private const val CHAR_H = 18

private fun rowsFor(width: Int, height: Int, cols: Int) =
    (cols * height.toFloat() / width * CHAR_W / CHAR_H).toInt().coerceAtLeast(1)

// Draws one frame. reveal goes 0..1 for the "draw-in" effect.
private fun drawAscii(
    canvas: Canvas, source: Bitmap, cols: Int, rows: Int,
    useColor: Boolean, text: String?, reveal: Float = 1f, assemble: Float = 1f
) {
    val small = Bitmap.createScaledBitmap(source, cols, rows, true)
    canvas.drawColor(android.graphics.Color.rgb(5, 5, 20))
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = 16f
    }
    val random = Random(7)
    val scatter = Random(11)
    val left = 1f - assemble.coerceIn(0f, 1f)
    val away = left * left * left // fast at first, soft landing
    for (r in 0 until rows) {
        for (c in 0 until cols) {
            // Where this letter flies in from
            val startX = scatter.nextFloat() * cols * CHAR_W
            val startY = scatter.nextFloat() * rows * CHAR_H
            if (random.nextFloat() > reveal) continue
            val pixel = small.getPixel(c, r)
            val red = android.graphics.Color.red(pixel)
            val green = android.graphics.Color.green(pixel)
            val blue = android.graphics.Color.blue(pixel)
            val lum = (0.299f * red + 0.587f * green + 0.114f * blue) / 255f

            val ch = if (text != null) text[(r * cols + c) % text.length]
            else RAMP[(lum * RAMP.lastIndex).toInt().coerceIn(0, RAMP.lastIndex)]
            if (ch == ' ') continue

            paint.color = when {
                useColor -> pixel
                // With your own text, brightness comes from the ink shade
                text != null -> android.graphics.Color.rgb((240 * lum).toInt(), (220 * lum).toInt(), (205 * lum).toInt())
                else -> android.graphics.Color.rgb(240, 220, 205)
            }
            val x = c * CHAR_W.toFloat()
            val y = (r + 1) * CHAR_H - 3f
            canvas.drawText(ch.toString(), x + (startX - x) * away, y + (startY - y) * away, paint)
        }
    }
    if (small !== source) small.recycle()
}

private fun convertToAsciiBitmap(source: Bitmap, cols: Int, useColor: Boolean, text: String?): Bitmap {
    val rows = rowsFor(source.width, source.height, cols)
    val output = Bitmap.createBitmap(cols * CHAR_W, rows * CHAR_H, Bitmap.Config.ARGB_8888)
    drawAscii(Canvas(output), source, cols, rows, useColor, text)
    return output
}

private const val TAU = 6.2831855f

private class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = Vec3(x * k, y * k, z * k)
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun unit(): Vec3 {
        val l = sqrt(dot(this)).coerceAtLeast(1e-4f)
        return Vec3(x / l, y / l, z / l)
    }
}

private class DrawItem(val depth: Float, val draw: (Canvas) -> Unit)

// A real 3D bouquet at time t (seconds): it turns, flowers bloom and sway,
// and a butterfly flies around it. Same seed = same bouquet.
private fun renderBouquet(seed: Int, t: Float): Bitmap {
    val rnd = Random(seed)
    val bmp = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(android.graphics.Color.BLACK)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    val spin = t * 0.45f
    val cs = cos(spin)
    val sn = sin(spin)
    fun view(p: Vec3) = Vec3(p.x * cs + p.z * sn, p.y, -p.x * sn + p.z * cs)
    fun sx(v: Vec3) = 450f + v.x * 1500f / (1500f - v.z) * 0.95f
    fun sy(v: Vec3) = 600f - (v.y - 90f) * 1500f / (1500f - v.z) * 0.95f
    val light = Vec3(-0.3f, 0.5f, 0.8f).unit()
    val hue = rnd.nextInt(360).toFloat()
    fun hsv(h: Float, s: Float, v: Float) = android.graphics.Color.HSVToColor(
        floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
    )

    val back = ArrayList<DrawItem>()   // wrapping paper and ribbon
    val front = ArrayList<DrawItem>()  // leaves, flowers, butterfly

    // A flat 3D shape, shaded by how much it faces the light
    fun poly(
        list: ArrayList<DrawItem>, pts: List<Vec3>, h: Float, s: Float, v: Float,
        smooth: Boolean, bias: Float = 0f, depth: Float? = null
    ) {
        val q = pts.map { view(it) }
        val n = (q[1] - q[0]).cross(q[2] - q[0]).unit()
        val b = 0.4f + 0.6f * abs(n.dot(light))
        val d = depth ?: (q.sumOf { it.z.toDouble() }.toFloat() / q.size + bias)
        val color = hsv(h, s, v * b)
        val edge = hsv(h, s * 0.45f, v * b + 0.25f)
        val xs = FloatArray(q.size) { sx(q[it]) }
        val ys = FloatArray(q.size) { sy(q[it]) }
        list.add(DrawItem(d) { c ->
            val k = xs.size
            val path = Path()
            if (smooth) {
                path.moveTo((xs[k - 1] + xs[0]) / 2, (ys[k - 1] + ys[0]) / 2)
                for (i in 0 until k) {
                    val j = (i + 1) % k
                    path.quadTo(xs[i], ys[i], (xs[i] + xs[j]) / 2, (ys[i] + ys[j]) / 2)
                }
            } else {
                path.moveTo(xs[0], ys[0])
                for (i in 1 until k) path.lineTo(xs[i], ys[i])
            }
            path.close()
            fill.color = color
            c.drawPath(path, fill)
            line.strokeWidth = 2.5f
            line.color = edge
            c.drawPath(path, line)
        })
    }

    // A curved petal / leaf / wing from `base`, bending from dir to dir2
    fun petal(
        list: ArrayList<DrawItem>, base: Vec3, dir: Vec3, dir2: Vec3, side: Vec3,
        len: Float, w: Float, h: Float, s: Float, v: Float, bias: Float = 0f, depth: Float? = null
    ) {
        val m1 = base + dir * (len * 0.3f)
        val m2 = base + dir * (len * 0.55f) + (dir2 - dir) * (len * 0.1f)
        val tip = base + dir2 * len
        poly(
            list, listOf(base, m1 + side * (0.7f * w), m2 + side * w, tip, tip,
                m2 - side * w, m1 - side * (0.7f * w)),
            h, s, v, true, bias, depth
        )
    }

    fun basis(axis: Vec3): Pair<Vec3, Vec3> {
        val ref = if (abs(axis.y) > 0.9f) Vec3(1f, 0f, 0f) else Vec3(0f, 1f, 0f)
        val ex = axis.cross(ref).unit()
        return ex to axis.cross(ex).unit()
    }

    // ---- Wrapping paper (a folded cone) ----
    val n = 28
    val tipPoint = Vec3(0f, -470f, 0f)
    fun coneRadius(y: Float) = 390f * (y + 470f) / 640f
    val rim = (0..n).map { j ->
        val a = j * TAU / n
        val r = 390f * (1f + 0.07f * sin(5f * a + 1f))
        Vec3(r * cos(a), 170f + 25f * sin(3f * a), r * sin(a))
    }
    val up = Vec3(0f, 1f, 0f)
    for (j in 0 until n) {
        val fd = (view(tipPoint).z + view(rim[j]).z + view(rim[j + 1]).z) / 3f
        poly(back, listOf(tipPoint, rim[j], rim[j + 1]), hue, 0.32f, if (j % 2 == 0) 0.85f else 0.68f, false, depth = fd)
        // ribbon band around the paper
        val a1 = j * TAU / n
        val a2 = (j + 1) * TAU / n
        val r1 = coneRadius(-310f)
        val r2 = coneRadius(-260f)
        poly(
            back, listOf(
                Vec3(r1 * cos(a1), -310f, r1 * sin(a1)), Vec3(r1 * cos(a2), -310f, r1 * sin(a2)),
                Vec3(r2 * cos(a2), -260f, r2 * sin(a2)), Vec3(r2 * cos(a1), -260f, r2 * sin(a1))
            ), 20f, 0.08f, 0.95f, false, depth = fd + 0.5f
        )
    }
    // bow on the ribbon
    run {
        val ang = 0.3f
        val jb = (ang / (TAU / n)).toInt()
        val fd = (view(tipPoint).z + view(rim[jb]).z + view(rim[jb + 1]).z) / 3f
        val bd = fd + if (fd > 0f) 150f else -150f
        val o = Vec3(cos(ang), 0f, sin(ang))
        val tg = Vec3(-sin(ang), 0f, cos(ang))
        val c = Vec3(o.x * (coneRadius(-285f) + 4f), -285f, o.z * (coneRadius(-285f) + 4f))
        for (sg in listOf(1f, -1f)) {
            val d = (tg * sg + o * 0.35f + up * 0.35f).unit()
            petal(back, c, d, d, d.cross(o).unit(), 125f, 50f, 20f, 0.08f, 0.97f, depth = bd)
            val dt = (up * -1f + tg * (sg * 0.3f) + o * 0.45f).unit()
            petal(back, c, dt, dt, dt.cross(tg).unit(), 120f, 22f, 20f, 0.08f, 0.9f, depth = bd - 1f)
        }
    }

    // ---- Leaves ----
    for (i in 0 until 20) {
        val th = rnd.nextFloat() * TAU
        val ph = 0.55f + rnd.nextFloat() * 0.9f
        val len = 330f + rnd.nextFloat() * 70f
        val gh = 120f + rnd.nextInt(30)
        val sw = 0.06f * sin(t * 1.4f + i)
        val d = Vec3(sin(ph) * cos(th) + sw, cos(ph), sin(ph) * sin(th)).unit()
        val d2 = Vec3(d.x, d.y - 0.35f, d.z).unit()
        petal(front, Vec3(0f, 160f, 0f), d, d2, d.cross(up).unit(), len, 55f, gh, 0.6f, 0.45f, bias = -80f)
    }

    // ---- Flowers (lilies and roses) ----
    val dome = Vec3(0f, 300f, 0f)
    for (i in 0 until 30) {
        val th = rnd.nextFloat() * TAU
        val ph = sqrt(rnd.nextFloat()) * 1.25f
        val dd = Vec3(sin(ph) * cos(th), cos(ph), sin(ph) * sin(th))
        val rad = 230f + rnd.nextFloat() * 70f
        val phase = rnd.nextFloat() * TAU
        val isLily = rnd.nextFloat() < 0.55f
        val size = if (isLily) 120f + rnd.nextInt(45) else 80f + rnd.nextInt(30)
        val delay = rnd.nextFloat() * 2.5f
        val twist = rnd.nextFloat() * TAU
        val shift = rnd.nextInt(-14, 15)
        val roseWarm = rnd.nextBoolean()

        val sway = 0.08f * sin(t * 1.6f + phase)
        val axis = Vec3(dd.x + sway, dd.y + 0.05f * cos(t * 1.3f + phase), dd.z + sway * 0.7f).unit()
        val c = dome + dd * rad + axis * (4f * sin(t * 2f + phase))
        val b = ((t - delay) / 2.8f).coerceIn(0f, 1f)
        val open = (b * b * (3f - 2f * b) + 0.04f * sin(t * 2.2f + phase)).coerceIn(0f, 1f)
        val (ex, ey) = basis(axis)

        if (isLily) {
            val h = hue + shift
            for (k in 0 until 6) {
                val beta = twist + k * TAU / 6f
                val radial = ex * cos(beta) + ey * sin(beta)
                val a = 0.15f + open * 1.05f
                val a2 = a + 0.5f * open
                val dir = axis * cos(a) + radial * sin(a)
                val dir2 = axis * cos(a2) + radial * sin(a2)
                val side = axis.cross(radial).unit()
                petal(front, c, dir, dir2, side, size, size * 0.30f, h, 0.65f, 0.95f)
                petal(front, c, dir, dir2, side, size * 0.85f, size * 0.07f, h, 0.15f, 1f, bias = 2f)
            }
            if (open > 0.3f) for (k in 0 until 5) {
                val beta = twist + 0.5f + k * TAU / 5f
                val radial = ex * cos(beta) + ey * sin(beta)
                val e = c + axis * (size * 0.35f) + radial * (size * 0.3f * open)
                val ev = view(e)
                val cv = view(c)
                front.add(DrawItem(ev.z + 3f) { cn ->
                    line.strokeWidth = 4f
                    line.color = android.graphics.Color.rgb(215, 230, 150)
                    cn.drawLine(sx(cv), sy(cv), sx(ev), sy(ev), line)
                    fill.color = android.graphics.Color.rgb(230, 120, 30)
                    cn.drawCircle(sx(ev), sy(ev), size * 0.06f, fill)
                })
            }
        } else {
            val h = if (roseWarm) hue + 25f else 35f
            for (ring in 0 until 5) {
                val rr = size * (1f - ring * 0.17f)
                val a = 0.12f + open * (1f - ring * 0.17f)
                val a2 = a + 0.7f * open
                for (k in 0 until 5) {
                    val beta = twist + ring * 0.63f + k * TAU / 5f
                    val radial = ex * cos(beta) + ey * sin(beta)
                    val dir = axis * cos(a) + radial * sin(a)
                    val dir2 = axis * cos(a2) + radial * sin(a2)
                    petal(front, c + axis * (ring * size * 0.07f), dir, dir2, axis.cross(radial).unit(),
                        rr * 0.8f, rr * 0.55f, h, 0.5f, 0.55f + ring * 0.1f)
                }
            }
        }
    }

    // ---- Butterfly flying around the bouquet ----
    run {
        val bt = t * 0.55f
        val flutter = 25f * sin(t * 9f)
        val bp = Vec3(430f * sin(bt), 640f + 120f * sin(bt * 1.7f) + flutter, 420f * cos(bt))
        val fwd = Vec3(cos(bt), 0f, -sin(bt)).unit()
        val right = fwd.cross(up).unit()
        val flap = 0.15f + 0.9f * abs(sin(t * 14f))
        for (sg in listOf(1f, -1f)) {
            val w = right * (sg * cos(flap)) + up * sin(flap)
            val upper = (w + fwd * 0.4f).unit()
            val lower = (w - fwd * 0.6f).unit()
            petal(front, bp + fwd * 6f, upper, upper, fwd, 115f, 50f, 210f, 0.85f, 0.95f)
            petal(front, bp - fwd * 4f, lower, lower, fwd, 80f, 38f, 200f, 0.8f, 0.9f)
        }
        val head = view(bp + fwd * 30f)
        val tail = view(bp - fwd * 28f)
        front.add(DrawItem(view(bp).z + 2f) { cn ->
            line.strokeWidth = 9f
            line.color = android.graphics.Color.rgb(30, 30, 50)
            cn.drawLine(sx(head), sy(head), sx(tail), sy(tail), line)
        })
    }

    back.sortBy { it.depth }
    back.forEach { it.draw(canvas) }
    front.sortBy { it.depth }
    front.forEach { it.draw(canvas) }
    return bmp
}

// Loads a smaller copy so big photos don't crash the app
private fun loadBitmap(context: android.content.Context, uri: Uri): Bitmap? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        // ImageDecoder also fixes sideways photos
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 1600).coerceAtLeast(1))
        }
    } else {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        opts.inSampleSize = (maxOf(opts.outWidth, opts.outHeight) / 1600).coerceAtLeast(1)
        opts.inJustDecodeBounds = false
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
} catch (e: Exception) {
    null
}

// Converts up to 30 seconds of video into an ASCII MP4, keeping the sound
private suspend fun convertVideo(
    context: android.content.Context, uri: Uri?, still: Bitmap?, bouquetSeed: Int?, cols: Int,
    useColor: Boolean, text: String?, drawIn: Boolean,
    particles: Boolean, zoom: Boolean, onProgress: (Float) -> Unit
): File {
    val fps = 15
    val retriever = MediaMetadataRetriever()
    var codec: MediaCodec? = null
    var muxer: MediaMuxer? = null
    val audio = MediaExtractor()
    val file = File(context.cacheDir, "ascii_${System.currentTimeMillis()}.mp4")
    try {
        if (uri != null) retriever.setDataSource(context, uri)
        val durationMs = if (bouquetSeed != null) 12_000L else if (uri == null) 8_000L else
            (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLong() ?: 0L).coerceAtMost(30_000L)
        val frames = (durationMs * fps / 1000).toInt().coerceAtLeast(1)
        val first = still ?: bouquetSeed?.let { renderBouquet(it, 0f) } ?: retriever.getFrameAtTime(0) ?: error("Cannot read this video")

        val rows = rowsFor(first.width, first.height, cols)
        val fullW = cols * CHAR_W
        val fullH = rows * CHAR_H
        val scale = minOf(720f / fullW, 1280f / fullH)
        val w = ((fullW * scale).toInt() / 16 * 16).coerceAtLeast(16)
        val h = ((fullH * scale).toInt() / 16 * 16).coerceAtLeast(16)

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec = encoder
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        val out = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = out

        // Find AAC sound, if any
        var audioFormat: MediaFormat? = null
        if (uri != null) audio.setDataSource(context, uri, null)
        for (i in 0 until audio.trackCount) {
            val f = audio.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC) {
                audio.selectTrack(i)
                audioFormat = f
                break
            }
        }

        val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frame).apply { scale(w.toFloat() / fullW, h.toFloat() / fullH) }
        val pixels = IntArray(w * h)
        val info = MediaCodec.BufferInfo()
        val introFrames = minOf(5 * fps, frames / 2).coerceAtLeast(1)
        var videoTrack = -1
        var audioTrack = -1
        var next = 0
        var done = false

        while (!done) {
            coroutineContext.ensureActive()
            if (next <= frames) {
                val input = encoder.dequeueInputBuffer(10_000)
                if (input >= 0) {
                    val timeUs = next * 1_000_000L / fps
                    if (next == frames) {
                        encoder.queueInputBuffer(input, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    } else {
                        val src = still ?: bouquetSeed?.let { renderBouquet(it, timeUs / 1_000_000f) }
                            ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: first
                        val assemble = if (particles) next / minOf(3f * fps, frames / 2f) else 1f
                        // Zoom in to 2x and back out over the whole clip
                        val z = if (zoom) 1f + kotlin.math.sin(Math.PI * next / frames).toFloat() else 1f
                        canvas.save()
                        canvas.scale(z, z, fullW / 2f, fullH / 2f)
                        drawAscii(canvas, src, cols, rows, useColor, text, if (drawIn) next.toFloat() / introFrames else 1f, assemble)
                        canvas.restore()
                        if (src !== first) src.recycle()
                        frame.getPixels(pixels, 0, w, 0, 0, w, h)
                        fillYuv(encoder.getInputImage(input)!!, pixels, w, h)
                        encoder.queueInputBuffer(input, 0, w * h * 3 / 2, timeUs, 0)
                        onProgress((next + 1f) / frames)
                    }
                    next++
                }
            }
            while (true) {
                val index = encoder.dequeueOutputBuffer(info, 10_000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    videoTrack = out.addTrack(encoder.outputFormat)
                    audioFormat?.let { audioTrack = out.addTrack(it) }
                    out.start()
                } else if (index >= 0) {
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!config && info.size > 0) {
                        out.writeSampleData(videoTrack, encoder.getOutputBuffer(index)!!, info)
                    }
                    encoder.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        done = true
                        break
                    }
                } else break
            }
        }

        if (audioTrack >= 0) {
            val buffer = ByteBuffer.allocate(1 shl 20)
            val sample = MediaCodec.BufferInfo()
            while (true) {
                val size = audio.readSampleData(buffer, 0)
                if (size < 0 || audio.sampleTime > durationMs * 1000) break
                sample.set(0, size, audio.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                out.writeSampleData(audioTrack, buffer, sample)
                audio.advance()
            }
        }
        out.stop()
        return file
    } finally {
        runCatching { codec?.stop() }
        codec?.release()
        runCatching { muxer?.release() }
        audio.release()
        retriever.release()
    }
}

private fun fillYuv(image: android.media.Image, pixels: IntArray, w: Int, h: Int) {
    val (yPlane, uPlane, vPlane) = image.planes
    for (j in 0 until h) {
        for (i in 0 until w) {
            val p = pixels[j * w + i]
            val r = p shr 16 and 255
            val g = p shr 8 and 255
            val b = p and 255
            val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
            yPlane.buffer.put(j * yPlane.rowStride + i * yPlane.pixelStride, y.toByte())
            if (i % 2 == 0 && j % 2 == 0) {
                val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                uPlane.buffer.put(j / 2 * uPlane.rowStride + i / 2 * uPlane.pixelStride, u.toByte())
                vPlane.buffer.put(j / 2 * vPlane.rowStride + i / 2 * vPlane.pixelStride, v.toByte())
            }
        }
    }
}

private fun saveVideoToGallery(context: android.content.Context, file: File): Boolean {
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AsciiArt")
        }
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    return try {
        resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        true
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        false
    }
}

private fun saveBitmapToGallery(context: android.content.Context, bitmap: Bitmap): Boolean {
    val filename = "ASCII_${System.currentTimeMillis()}.png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, filename)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AsciiArt")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    return try {
        resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        true
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        false
    }
}
