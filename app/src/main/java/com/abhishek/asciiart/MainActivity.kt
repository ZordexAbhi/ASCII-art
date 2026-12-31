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
    var cols by remember { mutableFloatStateOf(140f) }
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
    var sceneId by remember { mutableIntStateOf(0) }

    // null = normal symbols
    fun words(): String? = if (useText) customText.replace("\n", " ").trim().ifEmpty { null }?.plus(" ") else null

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun makeVideo(uri: Uri?, still: Bitmap? = null, seed: Int? = null, scene: Int = 0) {
        scope.launch {
            isProcessing = true
            progress = 0f
            videoFile = null
            asciiBitmap = null
            try {
                videoFile = withContext(Dispatchers.Default) {
                    convertVideo(context, uri, still, seed, scene, cols.toInt(), useColor, words(), drawIn, particles, zoom) { progress = it }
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
            valueRange = 50f..200f,
            steps = 14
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
                    if (seed != null) makeVideo(null, null, seed, sceneId)
                    else if (video != null) makeVideo(video) else sourceBitmap?.let { makePhoto(it) }
                }
            ) {
                Text("Redo")
            }
        }

        Spacer(Modifier.height(10.dp))

        Text("Scenes (new one each time)", color = Color.White)
        listOf("Bouquet", "Fireworks", "Sakura", "Rose").withIndex().chunked(2).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowItems.forEach { (index, name) ->
                    Button(
                        enabled = !isProcessing,
                        onClick = {
                            val seed = Random.nextInt()
                            bouquetSeed = seed
                            sceneId = index
                            videoUri = null
                            sourceBitmap = null
                            makeVideo(null, null, seed, index)
                        }
                    ) { Text(name) }
                }
            }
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
        Spacer(Modifier.height(80.dp))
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
    for (i in 0 until 30) {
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
    for (i in 0 until 40) {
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
                if (open > 0.5f) for (sp in 0 until 4) {
                    val spot = c + dir * (size * (0.35f + sp * 0.12f)) + side * (size * 0.05f * (if (sp % 2 == 0) 1f else -1f))
                    val sv = view(spot)
                    front.add(DrawItem(sv.z + 4f) { cn ->
                        fill.color = android.graphics.Color.rgb(150, 20, 70)
                        cn.drawCircle(sx(sv), sy(sv), size * 0.025f, fill)
                    })
                }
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
    fun butterfly(ph: Float, hb: Float, rad: Float, spd: Float) {
        val bt = t * 0.55f * spd + ph
        val flutter = 25f * sin(t * 9f + ph)
        val bp = Vec3(rad * sin(bt), 640f + 120f * sin(bt * 1.7f) + flutter, rad * 0.98f * cos(bt))
        val fwd = Vec3(cos(bt), 0f, -sin(bt)).unit() * (if (spd < 0f) -1f else 1f)
        val right = fwd.cross(up).unit()
        val flap = 0.15f + 0.9f * abs(sin(t * 14f))
        for (sg in listOf(1f, -1f)) {
            val w = right * (sg * cos(flap)) + up * sin(flap)
            val upper = (w + fwd * 0.4f).unit()
            val lower = (w - fwd * 0.6f).unit()
            petal(front, bp + fwd * 6f, upper, upper, fwd, 115f, 50f, hb, 0.85f, 0.95f)
            petal(front, bp - fwd * 4f, lower, lower, fwd, 80f, 38f, hb - 10f, 0.8f, 0.9f)
        }
        val head = view(bp + fwd * 30f)
        val tail = view(bp - fwd * 28f)
        front.add(DrawItem(view(bp).z + 2f) { cn ->
            line.strokeWidth = 9f
            line.color = android.graphics.Color.rgb(30, 30, 50)
            cn.drawLine(sx(head), sy(head), sx(tail), sy(tail), line)
        })
    }
    butterfly(0f, 210f, 430f, 1f)
    butterfly(2.6f, 285f, 480f, -0.8f)

    // falling petals
    for (i in 0 until 28) {
        val life = 6f + rnd.nextFloat() * 4f
        val off = rnd.nextFloat() * life
        val x0 = rnd.nextFloat() * 500f - 250f
        val z0 = rnd.nextFloat() * 500f - 250f
        val ph2 = rnd.nextFloat() * TAU
        val a = (t + off) % life
        val pv = view(Vec3(x0 + 40f * sin(a * 1.2f + ph2), 650f - a / life * 1000f, z0 + 40f * cos(a * 1.1f + ph2)))
        front.add(DrawItem(pv.z + 5f) { cn ->
            fill.color = hsv(hue, 0.4f, 1f)
            cn.drawOval(sx(pv) - 6f, sy(pv) - 3f, sx(pv) + 6f, sy(pv) + 3f, fill)
        })
    }
    // twinkling sparkles
    for (i in 0 until 50) {
        val a = rnd.nextFloat() * TAU
        val d = rnd.nextFloat() * 380f
        val sv = view(Vec3(cos(a) * d, 200f + rnd.nextFloat() * 520f, sin(a) * d))
        val tw = abs(sin(t * 3f + i))
        front.add(DrawItem(sv.z + 6f) { cn ->
            fill.color = android.graphics.Color.argb((255 * tw * tw).toInt(), 255, 255, 255)
            cn.drawCircle(sx(sv), sy(sv), 2.6f, fill)
        })
    }

    back.sortBy { it.depth }
    back.forEach { it.draw(canvas) }
    front.sortBy { it.depth }
    front.forEach { it.draw(canvas) }
    return bmp
}

private fun ease(a: Float, b: Float, x: Float): Float {
    val k = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return k * k * (3f - 2f * k)
}

private fun mixColor(a: Int, b: Int, k: Float): Int {
    val c = android.graphics.Color.rgb(0, 0, 0)
    fun m(x: Int, y: Int) = (x * (1f - k) + y * k).toInt().coerceIn(0, 255)
    return android.graphics.Color.rgb(
        m(android.graphics.Color.red(a), android.graphics.Color.red(b)),
        m(android.graphics.Color.green(a), android.graphics.Color.green(b)),
        m(android.graphics.Color.blue(a), android.graphics.Color.blue(b))
    ) + 0 * c
}

private fun hash01(i: Int, salt: Int): Float {
    var h = i * 374761393 + salt * 668265263
    h = (h xor (h ushr 13)) * 1274126177.toInt()
    h = h xor (h ushr 16)
    return (h and 0xFFFFFF) / 16777216f
}

private const val GOLDEN = 2.3999631f

private class RosePhase(val start: Float, val fn: String, val status: String, val lines: List<String>)

private val ROSE_PHASES = listOf(
    RosePhase(0f, "grow_stem()", "growing stem", listOf(
        "def grow_stem(t):",
        "    '''A bent tube: lines of code climbing towards the flower.'''",
        "    y = np.linspace(-1.95, 0.03, 90)",
        "    bend = 0.16 * np.sin(1.1 * y) + 0.012 * np.sin(0.8 * y + t)",
        "    path = np.stack([bend, y, 0.05 * np.sin(1.4 * y)], -1)",
        "    return tube(path, radius=0.04 + 0.055 * smooth(-0.22, 0.03, y))"
    )),
    RosePhase(2f, "grow_leaves()", "unfurling leaves", listOf(
        "def grow_leaves(t):",
        "    '''Serrated blades: height, heading, length, lift each.'''",
        "    for h, a, L, lift in LEAVES:",
        "        blade = np.linspace(0, 1, 24)",
        "        droop = lift - 1.2 * blade",
        "        edge = 1 + 0.18 * np.sin(60 * blade)",
        "        place(blade, droop, edge * width(blade))"
    )),
    RosePhase(3.6f, "grow_petals()", "forming petals", listOf(
        "PETALS = 42",
        "GOLDEN = np.pi * (3 - np.sqrt(5))",
        "def grow_petals(bloom, t):",
        "    for k in range(PETALS):",
        "        turn = k * GOLDEN",
        "        spread = lerp(0.2, 1.4, bloom * q)",
        "        radius = np.cumsum(np.sin(spread)) * step"
    )),
    RosePhase(6.2f, "pose()", "blooming", listOf(
        "def pose(self, t):",
        "    bloom = 0.16 + 0.84 * smooth(5.6, 11.4, t)",
        "    breath = 0.012 * np.sin(1.6 * t)",
        "    sway = 0.030 * np.sin(0.9 * t)",
        "    parts = {'petals': grow_petals(bloom, t),",
        "             'stem': grow_stem(t),",
        "             'leaves': grow_leaves(t)}"
    )),
    RosePhase(9f, "drift()", "releasing glyphs", listOf(
        "def drift(age, home, normal, seed, t):",
        "    '''Detach characters: they peel off, rise and dissolve.'''",
        "    a = np.maximum(age, 0)[:, None]",
        "    push = normal * (0.25 + 0.05 * a ** 2)",
        "    rise = np.array([0.0, 0.16, 0.0]) * a",
        "    return home + push + rise + wind"
    )),
    RosePhase(11.6f, "render_frame()", "rendering", listOf(
        "def render_frame(self, frame):",
        "    '''Python objects in, one finished image out.'''",
        "    t = frame / self.timeline.fps",
        "    self.camera.look(*self.episode.camera(t))",
        "    pose = self.episode.pose(t)",
        "    letters = self.place_letters(pose, t)",
        "    return self.composite(glow, t)"
    ))
)

// A rose built only from letters: the stem climbs, a bud forms from
// scattered glyphs, 42 petals bloom along a golden spiral, and letters peel off.
private fun renderRose(seed: Int, t: Float, totalSeconds: Float): Bitmap {
    val W = 900
    val H = 1200
    val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    cv.drawColor(android.graphics.Color.rgb(2, 3, 6))

    val cap = 24000
    val sxA = FloatArray(cap)
    val syA = FloatArray(cap)
    val dpA = FloatArray(cap)
    val colA = IntArray(cap)
    val chA = CharArray(cap)
    var n = 0
    var total = 0

    val yaw = 0.55f * sin(t * 0.33f + seed % 7)
    val cy = cos(yaw)
    val sy = sin(yaw)
    val pitch = 0.3f
    val cp = cos(pitch)
    val sp = sin(pitch)
    val light = Vec3(-0.4f, 0.65f, 0.65f).unit()

    val letters = "ROSEPETALBLOOM"
    val digits = "01{}[]<>/#"

    fun hsvC(h: Float, s: Float, v: Float, a: Float): Int {
        val c = android.graphics.Color.HSVToColor(floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
        return android.graphics.Color.argb((255 * a).toInt().coerceIn(0, 255), android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c))
    }

    fun add(p: Vec3, nrm: Vec3, h: Float, s: Float, v: Float, a: Float, ch: Char) {
        total++
        if (a <= 0.02f || n >= cap) return
        val x1 = p.x * cy + p.z * sy
        val z1 = -p.x * sy + p.z * cy
        val y2 = p.y * cp - z1 * sp
        val z2 = p.y * sp + z1 * cp
        val f = 6.5f / (6.5f - z2)
        sxA[n] = 450f + x1 * f * 250f
        syA[n] = 440f - y2 * f * 250f
        dpA[n] = z2
        val nx = nrm.x * cy + nrm.z * sy
        val nz = -nrm.x * sy + nrm.z * cy
        val ny = nrm.y * cp - nz * sp
        val nz2 = nrm.y * sp + nz * cp
        val lit = abs(nx * light.x + ny * light.y + nz2 * light.z)
        colA[n] = hsvC(h, s, v * (0.3f + 0.7f * lit), a)
        chA[n] = ch
        n++
    }

    fun stemAt(s: Float): Vec3 {
        val y = -1.95f + 1.98f * s
        return Vec3(0.16f * sin(1.1f * y) + 0.03f * sin(0.9f * t - y), y, 0.05f * sin(1.4f * y + 1f))
    }
    val c = stemAt(1f)
    val up = Vec3(0f, 1f, 0f)

    // soft pink glow behind the flower
    run {
        val bl = ease(3.5f, 8f, t)
        val gx = 450f
        val gy = 440f - c.y * 250f
        val gp = Paint(Paint.ANTI_ALIAS_FLAG)
        gp.shader = RadialGradient(
            gx, gy, 330f,
            android.graphics.Color.argb((55 * bl).toInt(), 255, 40, 120),
            android.graphics.Color.argb(0, 255, 40, 120), Shader.TileMode.CLAMP
        )
        cv.drawCircle(gx, gy, 330f, gp)
    }

    // ---- stem ----
    val grown = ease(0f, 3f, t)
    val ns = 100
    for (i in 0..ns) {
        val s = i.toFloat() / ns
        if (s > grown) break
        val p0 = stemAt(s)
        val p1 = stemAt((s + 0.01f).coerceAtMost(1f))
        val r = 0.04f + 0.012f * s
        val tip = ((s - (grown - 0.07f)) / 0.07f).coerceIn(0f, 1f)
        for (k in 0 until 8) {
            val a = k * TAU / 8f + i * 0.7f
            val dir = Vec3(cos(a), 0f, sin(a))
            val home = p0 + dir * r
            val hh = hash01(i * 8 + k, 1)
            val pos = home + Vec3(hh - 0.5f, hash01(i * 8 + k, 2) - 0.3f, hash01(i * 8 + k, 3) - 0.5f) * (0.9f * tip)
            add(pos, dir, 140f, 0.75f, 0.85f, 1f - 0.6f * tip, digits[(i + k) % digits.length])
        }
    }

    // ---- leaves ----
    val leafH = floatArrayOf(0.2f, 0.45f, 0.62f)
    val leafA = floatArrayOf(2.9f, -0.15f, 2.3f)
    val leafL = floatArrayOf(0.85f, 0.95f, 0.6f)
    for (li in 0 until 3) {
        val g = ease(1.6f + li * 0.6f, 4.2f + li * 0.6f, t)
        if (g <= 0f) continue
        val base = stemAt(leafH[li])
        val rad = Vec3(cos(leafA[li]), 0f, sin(leafA[li]))
        val tan = Vec3(-sin(leafA[li]), 0f, cos(leafA[li]))
        var pos = base
        val nu = 26
        for (j in 0..nu) {
            val u = j.toFloat() / nu
            val el = 0.55f - 1.25f * u
            val dir = (rad * cos(el) + up * sin(el)).unit()
            pos = pos + dir * (leafL[li] * g / nu)
            val w = 0.19f * sin(PI.toFloat() * u.pow(0.8f)) * (1f + 0.2f * sin(u * 70f)) * g
            val nrm = tan.cross(dir).unit()
            for (m in -5..5) {
                val v = m / 5f
                val q = pos + tan * (v * w) + up * (-abs(v) * 0.04f)
                val vein = if (abs(v) < 0.12f) 0.25f else 0f
                val hh = hash01(li * 1000 + j * 11 + m, 4)
                val sc = if (g < 1f) (1f - g) * 0.5f else 0f
                add(q + Vec3(hh - 0.5f, hh * 0.5f, 0.5f - hh) * sc, nrm, 135f + 10f * v, 0.72f - vein, 0.72f + vein, g, digits[(j + m + 8) % digits.length])
            }
        }
    }

    // ---- sepals under the flower ----
    for (k in 0 until 5) {
        val g = ease(3.2f, 5f, t)
        if (g <= 0f) break
        val ph = k * TAU / 5f + 0.4f
        val rad = Vec3(cos(ph), 0f, sin(ph))
        val tan = Vec3(-sin(ph), 0f, cos(ph))
        var pos = c + up * -0.03f
        for (j in 0..10) {
            val u = j / 10f
            val el = -0.5f - 0.6f * ease(5f, 10f, t) * 0.6f - 0.5f * u
            val dir = (rad * cos(el) + up * sin(el)).unit()
            pos = pos + dir * (0.3f * g / 10f)
            val w = 0.05f * sin(PI.toFloat() * u.pow(0.7f)) * g
            for (m in -2..2) add(pos + tan * (m / 2f * w), rad, 140f, 0.8f, 0.8f, g, digits[(j + m + 4) % digits.length])
        }
    }

    // ---- petals ----
    val bloom = ease(4.2f, 11.6f, t) * 0.9f + 0.1f * ease(3.2f, 5f, t)
    val driftOn = ease(8.6f, 10f, t)
    val npet = 42
    val nu = 22
    val nv = 17
    val spine = Array(nu + 1) { Vec3(0f, 0f, 0f) }
    val spineDir = Array(nu + 1) { Vec3(0f, 1f, 0f) }
    for (k in 0 until npet) {
        val q = k / (npet - 1f)
        val phi = k * GOLDEN
        val rad = Vec3(cos(phi), 0f, sin(phi))
        val tan = Vec3(-sin(phi), 0f, cos(phi))
        val open = ease(0f, 1f, (bloom - 0.62f * (1f - q)) / 0.4f)
        val r0 = 0.035f + 0.2f * q + 0.1f * q * open
        val len = 0.5f + 0.5f * q
        val a0 = 0.04f + open * (0.15f + 0.95f * q) + 0.03f * sin(t * 1.6f + k)
        val curl = 0.1f + open * (0.2f + 1.25f * q)
        var p = c + up * (0.01f * k.toFloat() / npet) + rad * r0
        for (j in 0..nu) {
            val u = j.toFloat() / nu
            val al = a0 + curl * u
            val d = (up * cos(al) + rad * sin(al)).unit()
            spine[j] = p
            spineDir[j] = d
            p = p + d * (len / nu)
        }
        val start = 2.2f + 1.8f * hash01(k, 9)
        val asm = ease(start, start + 1.8f, t)
        val width = 0.3f + 0.24f * q
        val hue = 338f + 10f * hash01(k, 5) - 14f * (1f - q)
        for (j in 0..nu) {
            val u = j.toFloat() / nu
            val w = width * sqrt(u) * (1f - 0.55f * u.pow(4))
            val spt = spine[j]
            val d = spineDir[j]
            val nrm = tan.cross(d).unit()
            for (m in 0 until nv) {
                val v = m / (nv - 1f) * 2f - 1f
                val hf = 1f - 0.18f * v * v
                val ruffle = 0.028f * open * sin(9f * v + 3f * phi) * u * u
                var home = spt + tan * (v * w) - rad * (0.3f * v * v * w * (1f - 0.5f * open)) + nrm * ruffle
                if (hf < 1f) home = home - d * ((1f - hf) * (len / nu) * (nu - j) * 0.6f * u)
                val id = k * 1000 + j * 40 + m
                val h1 = hash01(id, 6)
                var pos = home
                var al = asm
                if (asm < 1f) {
                    pos = home + Vec3(h1 - 0.5f, hash01(id, 7) - 0.15f, hash01(id, 8) - 0.5f) * (1.4f * (1f - asm))
                }
                // letters peel off the flower and dissolve
                if (driftOn > 0f && h1 < 0.16f) {
                    val age = ((t - 8.6f) * 0.55f + hash01(id, 10) * 3f) % 3f
                    val ag = age.coerceAtLeast(0f)
                    pos = pos + nrm * (0.25f * ag + 0.05f * ag * ag) * driftOn + Vec3(0.08f * ag, 0.16f * ag, 0.02f * ag) * driftOn
                    al = asm * (1f - (ag / 3f) * driftOn)
                }
                val shade = 0.55f + 0.45f * u
                add(pos, nrm, hue, 0.82f - 0.25f * (1f - u) * 0.3f, (0.5f + 0.5f * q) * shade + 0.2f, al, letters[(k * 3 + j + m) % letters.length])
            }
        }
    }

    // ---- sort far to near and draw glyphs ----
    val keys = LongArray(n) { i ->
        (((dpA[i] + 10f) * 10000f).toLong() shl 20) or i.toLong()
    }
    keys.sort()
    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = 11f
        textAlign = Paint.Align.CENTER
    }
    val buf = CharArray(1)
    for (key in keys) {
        val i = (key and 0xFFFFF).toInt()
        tp.color = colA[i]
        buf[0] = chA[i]
        cv.drawText(buf, 0, 1, sxA[i], syA[i] + 4f, tp)
    }

    // ---- code panel ----
    val py0 = 930f
    val panel = Paint(Paint.ANTI_ALIAS_FLAG)
    panel.color = android.graphics.Color.rgb(8, 10, 16)
    cv.drawRect(0f, py0, W.toFloat(), H.toFloat(), panel)
    panel.color = android.graphics.Color.rgb(30, 34, 46)
    cv.drawRect(0f, py0, W.toFloat(), py0 + 2f, panel)
    var idx = ROSE_PHASES.indexOfLast { t >= it.start }.coerceAtLeast(0)
    val ph = ROSE_PHASES[idx]
    val end = if (idx + 1 < ROSE_PHASES.size) ROSE_PHASES[idx + 1].start else totalSeconds
    val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textSize = 17f }
    txt.color = android.graphics.Color.rgb(170, 175, 190)
    cv.drawText("episodes/rose.py > ${ph.fn}", 24f, py0 + 36f, txt)
    txt.color = android.graphics.Color.rgb(90, 230, 150)
    txt.textAlign = Paint.Align.RIGHT
    cv.drawText("● ${ph.status}", W - 24f, py0 + 36f, txt)
    txt.textAlign = Paint.Align.LEFT
    val allChars = ph.lines.sumOf { it.length }
    var shown = (((t - ph.start) / (end - ph.start) * 1.5f).coerceIn(0f, 1f) * allChars).toInt()
    val keyword = Regex("^(\\s*)(def|for|return|PETALS|GOLDEN)\\b")
    var ly = py0 + 82f
    for ((ln, line) in ph.lines.withIndex()) {
        val part = line.take(shown.coerceAtLeast(0))
        shown -= line.length
        txt.color = android.graphics.Color.rgb(70, 75, 95)
        cv.drawText("${ln + 40}", 24f, ly, txt)
        txt.color = if (keyword.containsMatchIn(line)) android.graphics.Color.rgb(200, 150, 255) else android.graphics.Color.rgb(215, 220, 230)
        cv.drawText(part, 84f, ly, txt)
        if (part.length < line.length || (shown < 0 && part.isNotEmpty())) {
            if (part.length < line.length) {
                val w = txt.measureText(part)
                txt.color = android.graphics.Color.rgb(90, 230, 150)
                cv.drawRect(84f + w, ly - 14f, 84f + w + 9f, ly + 3f, txt)
                break
            }
        }
        ly += 27f
    }
    val frameNow = (t * 15f).toInt()
    val frameAll = (totalSeconds * 15f).toInt()
    txt.color = android.graphics.Color.rgb(120, 125, 145)
    txt.textSize = 15f
    cv.drawText("frame ${"%03d".format(frameNow)}/$frameAll", 24f, H - 26f, txt)
    val bw = 360f
    panel.color = android.graphics.Color.rgb(30, 34, 46)
    cv.drawRect(300f, H - 38f, 300f + bw, H - 28f, panel)
    panel.color = android.graphics.Color.rgb(90, 230, 150)
    cv.drawRect(300f, H - 38f, 300f + bw * (t / totalSeconds).coerceIn(0f, 1f), H - 28f, panel)
    txt.textAlign = Paint.Align.RIGHT
    cv.drawText("%,d / %,d glyphs".format(n, total), W - 24f, H - 26f, txt)
    return bmp
}

