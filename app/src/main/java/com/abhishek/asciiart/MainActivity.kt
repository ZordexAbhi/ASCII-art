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

    // null = normal symbols
    fun words(): String? = if (useText) customText.replace("\n", " ").trim().ifEmpty { null }?.plus(" ") else null

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun makeVideo(uri: Uri?, still: Bitmap? = null) {
        scope.launch {
            isProcessing = true
            progress = 0f
            videoFile = null
            asciiBitmap = null
            try {
                videoFile = withContext(Dispatchers.Default) {
                    convertVideo(context, uri, still, cols.toInt(), useColor, words(), drawIn, particles, zoom) { progress = it }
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
                enabled = (sourceBitmap != null || videoUri != null) && !isProcessing,
                onClick = {
                    val video = videoUri
                    if (video != null) makeVideo(video) else sourceBitmap?.let { makePhoto(it) }
                }
            ) {
                Text("Redo")
            }
        }

        Spacer(Modifier.height(10.dp))

        Button(
            enabled = !isProcessing,
            onClick = {
                val bouquet = makeBouquet(Random.nextInt())
                videoUri = null
                sourceBitmap = bouquet
                makePhoto(bouquet)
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

// Paints a random bouquet; the same seed always gives the same one
private fun makeBouquet(seed: Int): Bitmap {
    val random = Random(seed)
    val bitmap = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.BLACK)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun hsv(h: Float, s: Float, v: Float) =
        android.graphics.Color.HSVToColor(floatArrayOf((h + 360f) % 360f, s, v))

    // One main colour family per bouquet
    val hue = random.nextInt(360).toFloat()

    fun petal(x: Float, y: Float, angle: Float, length: Float, width: Float, color: Int) {
        canvas.save()
        canvas.rotate(angle, x, y)
        val path = Path().apply {
            moveTo(x, y)
            cubicTo(x + length * 0.25f, y - width, x + length * 0.7f, y - width * 0.7f, x + length, y)
            cubicTo(x + length * 0.7f, y + width * 0.7f, x + length * 0.25f, y + width, x, y)
        }
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = android.graphics.Color.argb(150, 255, 235, 240)
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        canvas.restore()
    }

    fun lily(x: Float, y: Float, size: Float) {
        val turn = random.nextFloat() * 60f
        val color = hsv(hue + random.nextInt(-12, 13), 0.7f, 0.9f)
        for (i in 0 until 6) petal(x, y, turn + i * 60f, size, size * 0.35f, color)
        for (i in 0 until 6) petal(x, y, turn + i * 60f, size * 0.5f, size * 0.1f, hsv(hue, 0.25f, 1f))
        for (i in 0 until 5) {
            val a = Math.toRadians((turn + i * 72f + 20f).toDouble())
            val ex = x + (kotlin.math.cos(a) * size * 0.55f).toFloat()
            val ey = y + (kotlin.math.sin(a) * size * 0.55f).toFloat()
            paint.color = android.graphics.Color.rgb(215, 230, 150)
            paint.strokeWidth = 6f
            canvas.drawLine(x, y, ex, ey, paint)
            paint.color = android.graphics.Color.rgb(230, 120, 30)
            canvas.drawCircle(ex, ey, size * 0.07f, paint)
        }
    }

    fun rose(x: Float, y: Float, size: Float) {
        val roseHue = if (random.nextBoolean()) hue + 25f else 40f
        for (ring in 0 until 5) {
            val radius = size * (1f - ring * 0.18f)
            val color = hsv(roseHue, 0.45f, 0.6f + ring * 0.08f)
            val turn = random.nextFloat() * 90f
            for (i in 0 until 5) petal(x, y, turn + i * 72f, radius, radius * 0.6f, color)
        }
    }

    // Leaves behind the flowers
    for (i in 0 until 22) {
        petal(450f, 520f, i * 360f / 22 + random.nextInt(10), 300f + random.nextInt(80), 60f,
            hsv(110f + random.nextInt(30), 0.6f, 0.35f + random.nextFloat() * 0.2f))
    }

    // Flowers in a round dome
    fun flower(x: Float, y: Float) {
        if (random.nextFloat() < 0.55f) lily(x, y, 110f + random.nextInt(40))
        else rose(x, y, 75f + random.nextInt(30))
    }
    for (i in 0 until 26) {
        val a = random.nextFloat() * 2 * Math.PI.toFloat()
        val d = kotlin.math.sqrt(random.nextFloat())
        flower(450f + kotlin.math.cos(a) * d * 270f, 430f + kotlin.math.sin(a) * d * 230f)
    }

    // Wrapping paper
    val paper = hsv(hue, 0.3f, 0.75f)
    fun shape(vararg p: Float, color: Int) {
        val path = Path()
        path.moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) path.lineTo(p[i], p[i + 1])
        path.close()
        paint.color = color
        canvas.drawPath(path, paint)
    }
    shape(100f, 520f, 450f, 680f, 800f, 520f, 500f, 1040f, 400f, 1040f, color = paper)
    shape(100f, 520f, 450f, 680f, 430f, 1040f, 400f, 1040f, color = hsv(hue, 0.35f, 0.62f))
    shape(400f, 1040f, 500f, 1040f, 570f, 1160f, 330f, 1160f, color = paper)

    // Ribbon
    val ribbon = android.graphics.Color.rgb(245, 235, 225)
    petal(450f, 1040f, 160f, 150f, 45f, ribbon)
    petal(450f, 1040f, 20f, 150f, 45f, ribbon)
    petal(450f, 1040f, 70f, 140f, 18f, ribbon)
    petal(450f, 1040f, 110f, 140f, 18f, ribbon)

    // A butterfly, somewhere near the top
    val bx = if (random.nextBoolean()) 130f else 770f
    val by = 120f + random.nextInt(120)
    val blue = android.graphics.Color.rgb(40, 150, 255)
    for (angle in listOf(-35f, -145f)) petal(bx, by, angle, 110f, 50f, blue)
    for (angle in listOf(35f, 145f)) petal(bx, by, angle, 75f, 35f, blue)
    return bitmap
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
    context: android.content.Context, uri: Uri?, still: Bitmap?, cols: Int,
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
        val durationMs = if (uri == null) 8_000L else
            (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLong() ?: 0L).coerceAtMost(30_000L)
        val frames = (durationMs * fps / 1000).toInt().coerceAtLeast(1)
        val first = still ?: retriever.getFrameAtTime(0) ?: error("Cannot read this video")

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
                        val src = still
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
