package dev.atick.compose

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Bundle
import android.service.notification.NotificationListenerService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
class MediaNotificationListener : NotificationListenerService()

data class TrackInfo(
    val title: String = "Нет активного трека",
    val artist: String = "Включите музыку",
    val isPlaying: Boolean = false
)

class CarMediaController(private val context: Context) {
    private val _trackState = MutableStateFlow(TrackInfo())
    val trackState = _trackState.asStateFlow()
    private var activeController: MediaController? = null

    fun init() {
        try {
            val sessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val componentName = ComponentName(context, MediaNotificationListener::class.java)
            sessionManager.addOnActiveSessionsChangedListener({ controllers ->
                attachToController(controllers?.firstOrNull())
            }, componentName)
            attachToController(sessionManager.getActiveSessions(componentName).firstOrNull())
        } catch (_: Exception) {
        }
    }

    private fun attachToController(controller: MediaController?) {
        activeController = controller ?: return
        updateTrackInfo(controller)
        controller.registerCallback(object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) = updateTrackInfo(controller)
            override fun onPlaybackStateChanged(state: PlaybackState?) = updateTrackInfo(controller)
        })
    }

    private fun updateTrackInfo(controller: MediaController) {
        val meta = controller.metadata
        val isPlaying = controller.playbackState?.state == PlaybackState.STATE_PLAYING
        _trackState.value = TrackInfo(
            title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Музыка на паузе",
            artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "Аудиосистема",
            isPlaying = isPlaying
        )
    }

    fun playPause() {
        if (_trackState.value.isPlaying) activeController?.transportControls?.pause()
        else activeController?.transportControls?.play()
    }
    fun nextTrack() = activeController?.transportControls?.skipToNext()
    fun prevTrack() = activeController?.transportControls?.skipToPrevious()
}

data class CockpitTheme(
    val name: String,
    val bgTop: Color,
    val bgBottom: Color,
    val accentBlue: Color,
    val laneGreen: Color,
    val textMain: Color,
    val textMuted: Color
)

object CockpitThemes {
    val CruzeIce = CockpitTheme(
        name = "ICE BLUE",
        bgTop = Color(0xFF060B10),
        bgBottom = Color(0xFF0A1622),
        accentBlue = Color(0xFF38BDF8),
        laneGreen = Color(0xFF22C55E),
        textMain = Color(0xFFF1F5F9),
        textMuted = Color(0xFF64748B)
    )
    val CruzeRS = CockpitTheme(
        name = "CRUZE RS",
        bgTop = Color(0xFF0B0708),
        bgBottom = Color(0xFF1A0D10),
        accentBlue = Color(0xFFEF4444),
        laneGreen = Color(0xFFF59E0B),
        textMain = Color(0xFFF8FAFC),
        textMuted = Color(0xFF71717A)
    )
    val all = listOf(CruzeIce, CruzeRS)
}

class MainActivity : ComponentActivity() {
    private var currentSpeedKmh by mutableIntStateOf(0)
    private var tripDistanceKm by mutableFloatStateOf(0f)
    private var lastLocation: Location? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        
val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        val requestPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            if (isGranted) startGpsTracking()
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startGpsTracking()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        val mediaController = CarMediaController(this)
        mediaController.init()