private fun drawCodePanel(
    cv: Canvas, W: Int, H: Int, file: String, phases: List<RosePhase>,
    t: Float, totalSeconds: Float, n: Int, total: Int
) {
    val py0 = 930f
    val panel = Paint(Paint.ANTI_ALIAS_FLAG)
    panel.color = android.graphics.Color.rgb(8, 10, 16)
    cv.drawRect(0f, py0, W.toFloat(), H.toFloat(), panel)
    panel.color = android.graphics.Color.rgb(30, 34, 46)
    cv.drawRect(0f, py0, W.toFloat(), py0 + 2f, panel)
    val idx = phases.indexOfLast { t >= it.start }.coerceAtLeast(0)
    val ph = phases[idx]
    val end = if (idx + 1 < phases.size) phases[idx + 1].start else totalSeconds
    val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textSize = 17f }
    txt.color = android.graphics.Color.rgb(170, 175, 190)
    cv.drawText("$file > ${ph.fn}", 24f, py0 + 36f, txt)
    txt.color = android.graphics.Color.rgb(90, 230, 150)
    txt.textAlign = Paint.Align.RIGHT
    cv.drawText("● ${ph.status}", W - 24f, py0 + 36f, txt)
    txt.textAlign = Paint.Align.LEFT
    val allChars = ph.lines.sumOf { it.length }
    var shown = (((t - ph.start) / (end - ph.start) * 1.5f).coerceIn(0f, 1f) * allChars).toInt()
    val keyword = Regex("^(\\s*)(def|for|return)\\b")
    var ly = py0 + 82f
    for ((ln, line) in ph.lines.withIndex()) {
        val part = line.take(shown.coerceAtLeast(0))
        shown -= line.length
        txt.color = android.graphics.Color.rgb(70, 75, 95)
        cv.drawText("${ln + 40}", 24f, ly, txt)
        txt.color = if (keyword.containsMatchIn(line)) android.graphics.Color.rgb(200, 150, 255) else android.graphics.Color.rgb(215, 220, 230)
        cv.drawText(part, 84f, ly, txt)
        if (part.length < line.length) {
            val w = txt.measureText(part)
            txt.color = android.graphics.Color.rgb(90, 230, 150)
            cv.drawRect(84f + w, ly - 14f, 84f + w + 9f, ly + 3f, txt)
            break
        }
        ly += 27f
    }
    txt.color = android.graphics.Color.rgb(120, 125, 145)
    txt.textSize = 15f
    cv.drawText("frame ${"%03d".format((t * 15f).toInt())}/${(totalSeconds * 15f).toInt()}", 24f, H - 26f, txt)
    panel.color = android.graphics.Color.rgb(30, 34, 46)
    cv.drawRect(300f, H - 38f, 660f, H - 28f, panel)
    panel.color = android.graphics.Color.rgb(90, 230, 150)
    cv.drawRect(300f, H - 38f, 300f + 360f * (t / totalSeconds).coerceIn(0f, 1f), H - 28f, panel)
    txt.textAlign = Paint.Align.RIGHT
    cv.drawText("%,d / %,d glyphs".format(n, total), W - 24f, H - 26f, txt)
}

