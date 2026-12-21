package com.abhishek.asciiart

import android.content.ContentValues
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

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(it)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }
                sourceBitmap = bmp
                if (bmp != null) {
                    isProcessing = true
                    asciiBitmap = withContext(Dispatchers.Default) {
                        convertToAsciiBitmap(bmp, cols.toInt(), useColor)
                    }
                    isProcessing = false
                }
            }
        }
    }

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
                CircularProgressIndicator(color = Color(0xFFF0DCCD))
            } else if (asciiBitmap != null) {
                Image(
                    bitmap = asciiBitmap!!.asImageBitmap(),
                    contentDescription = "ASCII Result",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else {
                Text("Pick a photo from gallery", color = Color.Gray)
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

        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) {
                Text("Pick Photo")
            }

            Button(
                enabled = sourceBitmap != null && !isProcessing,
                onClick = {
                    val src = sourceBitmap ?: return@Button
                    scope.launch {
                        isProcessing = true
                        asciiBitmap = withContext(Dispatchers.Default) {
                            convertToAsciiBitmap(src, cols.toInt(), useColor)
                        }
                        isProcessing = false
                    }
                }
            ) {
                Text("Regenerate")
            }
        }

        Spacer(Modifier.height(10.dp))

        Button(
            enabled = asciiBitmap != null && !isProcessing,
            onClick = {
                val bmp = asciiBitmap ?: return@Button
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { saveBitmapToGallery(context, bmp) }
                    Toast.makeText(
                        context,
                        if (ok) "Saved to Gallery (Pictures/AsciiArt)" else "Failed to save",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save to Gallery")
        }
    }
}

private fun convertToAsciiBitmap(source: Bitmap, cols: Int, useColor: Boolean): Bitmap {
    val ramp = " .:-=+*#%@"
    val aspect = source.height.toFloat() / source.width.toFloat()
    val rows = (cols * aspect * 0.5f).toInt().coerceAtLeast(1)

    val small = Bitmap.createScaledBitmap(source, cols, rows, true)
    val charW = 10
    val charH = 18
    val outW = cols * charW
    val outH = rows * charH

    val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    canvas.drawColor(android.graphics.Color.rgb(5, 5, 20)) // Dark navy BG

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 16f
    }
    val warmInk = android.graphics.Color.rgb(240, 220, 205)

    for (r in 0 until rows) {
        for (c in 0 until cols) {
            val pixel = small.getPixel(c, r)
            val red = android.graphics.Color.red(pixel)
            val green = android.graphics.Color.green(pixel)
            val blue = android.graphics.Color.blue(pixel)

            val lum = (0.299f * red + 0.587f * green + 0.114f * blue) / 255f
            val idx = (lum * (ramp.length - 1)).toInt().coerceIn(0, ramp.lastIndex)
            val ch = ramp[idx]

            if (ch != ' ') {
                paint.color = if (useColor) pixel else warmInk
                canvas.drawText(ch.toString(), c * charW.toFloat(), (r + 1) * charH.toFloat() - 3f, paint)
            }
        }
    }
    small.recycle()
    return output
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