        setContent {
            WideCockpitApp(
                speed = currentSpeedKmh,
                tripKm = tripDistanceKm,
                mediaController = mediaController
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGpsTracking() {
        try {
            val locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000L,
                1f,
                object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        currentSpeedKmh = (location.speed * 3.6).toInt()
                        lastLocation?.let { prev ->
                            val distMeters = prev.distanceTo(location)
                            if (distMeters in 1f..200f) {
                                tripDistanceKm += distMeters / 1000f
                            }
                        }
                        lastLocation = location
                    }
                }
            )
        } catch (_: Exception) {
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WideCockpitApp(speed: Int, tripKm: Float, mediaController: CarMediaController) {
    val pagerState = rememberPagerState(pageCount = { 2 })
    val trackInfo by mediaController.trackState.collectAsState()
    var themeIndex by remember { mutableIntStateOf(0) }
    val theme = CockpitThemes.all[themeIndex]

    HorizontalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(theme.bgTop, theme.bgBottom)))
    ) { page ->
        when (page) {
            0 -> WideCockpitScreen(
                speed = speed,
                tripKm = tripKm,
                theme = theme,
                onSwitchTheme = { themeIndex = (themeIndex + 1) % CockpitThemes.all.size },
                trackInfo = trackInfo,
                onPlayPause = { mediaController.playPause() },
                onNext = { mediaController.nextTrack() },
                onPrev = { mediaController.prevTrack() }
            )
            1 -> AppsGridPage(theme = theme)
        }
    }
}
@Composable
fun WideCockpitScreen(
    speed: Int,
    tripKm: Float,
    theme: CockpitTheme,
    onSwitchTheme: () -> Unit,
    trackInfo: TrackInfo,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit
) {
    val context = LocalContext.current

    var timeText by remember { mutableStateOf("12:00") }
    LaunchedEffect(Unit) {
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            timeText = sdf.format(Date())
            delay(5000L)
        }
    }

    var batteryPct by remember { mutableIntStateOf(85) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                if (level >= 0 && scale > 0) {
                    batteryPct = (level * 100) / scale
                   }
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, theme.accentBlue.copy(alpha = 0.7f), Color.Transparent)
                    )
                )
        )

        Row( 
          modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // 1. ЛЕВАЯ СЕКЦИЯ: Крупная скорость + изогнутая шкала справа от цифр
            Row(
                modifier = Modifier.weight(1.1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "$speed",
                        color = theme.textMain,
                        fontSize = 112.sp,
                        fontWeight = FontWeight.Light,
                        letterSpacing = (-3).sp
                    )
                    Text(
                        text = "km/h",
                        color = theme.textMuted,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Normal
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                CurvedSpeedScale(
                    speed = speed,
                    theme = theme,
                    modifier = Modifier
                        .width(90.dp)
                        .height(210.dp)  
                        )
            }

            // 2. ЦЕНТРАЛЬНАЯ СЕКЦИЯ: Автомобиль вид сзади в полосе движения
            Box(
                modifier = Modifier
                    .weight(1.2f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                LaneAssistCarView(
                    speed = speed,
                    theme = theme,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 3. ПРАВАЯ СЕКЦИЯ: Навигация и Аудиосистема (без панели D)
            Column(
                modifier = Modifier
                    .weight(1.1f)
                    .fillMaxHeight()
                    .padding(start = 12.dp),
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { launchApp(context, "ru.yandex.yandexnavi") }
                ) {
                    NavigationTurnArrow(
                        color = theme.accentBlue,
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(
                            text = "НАВИГАЦИЯ",
                            color = theme.textMain,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Normal
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "Я.Навигатор",
                                color = theme.accentBlue,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { launchApp(context, "ru.yandex.yandexnavi") }
                            )
                            Text("•", color = theme.textMuted, fontSize = 15.sp)
                            Text(
                                text = "2ГИС",
                                color = theme.laneGreen,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { launchApp(context, "ru.dublgis.dgismobile") }
                            )
                        }
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = trackInfo.title,
                        color = theme.textMain,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = trackInfo.artist,
                        color = theme.textMuted,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Text("⏮", color = theme.textMain, fontSize = 22.sp, modifier = Modifier.clickable { onPrev() })
                        Text(
                            text = if (trackInfo.isPlaying) "⏸" else "▶",
                            color = theme.accentBlue,
                            fontSize = 22.sp,
                            modifier = Modifier.clickable { onPlayPause() }
                            )
                        Text("⏭", color = theme.textMain, fontSize = 22.sp, modifier = Modifier.clickable { onNext() })
                    }
                }
            }
        }

        // НИЖНЯЯ ПОЛОСА СТАТУСА
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, theme.accentBlue.copy(alpha = 0.6f), Color.Transparent)
                        )
                    )
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("⛽", fontSize = 16.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = String.format(Locale.US, "%.1f km", tripKm),
                        color = theme.textMain,
                        fontSize = 18.sp
                    )
                }

                Text(
                    text = "CHEVROLET • ${theme.name}",
                    color = theme.accentBlue,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable { onSwitchTheme() }
                )

                Text(
                    text = timeText,
                    color = theme.textMain,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$batteryPct%", color = theme.textMain, fontSize = 18.sp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .width(90.dp)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(theme.textMuted.copy(alpha = 0.3f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((batteryPct / 100f).coerceIn(0.05f, 1f))
                                .background(theme.accentBlue)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CurvedSpeedScale(speed: Int, theme: CockpitTheme, modifier: Modifier = Modifier) {
    val animatedSpeed by animateFloatAsState(
        targetValue = speed.toFloat().coerceIn(0f, 180f),
        animationSpec = tween(300),
        label = "scale"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val arcRect = Size(w * 1.4f, h * 0.9f)
        val topLeft = Offset(-w * 0.95f, h * 0.05f)

        drawArc(
            color = theme.textMuted.copy(alpha = 0.35f),
            startAngle = -55f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = topLeft,
            size = arcRect,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )

        val progressAngle = (animatedSpeed / 180f) * 110f
        drawArc(
            color = theme.accentBlue,
            startAngle = 55f - progressAngle,
            sweepAngle = progressAngle,
            useCenter = false,
            topLeft = topLeft,
            size = arcRect,
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
        )

        for (i in 0..5) {
            val fraction = i / 5f
            val angleRad = Math.toRadians((55.0 - fraction * 110.0))
            val radiusX = arcRect.width / 2f
            val radiusY = arcRect.height / 2f
            val centerX = topLeft.x + radiusX
            val centerY = topLeft.y + radiusY

            val startX = centerX + (radiusX - 4f) * kotlin.math.cos(angleRad).toFloat()
            val startY = centerY + (radiusY - 4f) * kotlin.math.sin(angleRad).toFloat()
            val endX = centerX + (radiusX + 10f) * kotlin.math.cos(angleRad).toFloat()
            val endY = centerY + (radiusY + 10f) * kotlin.math.sin(angleRad).toFloat()

            drawLine(
                color = if (animatedSpeed >= i * 36) theme.accentBlue else theme.textMuted,
                start = Offset(startX, startY),
                end = Offset(endX, endY),
                strokeWidth = 2.dp.toPx()
            )
        }
    }
}

@Composable
fun LaneAssistCarView(speed: Int, theme: CockpitTheme, modifier: Modifier = Modifier) {
    val isMoving = speed > 2
    val infiniteTransition = rememberInfiniteTransition(label = "lane")
    val dashProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isMoving) (1200 / (speed / 20f).coerceAtLeast(1f)).toInt().coerceIn(150, 1000) else 1000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "dash"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f

        drawLine(
            brush = Brush.verticalGradient(listOf(Color.Transparent, theme.accentBlue)),
            start = Offset(cx - w * 0.14f, h * 0.22f),
            end = Offset(cx - w * 0.42f, h * 0.92f),
            strokeWidth = 3.dp.toPx()
        )
        drawLine(
            brush = Brush.verticalGradient(listOf(Color.Transparent, theme.accentBlue)),
            start = Offset(cx + w * 0.14f, h * 0.22f),
            end = Offset(cx + w * 0.42f, h * 0.92f),
            strokeWidth = 3.dp.toPx()
        )

        drawLine(
            brush = Brush.verticalGradient(listOf(Color.Transparent, theme.laneGreen)),
            start = Offset(cx - w * 0.09f, h * 0.35f),
            end = Offset(cx - w * 0.28f, h * 0.92f),
            strokeWidth = 2.5.dp.toPx()
        )
        drawLine(
            brush = Brush.verticalGradient(listOf(Color.Transparent, theme.laneGreen)),
            start = Offset(cx + w * 0.09f, h * 0.35f),
            end = Offset(cx + w * 0.28f, h * 0.92f),
            strokeWidth = 2.5.dp.toPx()
        )
        if (isMoving) {
            val steps = 4
            val roadSpan = h * 0.7f
            val stepH = roadSpan / steps
            val shift = dashProgress * stepH
            for (i in 0 until steps) {
                val y1 = h * 0.22f + i * stepH + shift
                val y2 = (y1 + stepH * 0.35f).coerceAtMost(h * 0.92f)
                if (y1 < h * 0.92f) {
                    drawLine(
                        color = theme.textMuted.copy(alpha = 0.35f),
                        start = Offset(cx, y1),
                        end = Offset(cx, y2),
                        strokeWidth = 3.dp.toPx()
                    )
                }
            }
        }

        drawLine(theme.laneGreen, Offset(cx - 24f, h * 0.14f), Offset(cx - 12f, h * 0.08f), 3f)
        drawLine(theme.laneGreen, Offset(cx + 24f, h * 0.14f), Offset(cx + 12f, h * 0.08f), 3f)

        val carW = w * 0.26f
        val carH = h * 0.34f
        val carTop = h * 0.44f

        drawRoundRect(
            color = Color.Black.copy(alpha = 0.65f),
            topLeft = Offset(cx - carW * 0.54f, carTop + carH * 0.78f),
            size = Size(carW * 1.08f, carH * 0.26f),
            cornerRadius = CornerRadius(16f, 16f)
        )

        val bodyPath = Path().apply {
            moveTo(cx - carW * 0.42f, carTop + carH * 0.35f)
            lineTo(cx + carW * 0.42f, carTop + carH * 0.35f)
            lineTo(cx + carW * 0.50f, carTop + carH * 0.85f)
            lineTo(cx - carW * 0.50f, carTop + carH * 0.85f)
            close()
        }
        drawPath(
            path = bodyPath,
            brush = Brush.verticalGradient(listOf(Color(0xFFF8FAFC), Color(0xFFCBD5E1)))
        )

        val cabinPath = Path().apply {
            moveTo(cx - carW * 0.32f, carTop)
            lineTo(cx + carW * 0.32f, carTop)
            lineTo(cx + carW * 0.42f, carTop + carH * 0.36f)
            lineTo(cx - carW * 0.42f, carTop + carH * 0.36f)
            close()
        }
        drawPath(path = cabinPath, color = Color(0xFFE2E8F0))

        val glassPath = Path().apply {
            moveTo(cx - carW * 0.27f, carTop + carH * 0.06f)
            lineTo(cx + carW * 0.27f, carTop + carH * 0.06f)
            lineTo(cx + carW * 0.35f, carTop + carH * 0.33f)
            lineTo(cx - carW * 0.35f, carTop + carH * 0.33f)
            close()
        }
        drawPath(path = glassPath, color = Color(0xFF0F172A))

        val tailAlpha = if (isMoving) 0.75f else 1.0f
        drawRoundRect(
            color = Color(0xFFEF4444).copy(alpha = tailAlpha),
            topLeft = Offset(cx - carW * 0.46f, carTop + carH * 0.44f),
            size = Size(carW * 0.26f, carH * 0.12f),
            cornerRadius = CornerRadius(6f, 6f)
        )
        drawRoundRect(
            color = Color(0xFFEF4444).copy(alpha = tailAlpha),
            topLeft = Offset(cx + carW * 0.20f, carTop + carH * 0.44f),
            size = Size(carW * 0.26f, carH * 0.12f),
            cornerRadius = CornerRadius(6f, 6f)
        )
    }
}