private val BOUQUET_PHASES = listOf(
    RosePhase(0f, "wrap_paper()", "folding paper", listOf(
        "def wrap_paper(t):",
        "    '''A cone of letters, folded into 14 facets.'''",
        "    s = np.linspace(0, 1, 50)[:, None]",
        "    a = np.linspace(0, TAU, 120)[None, :]",
        "    r = 1.05 * s * (1 + 0.07 * s * np.sin(5 * a + 1))",
        "    return np.stack([r * np.cos(a), -1.95 + 2.1 * s, r * np.sin(a)], -1)"
    )),
    RosePhase(2.6f, "grow_leaves()", "unfurling leaves", listOf(
        "def grow_leaves(t):",
        "    '''Serrated blades fan out from the heart of the bouquet.'''",
        "    for i in range(15):",
        "        lift = lerp(0.55, 1.0, rng.random())",
        "        droop = lift - 0.8 * blade",
        "        place(blade, droop, 0.2 * np.sin(np.pi * blade ** 0.8))"
    )),
    RosePhase(4.2f, "plant_flowers()", "planting flowers", listOf(
        "def plant_flowers(rng):",
        "    spots = poisson_disc(dome, min_dist=0.36)",
        "    for pos in spots:",
        "        axis = normalize(pos - dome.center)",
        "        kind = lily if rng.random() < 0.5 else rose",
        "        yield kind(pos, axis, size=rng.uniform(0.3, 0.6))"
    )),
    RosePhase(6.6f, "bloom()", "blooming", listOf(
        "def bloom(flower, t):",
        "    open = smooth(flower.delay, flower.delay + 3.5, t)",
        "    breath = 0.012 * np.sin(1.6 * t + flower.phase)",
        "    for k, petal in enumerate(flower.petals):",
        "        petal.spread = lerp(0.12, 0.9 + 0.6 * petal.q, open + breath)",
        "        petal.curl = 0.35 + 0.6 * open"
    )),
    RosePhase(9f, "fly_butterflies()", "butterflies", listOf(
        "def fly_butterflies(t):",
        "    for phase, speed in ((0.0, 1.0), (2.6, -0.8)):",
        "        angle = t * 0.55 * speed + phase",
        "        flap = 0.15 + 0.9 * abs(np.sin(t * 14))",
        "        yield wings(path(angle), flap)"
    )),
    RosePhase(11.4f, "drift()", "releasing glyphs", listOf(
        "def drift(age, home, normal, seed, t):",
        "    '''Detach characters: they peel off, rise and dissolve.'''",
        "    a = np.maximum(age, 0)[:, None]",
        "    push = normal * (0.25 + 0.05 * a ** 2)",
        "    return home + push + rise * a + wind"
    ))
)

