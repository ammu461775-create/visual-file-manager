package com.visualfilemanager.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.AudioManager
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

private data class TrackChoice(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean
)

fun openFileWithExternalApp(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val ext = file.extension.lowercase()
        val mime = when (ext) {
            "pdf" -> "application/pdf"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open ${file.name}"))
    } catch (_: Exception) {
        Toast.makeText(context, "No app found to open ${file.name}", Toast.LENGTH_SHORT).show()
    }
}

private fun renderEditedBitmap(
    source: Bitmap,
    rotateDeg: Float,
    flipH: Boolean,
    flipV: Boolean,
    brightness: Float,
    contrast: Float
): Bitmap {
    val matrix = Matrix().apply {
        postRotate(rotateDeg)
        postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
    }
    val transformed = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    val out = Bitmap.createBitmap(transformed.width, transformed.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)

    val bOffset = brightness * 255f
    val cm = ColorMatrix(
        floatArrayOf(
            contrast, 0f, 0f, 0f, bOffset,
            0f, contrast, 0f, 0f, bOffset,
            0f, 0f, contrast, 0f, bOffset,
            0f, 0f, 0f, 1f, 0f
        )
    )
    val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
    canvas.drawBitmap(transformed, 0f, 0f, paint)
    return out
}

@Composable
fun ImageViewerDialog(
    file: File,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler { onDismiss() }

    val bitmap = remember(file.absolutePath) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) {
                sample *= 2
            }
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } catch (_: Exception) {
            null
        }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    var editMode by remember { mutableStateOf(false) }
    var rotateDeg by remember { mutableFloatStateOf(0f) }
    var flipH by remember { mutableStateOf(false) }
    var flipV by remember { mutableStateOf(false) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }

    fun saveEdited(overwrite: Boolean) {
        val src = bitmap ?: return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val edited = renderEditedBitmap(src, rotateDeg, flipH, flipV, brightness, contrast)
                    val target = if (overwrite) {
                        file
                    } else {
                        File(file.parentFile, "${file.nameWithoutExtension}_edit.jpg")
                    }
                    val fmt = if (overwrite && file.extension.lowercase() == "png") {
                        Bitmap.CompressFormat.PNG
                    } else {
                        Bitmap.CompressFormat.JPEG
                    }
                    FileOutputStream(target).use { fos ->
                        edited.compress(fmt, 92, fos)
                    }
                    true
                } catch (_: Exception) {
                    false
                }
            }
            Toast.makeText(
                context,
                if (ok) "Saved edited image" else "Save failed",
                Toast.LENGTH_SHORT
            ).show()
            if (ok) editMode = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clipToBounds()
        ) {
            if (bitmap != null) {
                val bOffset = brightness * 255f
                val cm = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, bOffset,
                        0f, contrast, 0f, 0f, bOffset,
                        0f, 0f, contrast, 0f, bOffset,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                val paint = remember(brightness, contrast) {
                    Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
                }
                val previewBmp = remember(bitmap, rotateDeg, flipH, flipV, brightness, contrast) {
                    if (rotateDeg == 0f && !flipH && !flipV && brightness == 0f && contrast == 1f) {
                        bitmap
                    } else {
                        val m = Matrix().apply {
                            postRotate(rotateDeg)
                            postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
                        }
                        val rot = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
                        val out = Bitmap.createBitmap(rot.width, rot.height, Bitmap.Config.ARGB_8888)
                        Canvas(out).drawBitmap(rot, 0f, 0f, paint)
                        out
                    }
                }

                Image(
                    bitmap = previewBmp.asImageBitmap(),
                    contentDescription = file.name,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(editMode) {
                            if (!editMode) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    scale = (scale * zoom).coerceIn(1f, 5f)
                                    if (scale > 1f) {
                                        offsetX += pan.x
                                        offsetY += pan.y
                                    } else {
                                        offsetX = 0f
                                        offsetY = 0f
                                    }
                                }
                            }
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        }
                )
            } else {
                Text("Unable to decode image", color = Color.White, modifier = Modifier.align(Alignment.Center))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 8.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
                Text(
                    text = file.name,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { editMode = !editMode }) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "Edit Image",
                        tint = if (editMode) Color(0xFF66BB6A) else Color.White
                    )
                }
                IconButton(onClick = {
                    scale = 1f; offsetX = 0f; offsetY = 0f
                    rotateDeg = 0f; flipH = false; flipV = false; brightness = 0f; contrast = 1f
                }) {
                    Icon(Icons.Default.RestartAlt, contentDescription = "Reset", tint = Color.White)
                }
            }

            if (editMode) {
                Surface(
                    color = Color(0xE6181C20),
                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { rotateDeg = (rotateDeg + 90f) % 360f }) {
                                Text("Rotate 90°", color = Color.White)
                            }
                            TextButton(onClick = { flipH = !flipH }) {
                                Text("Flip H", color = Color.White)
                            }
                            TextButton(onClick = { flipV = !flipV }) {
                                Text("Flip V", color = Color.White)
                            }
                        }
                        Text("Brightness", color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
                        Slider(value = brightness, onValueChange = { brightness = it }, valueRange = -0.4f..0.4f)
                        Text("Contrast", color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
                        Slider(value = contrast, onValueChange = { contrast = it }, valueRange = 0.5f..1.8f)
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { saveEdited(overwrite = false) }) {
                                Text("Save Copy", color = Color(0xFF66BB6A))
                            }
                            Button(onClick = { saveEdited(overwrite = true) }) {
                                Text("Save")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VideoPlayerDialog(
    file: File,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity

    var savedPositionMs by rememberSaveable(file.absolutePath) { mutableLongStateOf(0L) }
    var playbackSpeed by rememberSaveable(file.absolutePath) { mutableFloatStateOf(1f) }
    var landscapeLocked by rememberSaveable(file.absolutePath) { mutableStateOf(false) }

    val trackSelector = remember { DefaultTrackSelector(context) }
    val exoPlayer = remember(file.absolutePath) {
        ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                if (savedPositionMs > 0L) seekTo(savedPositionMs)
                setPlaybackSpeed(playbackSpeed)
                prepare()
                playWhenReady = true
            }
    }

    var tracks by remember { mutableStateOf(exoPlayer.currentTracks) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var gestureLabel by remember { mutableStateOf<String?>(null) }
    var seekDeltaMs by remember { mutableLongStateOf(0L) }

    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember {
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }

    var brightness by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.6f
        )
    }
    var volumeFraction by remember {
        mutableFloatStateOf(
            (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume).coerceIn(0f, 1f)
        )
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            savedPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    fun closePlayer() {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDismiss()
    }

    BackHandler { closePlayer() }

    Dialog(
        onDismissRequest = { closePlayer() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            val dragSpanPx = (constraints.maxHeight * 0.55f).coerceAtLeast(240f)

            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        setShowSubtitleButton(true)
                        setShowSettingsButton(true)
                    }
                },
                update = { view ->
                    view.player = exoPlayer
                    view.setShowSettingsButton(true)
                },
                modifier = Modifier.fillMaxSize()
            )

            Row(modifier = Modifier.fillMaxSize()) {
                // Left zone: brightness drag + double-tap rewind
                Box(
                    modifier = Modifier
                        .weight(0.32f)
                        .fillMaxHeight()
                        .pointerInput(dragSpanPx) {
                            detectTapGestures(
                                onDoubleTap = {
                                    val target = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                                    exoPlayer.seekTo(target)
                                    gestureLabel = "⏪ -10s"
                                }
                            )
                        }
                        .pointerInput(dragSpanPx) {
                            detectDragGestures(
                                onDragEnd = { gestureLabel = null },
                                onDragCancel = { gestureLabel = null },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val delta = -dragAmount.y / dragSpanPx
                                    brightness = (brightness + delta).coerceIn(0.05f, 1f)
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = brightness
                                        win.attributes = lp
                                    }
                                    gestureLabel = "Brightness: ${(brightness * 100).roundToInt()}%"
                                }
                            )
                        }
                )

                // Center zone: horizontal drag seek + double-tap toggle play/pause
                Box(
                    modifier = Modifier
                        .weight(0.36f)
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    exoPlayer.playWhenReady = !exoPlayer.playWhenReady
                                    gestureLabel = if (exoPlayer.playWhenReady) "▶ Play" else "⏸ Pause"
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = { seekDeltaMs = 0L },
                                onDragEnd = {
                                    if (seekDeltaMs != 0L) {
                                        val target = (exoPlayer.currentPosition + seekDeltaMs)
                                            .coerceIn(0L, exoPlayer.duration.coerceAtLeast(0L))
                                        exoPlayer.seekTo(target)
                                    }
                                    seekDeltaMs = 0L
                                    gestureLabel = null
                                },
                                onDragCancel = {
                                    seekDeltaMs = 0L
                                    gestureLabel = null
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    seekDeltaMs += (dragAmount * 45f).toLong()
                                    val sec = seekDeltaMs / 1000L
                                    gestureLabel = if (sec >= 0) "Seek +${sec}s" else "Seek ${sec}s"
                                }
                            )
                        }
                )

                // Right zone: volume drag + double-tap forward
                Box(
                    modifier = Modifier
                        .weight(0.32f)
                        .fillMaxHeight()
                        .pointerInput(dragSpanPx) {
                            detectTapGestures(
                                onDoubleTap = {
                                    val maxPos = exoPlayer.duration.coerceAtLeast(0L)
                                    val target = (exoPlayer.currentPosition + 10_000L).coerceAtMost(maxPos)
                                    exoPlayer.seekTo(target)
                                    gestureLabel = "⏩ +10s"
                                }
                            )
                        }
                        .pointerInput(dragSpanPx) {
                            detectDragGestures(
                                onDragEnd = { gestureLabel = null },
                                onDragCancel = { gestureLabel = null },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val delta = -dragAmount.y / dragSpanPx
                                    volumeFraction = (volumeFraction + delta).coerceIn(0f, 1f)
                                    val targetVol = (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    gestureLabel = "Volume: ${(volumeFraction * 100).roundToInt()}%"
                                }
                            )
                        }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 8.dp, vertical = 8.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { closePlayer() }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
                Text(
                    text = file.name,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    landscapeLocked = !landscapeLocked
                    savedPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                    activity?.requestedOrientation = if (landscapeLocked) {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                    gestureLabel = if (landscapeLocked) "Landscape" else "Auto Rotate"
                }) {
                    Icon(
                        Icons.Default.ScreenRotation,
                        contentDescription = "Rotate",
                        tint = if (landscapeLocked) Color(0xFF66BB6A) else Color.White
                    )
                }
                TextButton(onClick = { showAudioDialog = true }) {
                    Text("Audio", color = Color.White)
                }
                TextButton(onClick = { showSubtitleDialog = true }) {
                    Text("CC", color = Color.White)
                }
                IconButton(onClick = { showSpeedDialog = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "Player Settings", tint = Color(0xFF66BB6A))
                }
            }

            gestureLabel?.let { label ->
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Text(
                        text = label,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }

    if (showAudioDialog) {
        val choices = remember(tracks) {
            buildList {
                tracks.groups.forEachIndexed { gIdx, group ->
                    if (group.type == C.TRACK_TYPE_AUDIO) {
                        for (tIdx in 0 until group.length) {
                            val fmt = group.getTrackFormat(tIdx)
                            val lang = fmt.language ?: "und"
                            val title = fmt.label ?: "Track ${tIdx + 1}"
                            add(TrackChoice(gIdx, tIdx, "$title ($lang)", group.isTrackSelected(tIdx)))
                        }
                    }
                }
            }
        }
        AlertDialog(
            onDismissRequest = { showAudioDialog = false },
            title = { Text("Audio Language") },
            text = {
                if (choices.isEmpty()) {
                    Text("Default audio track")
                } else {
                    LazyColumn {
                        items(choices) { c ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val group = tracks.groups[c.groupIndex].mediaTrackGroup
                                        trackSelector.parameters = trackSelector.buildUponParameters()
                                            .setOverrideForType(TrackSelectionOverride(group, listOf(c.trackIndex)))
                                            .build()
                                        showAudioDialog = false
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = c.selected, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text(c.label)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAudioDialog = false }) { Text("Close") } }
        )
    }

    if (showSubtitleDialog) {
        val choices = remember(tracks) {
            buildList {
                tracks.groups.forEachIndexed { gIdx, group ->
                    if (group.type == C.TRACK_TYPE_TEXT) {
                        for (tIdx in 0 until group.length) {
                            val fmt = group.getTrackFormat(tIdx)
                            val lang = fmt.language ?: "cc"
                            val title = fmt.label ?: "Subtitle ${tIdx + 1}"
                            add(TrackChoice(gIdx, tIdx, "$title ($lang)", group.isTrackSelected(tIdx)))
                        }
                    }
                }
            }
        }
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            title = { Text("Subtitles / CC") },
            text = {
                LazyColumn {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    trackSelector.parameters = trackSelector.buildUponParameters()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                        .build()
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Off (Disable CC)")
                        }
                    }
                    items(choices) { c ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val group = tracks.groups[c.groupIndex].mediaTrackGroup
                                    trackSelector.parameters = trackSelector.buildUponParameters()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                        .setOverrideForType(TrackSelectionOverride(group, listOf(c.trackIndex)))
                                        .build()
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = c.selected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(c.label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSubtitleDialog = false }) { Text("Close") } }
        )
    }

    if (showSpeedDialog) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Playback Speed") },
            text = {
                Column {
                    speeds.forEach { sp ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playbackSpeed = sp
                                    exoPlayer.setPlaybackSpeed(sp)
                                    showSpeedDialog = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = playbackSpeed == sp, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text("${sp}x")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSpeedDialog = false }) { Text("Close") } }
        )
    }
}