@Composable
fun NavigationTurnArrow(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.18f

        val path = Path().apply {
            moveTo(w * 0.30f, h * 0.88f)
            lineTo(w * 0.30f, h * 0.42f)
            quadraticTo(w * 0.30f, h * 0.28f, w * 0.45f, h * 0.28f)
            lineTo(w * 0.72f, h * 0.28f)
        }
        drawPath(path = path, color = color, style = Stroke(width = stroke, cap = StrokeCap.Round))

        val head = Path().apply {
            moveTo(w * 0.65f, h * 0.12f)
            lineTo(w * 0.90f, h * 0.28f)
            lineTo(w * 0.65f, h * 0.44f)
            close()
        }
        drawPath(path = head, color = color)
    }
}

data class AppModel(val label: String, val packageName: String, val icon: Drawable)

@Composable
fun AppsGridPage(theme: CockpitTheme) {
    val context = LocalContext.current
    val apps = remember {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { AppModel(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.loadIcon(pm)) }
            .sortedBy { it.label.lowercase() }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(5),
        contentPadding = PaddingValues(28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(theme.bgTop, theme.bgBottom)))
    ) {
        items(apps) { app ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { launchApp(context, app.packageName) }
                    .padding(8.dp)
            ) {
                Image(
                    bitmap = app.icon.toBitmap(96, 96).asImageBitmap(),
                    contentDescription = app.label,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = app.label,
                    color = theme.textMain,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

fun launchApp(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
    if (intent != null) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