private fun renderBouquetGlyphs(seed: Int, t: Float, totalSeconds: Float): Bitmap {
    val rnd = Random(seed)
    val W = 900
    val H = 1200
    val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    cv.drawColor(android.graphics.Color.rgb(2, 3, 6))

    val cap = 44000
    val sxA = FloatArray(cap)
    val syA = FloatArray(cap)
    val dpA = FloatArray(cap)
    val colA = IntArray(cap)
    val chA = CharArray(cap)
    var n = 0
    var total = 0

    val yaw = t * 0.32f + (seed % 6)
    val cy = cos(yaw)
    val sy = sin(yaw)
    val pitch = 0.28f
    val cp = cos(pitch)
    val sp = sin(pitch)
    val light = Vec3(-0.4f, 0.65f, 0.65f).unit()
    val up = Vec3(0f, 1f, 0f)

    fun hsvC(h: Float, s: Float, v: Float, a: Float): Int {
        val c = android.graphics.Color.HSVToColor(floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
        return android.graphics.Color.argb((255 * a).toInt().coerceIn(0, 255), android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c))
    }

    fun add(p: Vec3, nrm: Vec3, h: Float, s: Float, v: Float, a: Float, ch: Char) {
        total++
        if (a <= 0.02f || n >= cap) return
        val x1 = p.x * cy + p.z * sy
        val z1 = -p.x * sy + p.z * cy
        val y2 = p.y * cp - z1 * sp
        val z2 = p.y * sp + z1 * cp
        val f = 7f / (7f - z2)
        sxA[n] = 450f + x1 * f * 235f
        syA[n] = 410f - y2 * f * 235f
        dpA[n] = z2
        val nx = nrm.x * cy + nrm.z * sy
        val nz = -nrm.x * sy + nrm.z * cy
        val ny = nrm.y * cp - nz * sp
        val nz2 = nrm.y * sp + nz * cp
        val lit = abs(nx * light.x + ny * light.y + nz2 * light.z)
        colA[n] = hsvC(h, s, v * (0.3f + 0.7f * lit), a)
        chA[n] = ch
        n++
    }

    val driftOn = ease(10f, 11.6f, t)
    val LET = "BOUQUETFLORA"
    val DIG = "01{}[]<>/#"

    // A curved sheet of letters: petal, leaf or wing
    fun blade(
        base: Vec3, d0: Vec3, d1: Vec3, side: Vec3, len: Float, w0: Float, nu: Int, nv: Int,
        h: Float, s: Float, v: Float, a: Float, id0: Int, chars: String, shape: Int, flowerDrift: Boolean
    ) {
        if (a <= 0f || len <= 0f) return
        var p = base
        for (j in 0..nu) {
            val u = j.toFloat() / nu
            val d = (d0 * (1f - u) + d1 * u).unit()
            val w = w0 * when (shape) {
                0 -> sin(PI.toFloat() * u.pow(0.75f)) * (1f - 0.25f * u)
                1 -> sqrt(u) * (1f - 0.55f * u.pow(4))
                2 -> sin(PI.toFloat() * u.pow(0.8f)) * (1f + 0.2f * sin(u * 60f))
                else -> sin(PI.toFloat() * u.pow(0.6f))
            }
            val nrm = side.cross(d).unit()
            for (m in 0 until nv) {
                val vv = m / (nv - 1f) * 2f - 1f
                val id = id0 + j * 53 + m
                val h1 = hash01(id, 41)
                val home = p + side * (vv * w) + nrm * (0.03f * vv * vv * len)
                var pos = home
                var al = a
                if (a < 1f) pos = home + Vec3(h1 - 0.5f, hash01(id, 42) - 0.15f, hash01(id, 43) - 0.5f) * (1.3f * (1f - a))
                if (flowerDrift && driftOn > 0f && h1 < 0.14f) {
                    val ag = (((t - 10f) * 0.55f + hash01(id, 44) * 3f) % 3f).coerceAtLeast(0f)
                    pos = pos + nrm * ((0.25f * ag + 0.05f * ag * ag) * driftOn) + Vec3(0.08f * ag, 0.16f * ag, 0.02f * ag) * driftOn
                    al = a * (1f - ag / 3f * driftOn)
                }
                var hh = h
                var ss = s * (1f - 0.3f * abs(vv).pow(3))
                var vb = v * (0.72f + 0.28f * u)
                if (abs(vv) < 0.1f) {
                    vb *= 0.82f
                    ss = (ss + 0.15f).coerceAtMost(1f)
                }
                if (shape == 0 && abs(vv) < 0.65f && u > 0.2f && u < 0.75f && hash01(id, 45) < 0.07f) {
                    hh -= 12f
                    ss = 0.95f
                    vb = 0.5f
                }
                add(pos, nrm, hh, ss, vb, al, chars[Math.floorMod(j + m + id0, chars.length)])
            }
            p = p + d * (len / nu)
        }
    }

    val hues = floatArrayOf(335f, 350f, 12f, 285f, 205f)
    val hue = hues[rnd.nextInt(hues.size)]
    val paperHue = hue + 8f

    // ---- wrapping paper: a folded cone of slanted letters ----
    val grown = ease(0f, 2.6f, t)
    val rows = 50
    val cols = 120
    for (i in 0..rows) {
        val s = i.toFloat() / rows
        if (s > grown) break
        val y = -1.95f + 2.1f * s
        val rr = 1.05f * s
        val tip = ((s - (grown - 0.08f)) / 0.08f).coerceIn(0f, 1f)
        for (j in 0 until cols) {
            val a = j * TAU / cols
            val wob = 1f + (0.07f * sin(5f * a + 1f) + 0.04f * sin(11f * a)) * s
            val pos0 = Vec3(rr * wob * cos(a), y + 0.05f * sin(3f * a) * s * s, rr * wob * sin(a))
            val nrm = Vec3(cos(a), 0.35f, sin(a)).unit()
            val facet = if ((a / (TAU / 14f)).toInt() % 2 == 0) 1f else 0.78f
            val id = i * cols + j
            var pos = pos0
            if (tip > 0f) pos = pos0 + Vec3(hash01(id, 21) - 0.5f, hash01(id, 22) - 0.3f, hash01(id, 23) - 0.5f) * (0.8f * tip)
            add(pos, nrm, paperHue + 8f * sin(a * 3f), 0.3f, 0.78f * facet, 1f - 0.6f * tip, "/|\\=-"[(i + j) % 5])
        }
    }

    // ---- ribbon band and bow ----
    if (grown > 0.3f) {
        val ra = ease(1.6f, 3f, t)
        for (r in 0 until 4) {
            val s = 0.26f + r * 0.012f
            val y = -1.95f + 2.1f * s
            for (j in 0 until 110) {
                val a = j * TAU / 110f
                val rr = 1.05f * s * 1.02f
                add(Vec3(rr * cos(a), y, rr * sin(a)), Vec3(cos(a), 0.2f, sin(a)), 30f, 0.1f, 0.95f, ra, "=#"[(j + r) % 2])
            }
        }
        val ang = 0.5f
        val rs = 1.05f * 0.28f * 1.03f
        val by = -1.95f + 2.1f * 0.28f
        val o = Vec3(cos(ang), 0f, sin(ang))
        val tg = Vec3(-sin(ang), 0f, cos(ang))
        val bc = Vec3(rs * cos(ang), by, rs * sin(ang))
        for (sg in listOf(1f, -1f)) {
            val dA = (tg * sg + o * 0.4f + up * 0.55f).unit()
            val dB = (tg * (sg * 1.1f) + o * 0.5f - up * 0.1f).unit()
            blade(bc, dA, dB, dA.cross(o).unit(), 0.42f, 0.14f, 12, 8, 30f, 0.08f, 0.97f, ra, 7001 + (if (sg > 0) 0 else 400), "RIBN", 3, false)
            val dt = (up * -1f + tg * (sg * 0.3f) + o * 0.5f).unit()
            blade(bc, dt, dt, dt.cross(tg).unit(), 0.45f, 0.06f, 10, 5, 30f, 0.08f, 0.9f, ra, 7900 + (if (sg > 0) 0 else 400), "RIBN", 0, false)
        }
        for (k in 0 until 14) {
            add(bc + Vec3(hash01(k, 51) - 0.5f, hash01(k, 52) - 0.5f, hash01(k, 53) - 0.5f) * 0.1f, o, 30f, 0.1f, 1f, ra, '@')
        }
    }

    // ---- leaves ----
    for (i in 0 until 15) {
        val th = rnd.nextFloat() * TAU
        val e = 0.55f + rnd.nextFloat() * 0.45f
        val d0 = Vec3(cos(th) * cos(e), sin(e), sin(th) * cos(e)).unit()
        val d1 = (d0 + Vec3(0f, -0.9f, 0f)).unit()
        val g = ease(2.6f + i * 0.08f, 5.2f + i * 0.08f, t)
        val lh = 125f + rnd.nextInt(30)
        val len = 1.0f + rnd.nextFloat() * 0.35f
        blade(Vec3(0f, 0.1f, 0f), d0, d1, d0.cross(up).unit(), len * g, 0.2f, 14, 7, lh, 0.65f, 0.5f, g, 3000 + i * 211, DIG, 2, true)
    }

    // ---- flowers ----
    fun lily(cc: Vec3, axis: Vec3, size: Float, open: Float, asm: Float, hh: Float, id: Int, twist: Float) {
        val (ex, ey) = perpBasis(axis)
        for (k in 0 until 6) {
            val beta = twist + k * TAU / 6f
            val radial = ex * cos(beta) + ey * sin(beta)
            val a0 = 0.12f + open * 0.75f
            val a1 = a0 + 0.35f + open * 0.6f
            val d0 = (axis * cos(a0) + radial * sin(a0)).unit()
            val d1 = (axis * cos(a1) + radial * sin(a1)).unit()
            blade(cc, d0, d1, axis.cross(radial).unit(), size, size * 0.26f, 11, 8, hh, 0.7f, 0.95f, asm, id + k * 997, LET, 0, true)
        }
        if (open > 0.35f && asm > 0.9f) {
            val pe = (open - 0.35f) / 0.65f
            for (k in 0 until 6) {
                val beta = twist + 0.5f + k * TAU / 6f
                val radial = ex * cos(beta) + ey * sin(beta)
                val dir = (axis * cos(0.3f) + radial * sin(0.3f + 0.5f * open)).unit()
                for (j in 0..7) {
                    add(cc + dir * (size * 0.8f * pe * j / 7f), radial, 80f, 0.4f, 0.9f, 1f, '|')
                }
                val tipP = cc + dir * (size * 0.8f * pe)
                for (q in 0 until 7) {
                    val o2 = Vec3(hash01(id + k * 9 + q, 61) - 0.5f, hash01(id + k * 9 + q, 62) - 0.5f, hash01(id + k * 9 + q, 63) - 0.5f) * (size * 0.1f)
                    add(tipP + o2, radial, 25f, 0.95f, 0.95f, 1f, '@')
                }
            }
            for (j in 0..6) add(cc + axis * (size * 0.9f * pe * j / 6f), ex, 95f, 0.5f, 0.85f, 1f, ':')
        }
    }

    fun rose(cc: Vec3, axis: Vec3, size: Float, open: Float, asm: Float, hh: Float, id: Int, twist: Float) {
        val (ex, ey) = perpBasis(axis)
        val counts = intArrayOf(3, 4, 4)
        for (ring in 0 until 3) {
            val rr = size * (1f - ring * 0.2f)
            for (k in 0 until counts[ring]) {
                val beta = twist + ring * 0.9f + k * TAU / counts[ring]
                val radial = ex * cos(beta) + ey * sin(beta)
                val a0 = 0.1f + open * (0.15f + ring * 0.3f)
                val a1 = a0 + 0.3f + 0.5f * open * (0.4f + ring * 0.3f)
                val d0 = (axis * cos(a0) + radial * sin(a0)).unit()
                val d1 = (axis * cos(a1) + radial * sin(a1)).unit()
                blade(cc + axis * (ring * 0.015f), d0, d1, axis.cross(radial).unit(), rr * 0.95f, rr * 0.55f, 8, 7,
                    hh, 0.6f + ring * 0.05f, 0.5f + ring * 0.15f, asm, id + ring * 311 + k * 97, LET, 1, true)
            }
        }
    }

    val centers = ArrayList<Vec3>()
    var tries = 0
    var fi = 0
    while (centers.size < 22 && tries < 600) {
        tries++
        val th = rnd.nextFloat() * TAU
        val ph = sqrt(rnd.nextFloat()) * 1.25f
        val dd = Vec3(sin(ph) * cos(th), cos(ph), sin(ph) * sin(th))
        if (centers.any { (it - dd).dot(it - dd) < 0.13f }) continue
        centers.add(dd)
        val isLily = rnd.nextFloat() < 0.5f
        val size = if (isLily) 0.46f + rnd.nextFloat() * 0.14f else 0.3f + rnd.nextFloat() * 0.08f
        val delay = 4.4f + rnd.nextFloat() * 3.2f
        val phase = rnd.nextFloat() * TAU
        val twist = rnd.nextFloat() * TAU
        val shift = rnd.nextInt(-14, 15)
        val warm = rnd.nextBoolean()
        val sway = 0.05f * sin(t * 1.6f + phase)
        val axis = Vec3(dd.x + sway, dd.y, dd.z + sway * 0.7f).unit()
        val cc = dd * (0.93f + 0.06f * sin(t * 2f + phase)) + Vec3(0f, 0.05f, 0f)
        val asm = ease(delay - 2f, delay, t)
        val open = (ease(delay, delay + 3.6f, t) + 0.03f * sin(t * 2.2f + phase)).coerceIn(0f, 1f)
        val id = 20000 + fi * 4001
        fi++
        if (isLily) lily(cc, axis, size, open, asm, hue + shift, id, twist)
        else rose(cc, axis, size, open, asm, if (warm) hue + 22f else 38f, id, twist)
    }

    // ---- butterflies ----
    fun butterfly(ph: Float, hb: Float, rad: Float, spd: Float, id: Int) {
        val g = ease(8f, 9.6f, t)
        if (g <= 0f) return
        val bt = t * 0.55f * spd + ph
        val bp = Vec3(rad * sin(bt), 0.55f + 0.25f * sin(bt * 1.7f) + 0.05f * sin(t * 9f + ph), rad * 0.98f * cos(bt))
        val fwd = Vec3(cos(bt), 0f, -sin(bt)).unit() * (if (spd < 0f) -1f else 1f)
        val right = fwd.cross(up).unit()
        val flap = 0.15f + 0.9f * abs(sin(t * 14f))
        for (sg in listOf(1f, -1f)) {
            val w = right * (sg * cos(flap)) + up * sin(flap)
            val upper = (w + fwd * 0.4f).unit()
            val lower = (w - fwd * 0.6f).unit()
            blade(bp + fwd * 0.03f, upper, upper, fwd, 0.5f, 0.24f, 9, 8, hb, 0.85f, 1f, g, id + (if (sg > 0) 0 else 700), "@#", 3, false)
            blade(bp - fwd * 0.02f, lower, lower, fwd, 0.36f, 0.17f, 8, 7, hb - 10f, 0.8f, 0.9f, g, id + 1400 + (if (sg > 0) 0 else 700), "@#", 3, false)
        }
        for (j in 0..7) add(bp + fwd * (0.15f - 0.04f * j), up, 230f, 0.3f, 0.35f, g, 'o')
    }
    butterfly(0f, 210f, 1.35f, 1f, 50000)
    butterfly(2.6f, 285f, 1.5f, -0.8f, 52000)

    // ---- falling petals and sparkles ----
    if (t > 4f) for (i in 0 until 40) {
        val life = 6f + hash01(i, 71) * 4f
        val a = (t + hash01(i, 72) * life) % life
        val x0 = hash01(i, 73) * 2.2f - 1.1f
        val z0 = hash01(i, 74) * 2.2f - 1.1f
        val ph2 = hash01(i, 75) * TAU
        val pos = Vec3(x0 + 0.12f * sin(a * 1.2f + ph2), 1.4f - a / life * 3.2f, z0 + 0.12f * cos(a * 1.1f + ph2))
        add(pos, up, hue, 0.45f, 1f, 0.8f * ease(4f, 5.5f, t), "*.+"[i % 3])
    }

    // ---- sort far to near and draw ----
    val keys = LongArray(n) { i -> (((dpA[i] + 10f) * 10000f).toLong() shl 20) or i.toLong() }
    keys.sort()
    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = 11f
        textAlign = Paint.Align.CENTER
    }
    val buf = CharArray(1)
    for (key in keys) {
        val i = (key and 0xFFFFF).toInt()
        tp.color = colA[i]
        buf[0] = chA[i]
        cv.drawText(buf, 0, 1, sxA[i], syA[i] + 4f, tp)
    }
    drawCodePanel(cv, W, H, "episodes/bouquet.py", BOUQUET_PHASES, t, totalSeconds, n, total)
    return bmp
}

