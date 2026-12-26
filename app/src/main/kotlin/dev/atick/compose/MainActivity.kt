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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URL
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
    val primary: Color,
    val secondary: Color,
    val textMain: Color,
    val textMuted: Color
)

object CockpitThemes {
    val IceBlue = CockpitTheme(
        name = "ICE BLUE",
        bgTop = Color(0xFF04080D),
        bgBottom = Color(0xFF0B1929),
        primary = Color(0xFF00E5FF),
        secondary = Color(0xFF22C55E),
        textMain = Color(0xFFF8FAFC),
        textMuted = Color(0xFF64748B)
    )
    val SportRed = CockpitTheme(
        name = "CRUZE RS",
        bgTop = Color(0xFF0C0607),
        bgBottom = Color(0xFF210B0E),
        primary = Color(0xFFFF2A38),
        secondary = Color(0xFFFF9800),
        textMain = Color(0xFFF8FAFC),
        textMuted = Color(0xFF71717A)
    )
    val all = listOf(IceBlue, SportRed)
}

enum class DashboardStyle(val title: String) {
    ANGLES("ВИД 1: СПОРТ"),
    DUAL_ARCS("ВИД 2: КОЛЬЦА")
}

class MainActivity : ComponentActivity() {
    private var currentSpeedKmh by mutableIntStateOf(0)
    private var maxSpeedKmh by mutableIntStateOf(0)
    private var tripDistanceKm by mutableFloatStateOf(0f)
    private var tripStartTimeMs by mutableLongStateOf(System.currentTimeMillis())
    private var currentWeatherText by mutableStateOf("--°C")
    private var lastLocation: Location? = null
    private var lastWeatherFetchTime = 0L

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
            CruzeCwgStyleLauncher(
                speed = currentSpeedKmh,
                maxSpeed = maxSpeedKmh,
                tripKm = tripDistanceKm,
                tripStartMs = tripStartTimeMs,
                weatherText = currentWeatherText,
                onResetTrip = {
                    tripDistanceKm = 0f
                    maxSpeedKmh = 0
                    tripStartTimeMs = System.currentTimeMillis()
                },
                mediaController = mediaController
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGpsTracking() {
        try {
            val locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val lastKnown = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (lastKnown != null) {
                fetchWeatherAsync(lastKnown.latitude, lastKnown.longitude)
            }

            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000L,
                1f,
                object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        val spd = (location.speed * 3.6).toInt()
                        currentSpeedKmh = spd
                        if (spd > maxSpeedKmh) maxSpeedKmh = spd

                        lastLocation?.let { prev ->
                            val distMeters = prev.distanceTo(location)
                            if (distMeters in 1f..200f) {
                                tripDistanceKm += distMeters / 1000f
                            }
                        }
                        lastLocation = location

                        val now = System.currentTimeMillis()
                        if (now - lastWeatherFetchTime > 15 * 60 * 1000L) {
                            lastWeatherFetchTime = now
                            fetchWeatherAsync(location.latitude, location.longitude)
                        }
                    }
                }
            )
        } catch (_: Exception) {
        }
    }
    private fun fetchWeatherAsync(lat: Double, lon: Double) {
        Thread {
            try {
                val baseUrl = "https://open-meteo.com"
                val query = "/v1/forecast?latitude=$lat&longitude=$lon&current_weather=true"
                val jsonStr = URL(baseUrl + query).readText()
                val temp = JSONObject(jsonStr).getJSONObject("current_weather").getDouble("temperature")
                val sign = if (temp > 0) "+" else ""
                currentWeatherText = String.format(Locale.US, "%s%.0f°C", sign, temp)
            } catch (_: Exception) {
            }
        }.start()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CruzeCwgStyleLauncher(
    speed: Int,
    maxSpeed: Int,
    tripKm: Float,
    tripStartMs: Long,
    weatherText: String,
    onResetTrip: () -> Unit,
    mediaController: CarMediaController
) {
    val pagerState = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val trackInfo by mediaController.trackState.collectAsState()

    var themeIndex by remember { mutableIntStateOf(0) }
    var styleIndex by remember { mutableIntStateOf(0) }

    val theme = CockpitThemes.all[themeIndex]
    val style = DashboardStyle.entries[styleIndex]

    HorizontalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(theme.bgTop, theme.bgBottom)))
    ) { page ->
        when (page) {
            0 -> CwgCockpitScreen(
                speed = speed,
                maxSpeed = maxSpeed,
                tripKm = tripKm,
                tripStartMs = tripStartMs,
                weatherText = weatherText,
                theme = theme,
                style = style,
                onSwitchStyle = { styleIndex = (styleIndex + 1) % DashboardStyle.entries.size },
                onSwitchTheme = { themeIndex = (themeIndex + 1) % CockpitThemes.all.size },
                onResetTrip = onResetTrip,
                onOpenMenu = { scope.launch { pagerState.animateScrollToPage(1) } },
                trackInfo = trackInfo,
                onPlayPause = { mediaController.playPause() },
                onNext = { mediaController.nextTrack() },
                onPrev = { mediaController.prevTrack() }
            )
            1 -> DecoratedAppsMenu(
                theme = theme,
                onBackToCockpit = { scope.launch { pagerState.animateScrollToPage(0) } }
            )
        }
    }
}
@Composable
fun CwgCockpitScreen(
    speed: Int,
    maxSpeed: Int,
    tripKm: Float,
    tripStartMs: Long,
    weatherText: String,
    theme: CockpitTheme,
    style: DashboardStyle,
    onSwitchStyle: () -> Unit,
    onSwitchTheme: () -> Unit,
    onResetTrip: () -> Unit,
    onOpenMenu: () -> Unit,
    trackInfo: TrackInfo,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit
) {
    val context = LocalContext.current
    var timeText by remember { mutableStateOf("12:00") }
    var dateText by remember { mutableStateOf("СБ, 26 ДЕК") }
    var elapsedMinutes by remember { mutableIntStateOf(0) }

    LaunchedEffect(tripStartMs) {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val dateFmt = SimpleDateFormat("EEE, d MMM", Locale("ru"))
        while (true) {
            val now = Date()
            timeText = timeFmt.format(now)
            dateText = dateFmt.format(now).uppercase()
            elapsedMinutes = ((System.currentTimeMillis() - tripStartMs) / 60000L).toInt()
            delay(5000L)
        }
    }

    var batteryPct by remember { mutableIntStateOf(80) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val lvl = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val sc = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                if (lvl >= 0 && sc > 0) batteryPct = (lvl * 100) / sc
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }

    val avgSpeed = if (elapsedMinutes > 0) ((tripKm / (elapsedMinutes / 60f))).toInt() else 0

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.primary.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = size.width * 0.45f
                ),
                radius = size.width * 0.45f,
                center = Offset(size.width / 2f, size.height / 2f)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xDD0B121A))
                        .border(1.5.dp, theme.primary.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                        .clickable { onSwitchStyle() }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(style.title, color = theme.primary, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xDD0B121A))
                        .border(1.5.dp, theme.secondary.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                        .clickable { onSwitchTheme() }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text("CHEVROLET • ${theme.name}", color = theme.textMain, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("ПОГОДА: $weatherText", color = theme.primary, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                Text("АКБ: $batteryPct%", color = theme.secondary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }

        when (style) {
            DashboardStyle.ANGLES -> {
                Box(modifier = Modifier.fillMaxSize().padding(top = 60.dp, bottom = 92.dp, start = 24.dp, end = 24.dp)) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val leftAngle = Path().apply {
                            moveTo(w * 0.30f, h * 0.08f)
                            lineTo(w * 0.19f, h * 0.48f)
                            lineTo(w * 0.30f, h * 0.92f)
                        }
                        drawPath(leftAngle, color = theme.primary, style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round))

                        val rightAngle = Path().apply {
                            moveTo(w * 0.70f, h * 0.08f)
                            lineTo(w * 0.81f, h * 0.48f)
                            lineTo(w * 0.70f, h * 0.92f)
                        }
                        drawPath(rightAngle, color = theme.secondary, style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round))
                    }

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1.1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$speed", color = theme.textMain, fontSize = 122.sp, fontWeight = FontWeight.Black, letterSpacing = (-3).sp)
                            Text("KM/H", color = theme.primary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x990A131E))
                                    .clickable { onResetTrip() }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text(String.format(Locale.US, "TRIP %.1f км", tripKm), color = theme.textMain, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("MAX $maxSpeed", color = theme.secondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("AVG $avgSpeed", color = theme.textMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Column(
                            modifier = Modifier.weight(0.9f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ChevroletEmblemCanvas(modifier = Modifier.size(width = 160.dp, height = 64.dp))
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(timeText, color = theme.textMain, fontSize = 52.sp, fontWeight = FontWeight.Bold)
                            Text(dateText, color = theme.textMuted, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }

                        Column(
                            modifier = Modifier.weight(1.1f).padding(end = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(trackInfo.title, color = theme.textMain, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(trackInfo.artist, color = theme.textMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            AudioEqualizerCanvas(
                                isPlaying = trackInfo.isPlaying,
                                color = theme.primary,
                                modifier = Modifier.width(180.dp).height(34.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                                Text("⏮", color = theme.textMain, fontSize = 30.sp, modifier = Modifier.clickable { onPrev() })
                                Text(if (trackInfo.isPlaying) "⏸" else "▶", color = theme.primary, fontSize = 30.sp, modifier = Modifier.clickable { onPlayPause() })
                                Text("⏭", color = theme.textMain, fontSize = 30.sp, modifier = Modifier.clickable { onNext() })
                            }
                        }
                    }
                }
            }

            DashboardStyle.DUAL_ARCS -> {
                val animProgress by animateFloatAsState((speed / 220f).coerceIn(0f, 1f), tween(250), label = "arc")
                Row(
                    modifier = Modifier.fillMaxSize().padding(top = 60.dp, bottom = 92.dp, start = 28.dp, end = 28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1.15f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        DetailedGaugeCanvas(
                            progress = animProgress,
                            startAngle = 115f,
                            sweepAngle = 230f,
                            tickCount = 22,
                            activeColor = theme.primary,
                            mutedColor = theme.textMuted,
                            modifier = Modifier.fillMaxSize().padding(8.dp)
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$speed", color = theme.textMain, fontSize = 100.sp, fontWeight = FontWeight.Black, letterSpacing = (-2).sp)
                            Text("KM/H", color = theme.secondary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = String.format(Locale.US, "TRIP %.1f • MAX %d", tripKm, maxSpeed),
                                color = theme.textMuted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { onResetTrip() }
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(0.75f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        ChevroletEmblemCanvas(modifier = Modifier.size(width = 140.dp, height = 56.dp))
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(timeText, color = theme.textMain, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                        Text(dateText, color = theme.textMuted, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }

                    Box(modifier = Modifier.weight(1.15f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        DetailedGaugeCanvas(
                            progress = if (trackInfo.isPlaying) 0.75f else 0.25f,
                            startAngle = -165f,
                            sweepAngle = 230f,
                            tickCount = 22,
                            activeColor = theme.secondary,
                            mutedColor = theme.textMuted,
                            modifier = Modifier.fillMaxSize().padding(8.dp)
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 28.dp)
                        ) {
                            Text(trackInfo.title, color = theme.textMain, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(modifier = Modifier.height(10.dp))
                            AudioEqualizerCanvas(
                                isPlaying = trackInfo.isPlaying,
                                color = theme.secondary,
                                modifier = Modifier.width(150.dp).height(28.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                                Text("⏮", color = theme.textMain, fontSize = 28.sp, modifier = Modifier.clickable { onPrev() })
                                Text(if (trackInfo.isPlaying) "⏸" else "▶", color = theme.primary, fontSize = 28.sp, modifier = Modifier.clickable { onPlayPause() })
                                Text("⏭", color = theme.textMain, fontSize = 28.sp, modifier = Modifier.clickable { onNext() })
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0xEB060B10))
                .border(1.dp, theme.primary.copy(alpha = 0.25f))
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CwgDockTile("🧭 Я.НАВИГАТОР", Color(0xFFFFCC00), Color.Black, Modifier.weight(1f)) {
                launchApp(context, "ru.yandex.yandexnavi")
            }
            CwgDockTile("🗺️ 2ГИС", Color(0xFF22C55E), Color.White, Modifier.weight(1f)) {
                launchApp(context, "ru.dublgis.dgismobile")
            }
            CwgDockTile("🎵 МУЗЫКА", Color(0xFF132234), theme.textMain, Modifier.weight(1f)) {
                launchApp(context, "ru.yandex.music")
            }
            CwgDockTile("⚙️ НАСТРОЙКИ", Color(0xFF132234), theme.textMain, Modifier.weight(1f)) {
                context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            CwgDockTile("⊞ ВСЕ ПРИЛОЖЕНИЯ", theme.primary, Color.Black, Modifier.weight(1.15f)) {
                onOpenMenu()
            }
        }
    }
}
@Composable
fun CwgDockTile(
    label: String,
    bgColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = textColor, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}

@Composable
fun AudioEqualizerCanvas(isPlaying: Boolean, color: Color, modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "eq")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Canvas(modifier = modifier) {
        val barCount = 14
        val gap = 4.dp.toPx()
        val barWidth = (size.width - gap * (barCount - 1)) / barCount
        for (i in 0 until barCount) {
            val factor = if (isPlaying) {
                (0.25f + 0.75f * kotlin.math.abs(kotlin.math.sin(phase + i * 0.65f))).toFloat()
            } else {
                0.15f
            }
            val barHeight = size.height * factor
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barWidth + gap), size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(4f, 4f)
            )
        }
    }
}

@Composable
fun ChevroletEmblemCanvas(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.12f, h * 0.34f)
            lineTo(w * 0.36f, h * 0.34f)
            lineTo(w * 0.36f, h * 0.16f)
            lineTo(w * 0.64f, h * 0.16f)
            lineTo(w * 0.64f, h * 0.34f)
            lineTo(w * 0.96f, h * 0.34f)
            lineTo(w * 0.88f, h * 0.66f)
            lineTo(w * 0.64f, h * 0.66f)
            lineTo(w * 0.64f, h * 0.84f)
            lineTo(w * 0.36f, h * 0.84f)
            lineTo(w * 0.36f, h * 0.66f)
            lineTo(w * 0.04f, h * 0.66f)
            close()
        }
        drawPath(path = path, color = Color(0xFFE5B80B))
        drawPath(path = path, color = Color(0xFFE2E8F0), style = Stroke(width = 3.dp.toPx()))
    }
}

@Composable
fun DetailedGaugeCanvas(
    progress: Float,
    startAngle: Float,
    sweepAngle: Float,
    tickCount: Int,
    activeColor: Color,
    mutedColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val strokeW = 14.dp.toPx()
        val arcPad = strokeW / 2f
        val arcSize = Size(size.width - strokeW, size.height - strokeW)

        drawArc(
            color = mutedColor.copy(alpha = 0.22f),
            startAngle = startAngle,
            sweepAngle = sweepAngle,
            useCenter = false,
            topLeft = Offset(arcPad, arcPad),
            size = arcSize,
            style = Stroke(width = strokeW, cap = StrokeCap.Butt)
        )

        drawArc(
            color = activeColor,
            startAngle = startAngle,
            sweepAngle = sweepAngle * progress,
            useCenter = false,
            topLeft = Offset(arcPad, arcPad),
            size = arcSize,
            style = Stroke(width = strokeW, cap = StrokeCap.Butt)
        )

        val cx = size.width / 2f
        val cy = size.height / 2f
        val outerR = (size.minDimension / 2f) - strokeW - 4.dp.toPx()

        for (i in 0..tickCount) {
            val fraction = i.toFloat() / tickCount
            val angleDeg = startAngle + sweepAngle * fraction
            val angleRad = Math.toRadians(angleDeg.toDouble())
            val isMajor = i % 2 == 0
            val tickLen = if (isMajor) 14.dp.toPx() else 7.dp.toPx()
            val innerR = outerR - tickLen

            val x1 = cx + innerR * kotlin.math.cos(angleRad).toFloat()
            val y1 = cy + innerR * kotlin.math.sin(angleRad).toFloat()
            val x2 = cx + outerR * kotlin.math.cos(angleRad).toFloat()
            val y2 = cy + outerR * kotlin.math.sin(angleRad).toFloat()

            drawLine(
                color = if (fraction <= progress) activeColor else mutedColor.copy(alpha = 0.7f),
                start = Offset(x1, y1),
                end = Offset(x2, y2),
                strokeWidth = if (isMajor) 2.5.dp.toPx() else 1.5.dp.toPx()
            )
        }
    }
}

data class AppModel(val label: String, val packageName: String, val icon: Drawable)

@Composable
fun DecoratedAppsMenu(theme: CockpitTheme, onBackToCockpit: () -> Unit) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }

    val allApps = remember {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { AppModel(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.loadIcon(pm)) }
            .sortedBy { it.label.lowercase() }
    }

    val filteredApps = remember(searchQuery, allApps) {
        if (searchQuery.isBlank()) allApps
        else allApps.filter { it.label.contains(searchQuery, ignoreCase = true) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(Color(0xFF070D14))
            .border(
                width = 2.5.dp,
                brush = Brush.linearGradient(listOf(theme.primary, theme.secondary, theme.primary)),
                shape = RoundedCornerShape(30.dp)
            )
            .padding(24.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(theme.primary)
                        .clickable { onBackToCockpit() }
                        .padding(horizontal = 22.dp, vertical = 12.dp)
                ) {
                    Text("⬅ НА ПРИБОРКУ", color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.Black)
                }

                Text(
                    text = "CHEVROLET CRUZE • МЕНЮ",
                    color = theme.textMain,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.5.sp
                )

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Поиск программы...", color = theme.textMuted, fontSize = 15.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = theme.primary,
                        unfocusedBorderColor = theme.textMuted.copy(alpha = 0.5f),
                        focusedTextColor = theme.textMain,
                        unfocusedTextColor = theme.textMain
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.width(260.dp).height(56.dp)
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredApps) { app ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xFF0E1824))
                            .border(1.5.dp, theme.primary.copy(alpha = 0.3f), RoundedCornerShape(20.dp))
                            .clickable { launchApp(context, app.packageName) }
                            .padding(14.dp)
                    ) {
                        Image(
                            bitmap = app.icon.toBitmap(128, 128).asImageBitmap(),
                            contentDescription = app.label,
                            modifier = Modifier.size(72.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                                            text = app.label,
                            color = theme.textMain,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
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