private fun renderScene(scene: Int, seed: Int, t: Float): Bitmap = when (scene) {
    0 -> renderBouquetGlyphs(seed, t, sceneDuration(0) / 1000f)
    1 -> renderFireworks(seed, t)
    2 -> renderSakura(seed, t)
    3 -> renderRose(seed, t, sceneDuration(3) / 1000f)
    else -> renderBouquet(seed, t)
}

private fun sceneDuration(scene: Int): Long = when (scene) {
    0 -> 14_000L
    1 -> 16_000L
    2 -> 14_000L
    3 -> 14_000L
    else -> 12_000L
}

// Night fireworks over a lit bridge
private fun renderFireworks(seed: Int, t: Float): Bitmap {
    val rnd = Random(seed)
    val bmp = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    cv.drawColor(android.graphics.Color.rgb(2, 3, 12))
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    fun rgb(a: Int, r: Int, g: Int, b: Int) = android.graphics.Color.argb(a.coerceIn(0, 255), r, g, b)

    p.style = Paint.Style.FILL
    for (i in 0 until 140) {
        val x = rnd.nextFloat() * 900f
        val y = rnd.nextFloat() * 950f
        val sp = 1f + rnd.nextFloat() * 2f
        p.color = rgb((40 + 110 * abs(sin(t * sp + i))).toInt(), 255, 255, 255)
        cv.drawCircle(x, y, 1.4f, p)
    }

    // Plan the show first, so the bridge can glow with it
    val count = 8
    val tb = FloatArray(count) { 1.2f + it * 1.5f + rnd.nextFloat() * 0.4f }
    val bx = FloatArray(count) { 160f + rnd.nextFloat() * 580f }
    val by = FloatArray(count) { 190f + rnd.nextFloat() * 320f }
    val kind = IntArray(count) { rnd.nextInt(3) }
    val hueB = FloatArray(count) { rnd.nextFloat() * 360f }
    val sd = IntArray(count) { rnd.nextInt() }
    var flash = 0f
    for (i in 0 until count) {
        val age = t - tb[i]
        if (age in 0f..1.4f) flash += 1f - age / 1.4f
    }

    // Bridge, lights and water
    val deckY = 1010f
    val glowA = (70 * flash.coerceAtMost(1.6f)).toInt().coerceIn(0, 150)
    p.shader = LinearGradient(
        0f, 800f, 0f, deckY, rgb(0, 255, 200, 120), rgb(glowA, 255, 200, 120), Shader.TileMode.CLAMP
    )
    cv.drawRect(0f, 800f, 900f, deckY, p)
    p.shader = null
    p.color = rgb(255, 4, 6, 18)
    cv.drawRect(0f, deckY + 30f, 900f, 1200f, p)

    p.style = Paint.Style.STROKE
    p.strokeWidth = 4f
    p.color = rgb(200, 130, 160, 210)
    cv.drawLine(0f, deckY, 900f, deckY, p)
    for (tx in listOf(130f, 450f, 770f)) {
        p.strokeWidth = 5f
        p.color = rgb(210, 110, 140, 190)
        cv.drawLine(tx, deckY, tx, deckY - 120f, p)
        p.strokeWidth = 1.6f
        p.color = rgb(150, 120, 160, 220)
        for (i in 1..9) {
            val topY = deckY - 112f + i * 7f
            cv.drawLine(tx, topY, tx - i * 30f, deckY, p)
            cv.drawLine(tx, topY, tx + i * 30f, deckY, p)
        }
        p.style = Paint.Style.FILL
        p.color = rgb((150 + 100 * sin(t * 4f + tx)).toInt(), 255, 60, 60)
        cv.drawCircle(tx, deckY - 124f, 4f, p)
        p.style = Paint.Style.STROKE
    }
    p.style = Paint.Style.FILL
    var x = 4f
    var li = 0
    while (x < 900f) {
        val fl = 0.7f + 0.3f * sin(t * 3f + li)
        p.color = rgb((190 * fl).toInt(), 255, 205, 130)
        cv.drawCircle(x, deckY + 3f, 2f, p)
        // reflection in the water
        p.strokeWidth = 2f
        p.style = Paint.Style.STROKE
        p.color = rgb((70 * fl).toInt(), 255, 205, 130)
        val ln = 30f + 60f * abs(sin(li * 1.7f))
        val wob = 3f * sin(t * 2.5f + li)
        cv.drawLine(x + wob, deckY + 36f, x + wob, deckY + 36f + ln, p)
        p.style = Paint.Style.FILL
        x += 12f
        li++
    }

    // Fireworks, added on top of each other so overlaps glow
    p.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    for (i in 0 until count) {
        val age = t - tb[i]
        if (age < -0.9f) continue
        if (age < 0f) {
            // rocket on its way up
            val u = (age + 0.9f) / 0.9f
            val y = deckY - 10f + (by[i] - deckY + 10f) * (1f - (1f - u) * (1f - u))
            p.style = Paint.Style.STROKE
            p.strokeWidth = 3f
            p.color = rgb(200, 255, 220, 160)
            cv.drawLine(bx[i], y, bx[i], y + 45f, p)
            p.style = Paint.Style.FILL
            p.color = rgb(255, 255, 255, 230)
            cv.drawCircle(bx[i], y, 3f, p)
            continue
        }
        val willow = kind[i] == 1
        val life = if (willow) 3.8f else 2.8f
        if (age > life) continue
        val n = if (willow) 300 else 240
        val pr = Random(sd[i])
        val k = if (willow) 1.1f else 1.7f
        val base = if (willow) 210f else 260f
        val grav = if (willow) 150f else 60f
        val fade = (1f - age / life).coerceAtLeast(0f)
        if (age < 0.2f) {
            p.style = Paint.Style.FILL
            p.color = rgb((130 * (1f - age / 0.2f)).toInt(), 255, 240, 210)
            cv.drawCircle(bx[i], by[i], 70f, p)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.3f
        for (j in 0 until n) {
            val th = pr.nextFloat() * TAU
            val z = pr.nextFloat() * 2f - 1f
            val rr = sqrt(1f - z * z)
            val v = base * (0.3f + 0.7f * sqrt(pr.nextFloat()))
            val hj = pr.nextFloat()
            val d1 = v * (1f - exp(-k * age)) / k
            val age2 = (age - 0.09f).coerceAtLeast(0f)
            val d2 = v * (1f - exp(-k * age2)) / k
            val x1 = bx[i] + cos(th) * rr * d1
            val y1 = by[i] + sin(th) * rr * d1 + grav * age * age * 0.5f
            val x2 = bx[i] + cos(th) * rr * d2
            val y2 = by[i] + sin(th) * rr * d2 + grav * age2 * age2 * 0.5f
            val alpha = (255 * fade.pow(1.2f) * (0.65f + 0.35f * sin(age * 28f + j))).toInt()
            val cr: Int
            val cg: Int
            val cb: Int
            when (kind[i]) {
                0 -> { cr = 255; cg = (235 - 70 * age / life).toInt(); cb = (210 - 130 * age / life).toInt() }
                1 -> { cr = 255; cg = 185; cb = 80 }
                else -> {
                    val c = android.graphics.Color.HSVToColor(floatArrayOf((hueB[i] + hj * 50f) % 360f, 0.75f, 1f))
                    cr = android.graphics.Color.red(c); cg = android.graphics.Color.green(c); cb = android.graphics.Color.blue(c)
                }
            }
            p.color = rgb(alpha, cr, cg, cb)
            cv.drawLine(x2, y2, x1, y1, p)
        }
    }
    p.xfermode = null
    return bmp
}

private fun perpBasis(axis: Vec3): Pair<Vec3, Vec3> {
    val ref = if (abs(axis.y) > 0.9f) Vec3(1f, 0f, 0f) else Vec3(0f, 1f, 0f)
    val ex = axis.cross(ref).unit()
    return ex to axis.cross(ex).unit()
}

private class TreeSeg(val a: Vec3, val b: Vec3, val r: Float, val level: Int)
private class Blossom(val pos: Vec3, val size: Float, val delay: Float, val pink: Int)

// A glowing tree that grows, turns green wireframe into pink blossom, and sheds petals
private fun renderSakura(seed: Int, t: Float): Bitmap {
    val rnd = Random(seed)
    val bmp = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    cv.drawColor(android.graphics.Color.rgb(3, 2, 7))
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    val spin = t * 0.35f
    val cs = cos(spin)
    val sn = sin(spin)
    val ct = cos(0.2f)
    val st = sin(0.2f)
    fun view(pt: Vec3): Vec3 {
        val x = pt.x * cs + pt.z * sn
        val z = -pt.x * sn + pt.z * cs
        return Vec3(x, pt.y * ct - z * st, pt.y * st + z * ct)
    }
    fun persp(z: Float) = 1600f / (1600f - z)
    fun sx(v: Vec3) = 450f + v.x * persp(v.z)
    fun sy(v: Vec3) = 900f - v.y * persp(v.z)

    // Build the tree once per frame from the same seed
    val segs = ArrayList<TreeSeg>()
    val tips = ArrayList<Vec3>()
    fun grow(a: Vec3, dir: Vec3, len: Float, r: Float, level: Int) {
        val b = a + dir * len
        segs.add(TreeSeg(a, b, r, level))
        if (level >= 5) {
            tips.add(b)
            return
        }
        val kids = if (level == 0) 3 else 2 + (if (rnd.nextFloat() < 0.4f) 1 else 0)
        val (ex, ey) = perpBasis(dir)
        val turn = rnd.nextFloat() * TAU
        for (k in 0 until kids) {
            val phi = turn + k * TAU / kids + rnd.nextFloat() * 0.5f
            val perp = ex * cos(phi) + ey * sin(phi)
            val ang = 0.4f + rnd.nextFloat() * 0.55f
            val nd = (dir * cos(ang) + perp * sin(ang) + Vec3(0f, 0.15f, 0f)).unit()
            grow(b, nd, len * 0.74f, r * 0.66f, level + 1)
        }
    }
    grow(Vec3(0f, 0f, 0f), Vec3(0.04f, 1f, 0.03f).unit(), 250f, 20f, 0)

    val blossoms = ArrayList<Blossom>()
    for (tip in tips) {
        for (j in 0 until 24) {
            val off = Vec3(rnd.nextFloat() - 0.5f, rnd.nextFloat() - 0.5f, rnd.nextFloat() - 0.5f) * 120f
            val pink = android.graphics.Color.HSVToColor(
                floatArrayOf(335f + rnd.nextFloat() * 20f, 0.12f + rnd.nextFloat() * 0.45f, 1f)
            )
            blossoms.add(Blossom(tip + off, 5f + rnd.nextFloat() * 5f, rnd.nextFloat(), pink))
        }
    }
    val rocks = (0 until 9).map {
        val a = rnd.nextFloat() * TAU
        val d = 90f + rnd.nextFloat() * 90f
        Triple(Vec3(cos(a) * d, 0f, sin(a) * d), 14f + rnd.nextFloat() * 12f, rnd.nextFloat())
    }

    // Ground disc and rocks
    val groundA = ease(1.5f, 4f, t)
    val m = ease(2.5f, 5.5f, t) // green wireframe -> real tree
    val ring = (0 until 40).map {
        val a = it * TAU / 40f
        view(Vec3(cos(a) * 340f, 0f, sin(a) * 340f))
    }
    val ground = Path()
    ring.forEachIndexed { i, v -> if (i == 0) ground.moveTo(sx(v), sy(v)) else ground.lineTo(sx(v), sy(v)) }
    ground.close()
    p.style = Paint.Style.FILL
    p.color = android.graphics.Color.argb((255 * groundA).toInt(), 20, 11, 15)
    cv.drawPath(ground, p)
    p.style = Paint.Style.STROKE
    p.strokeWidth = 3f
    p.color = android.graphics.Color.argb((220 * (1f - m) * groundA).toInt(), 90, 255, 150)
    cv.drawPath(ground, p)
    p.style = Paint.Style.FILL
    for ((pos, size, shade) in rocks) {
        val grow = ease(1.5f, 3f, t)
        if (grow <= 0f) continue
        val rv = view(pos)
        val rs = size * grow * persp(rv.z)
        p.color = mixColor(android.graphics.Color.rgb(90, 70, 85), android.graphics.Color.rgb(160, 130, 145), shade)
        val rp = Path()
        for (i in 0 until 6) {
            val a = i * TAU / 6f
            val px = sx(rv) + cos(a) * rs * 1.1f
            val py = sy(rv) + sin(a) * rs * 0.7f - rs * 0.3f
            if (i == 0) rp.moveTo(px, py) else rp.lineTo(px, py)
        }
        rp.close()
        cv.drawPath(rp, p)
    }

    // Branches, growing from the trunk out
    p.style = Paint.Style.STROKE
    val greenWire = android.graphics.Color.rgb(110, 255, 160)
    val bark = android.graphics.Color.rgb(75, 48, 44)
    for (s in segs) {
        val f = ((t - 0.5f * s.level) / 0.6f).coerceIn(0f, 1f)
        if (f <= 0f) continue
        val e = s.a + (s.b - s.a) * f
        val va = view(s.a)
        val ve = view(e)
        val w = (s.r * persp(va.z) * 0.9f).coerceAtLeast(1.2f)
        if (m < 1f) {
            p.strokeWidth = w * 3f
            p.color = android.graphics.Color.argb((70 * (1f - m)).toInt(), 80, 255, 140)
            cv.drawLine(sx(va), sy(va), sx(ve), sy(ve), p)
        }
        p.strokeWidth = w
        p.color = mixColor(greenWire, bark, m)
        cv.drawLine(sx(va), sy(va), sx(ve), sy(ve), p)
    }

    // Blossoms: green sparks first, then they turn pink
    p.style = Paint.Style.FILL
    val views = blossoms.map { view(it.pos) }
    val order = blossoms.indices.sortedBy { views[it].z }
    for (i in order) {
        val b = blossoms[i]
        val start = 2f + b.delay * 3f
        val grow = ease(start, start + 1.2f, t)
        if (grow <= 0f) continue
        val bloom = ease(start + 1f, start + 3.5f, t)
        val v = views[i]
        val r = b.size * (0.35f + 0.65f * bloom) * grow * persp(v.z)
        val c = mixColor(android.graphics.Color.rgb(140, 255, 190), b.pink, bloom)
        p.color = android.graphics.Color.argb((45 * (0.4f + bloom)).toInt(), android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c))
        cv.drawCircle(sx(v), sy(v), r * 2.3f, p)
        p.color = c
        cv.drawCircle(sx(v), sy(v), r, p)
    }

    // Falling petals
    if (t > 5.5f && tips.isNotEmpty()) {
        val pr = Random(seed + 5)
        for (i in 0 until 150) {
            val tp = tips[pr.nextInt(tips.size)]
            val sp = 25f + pr.nextFloat() * 25f
            val off = pr.nextFloat() * 400f
            val ph = pr.nextFloat() * TAU
            val h = (tp.y).coerceAtLeast(120f)
            val fall = ((t - 5.5f) * sp + off) % h
            val pos = Vec3(tp.x + 35f * sin((t - 5.5f) * 1.3f + ph), tp.y - fall, tp.z + 35f * cos((t - 5.5f) * 1.1f + ph))
            val v = view(pos)
            val a = (230 * ease(5.5f, 7f, t)).toInt()
            p.color = android.graphics.Color.argb(a, 255, 190, 215)
            cv.drawOval(
                sx(v) - 5f, sy(v) - 3f * abs(sin(t * 3f + ph)) - 1f,
                sx(v) + 5f, sy(v) + 3f * abs(sin(t * 3f + ph)) + 1f, p
            )
        }
    }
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
    context: android.content.Context, uri: Uri?, still: Bitmap?, bouquetSeed: Int?, scene: Int, cols: Int,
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
        val durationMs = if (bouquetSeed != null) sceneDuration(scene) else if (uri == null) 8_000L else
            (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLong() ?: 0L).coerceAtMost(30_000L)
        val frames = (durationMs * fps / 1000).toInt().coerceAtLeast(1)
        val first = still ?: bouquetSeed?.let { renderScene(scene, it, 0f) } ?: retriever.getFrameAtTime(0) ?: error("Cannot read this video")

        val rows = rowsFor(first.width, first.height, cols)
        val fullW = cols * CHAR_W
        val fullH = rows * CHAR_H
        val scale = minOf(1080f / fullW, 1920f / fullH)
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
                        val src = still ?: bouquetSeed?.let { renderScene(scene, it, timeUs / 1_000_000f) }
                            ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: first
                        val assemble = if (particles) next / minOf(3f * fps, frames / 2f) else 1f
                        // Zoom in to 2x and back out over the whole clip
                        val z = if (zoom) 1f + kotlin.math.sin(Math.PI * next / frames).toFloat() else 1f
                        canvas.save()
                        canvas.scale(z, z, fullW / 2f, fullH / 2f)
                        if (bouquetSeed != null && (scene == 0 || scene == 3)) {
                            canvas.drawBitmap(src, null, RectF(0f, 0f, fullW.toFloat(), fullH.toFloat()), null)
                        } else {
                            drawAscii(canvas, src, cols, rows, useColor, text, if (drawIn) next.toFloat() / introFrames else 1f, assemble)
                        }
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
