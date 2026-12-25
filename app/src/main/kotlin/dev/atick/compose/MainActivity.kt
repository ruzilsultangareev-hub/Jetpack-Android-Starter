package dev.atick.compose

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar

class MediaNotificationListener : NotificationListenerService()

data class TrackInfo(
    val title: String = "Нет активного трека",
    val artist: String = "Включите музыку",
    val cover: Bitmap? = null,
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
            title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Неизвестный трек",
            artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "Исполнитель",
            cover = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART),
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

data class CruzeThemePalette(
    val name: String,
    val background: Color,
    val cardBackground: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val textPrimary: Color,
    val textSecondary: Color
)

object CruzeThemes {
    val IceBlue = CruzeThemePalette(
        name = "Cruze Ice Blue",
        background = Color(0xFF07111A),
        cardBackground = Color(0xFF0E2030),
        accentPrimary = Color(0xFF00E5FF),
        accentSecondary = Color(0xFFE5B80B),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFF7FA6C9)
    )
    val CruzeRS = CruzeThemePalette(
        name = "Cruze RS Sport",
        background = Color(0xFF0D0D0F),
        cardBackground = Color(0xFF1A1A1E),
        accentPrimary = Color(0xFFFF1E27),
        accentSecondary = Color(0xFFFF9800),
        textPrimary = Color(0xFFF5F5F5),
        textSecondary = Color(0xFF9E9E9E)
    )
    val Daylight = CruzeThemePalette(
        name = "Cruze Daylight",
        background = Color(0xFFE8EEF2),
        cardBackground = Color(0xFFFFFFFF),
        accentPrimary = Color(0xFF006680),
        accentSecondary = Color(0xFFD4A000),
        textPrimary = Color(0xFF101820),
        textSecondary = Color(0xFF546E7A)
    )
    val allThemes = listOf(IceBlue, CruzeRS, Daylight)
}

class MainActivity : ComponentActivity() {
    private var currentSpeedKmh by mutableIntStateOf(0)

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
            CruzeLauncherApp(speed = currentSpeedKmh, mediaController = mediaController)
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
                    }
                }
            )
        } catch (_: Exception) {
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CruzeLauncherApp(speed: Int, mediaController: CarMediaController) {
    val pagerState = rememberPagerState(pageCount = { 2 })
    val trackInfo by mediaController.trackState.collectAsState()

    var isAutoTheme by remember { mutableStateOf(true) }
    var manualThemeIndex by remember { mutableIntStateOf(0) }

    val theme = if (isAutoTheme) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (hour in 7..19) CruzeThemes.Daylight else CruzeThemes.IceBlue
    } else {
        CruzeThemes.allThemes[manualThemeIndex]
    }

    HorizontalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
    ) { page ->
        when (page) {
            0 -> DashboardPage(
                speed = speed,
                theme = theme,
                isAutoTheme = isAutoTheme,
                onToggleTheme = {
                    if (isAutoTheme) {
                        isAutoTheme = false
                        manualThemeIndex = 0
                    } else if (manualThemeIndex < CruzeThemes.allThemes.lastIndex) {
                        manualThemeIndex++
                    } else {
                        isAutoTheme = true
                    }
                },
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
fun DashboardPage(
    speed: Int,
    theme: CruzeThemePalette,
    isAutoTheme: Boolean,
    onToggleTheme: () -> Unit,
    trackInfo: TrackInfo,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit
) {
    val context = LocalContext.current

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1.1f)
                .fillMaxHeight()
                .background(theme.cardBackground, RoundedCornerShape(28.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("CRUZE COCKPIT", color = theme.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = if (isAutoTheme) "АВТО-ТЕМА" else theme.name.uppercase(),
                    color = theme.accentSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { onToggleTheme() }.padding(4.dp)
                )
            }

            ModernDigitalSpeedometer(speed = speed, theme = theme, modifier = Modifier.weight(1f))

            Text("Свайп влево — все приложения ➔", color = theme.textSecondary, fontSize = 13.sp)
        }

        Box(
            modifier = Modifier
                .weight(0.95f)
                .fillMaxHeight()
                .background(theme.cardBackground, RoundedCornerShape(28.dp))
        ) {
            CarMotionVisualizer(speed = speed, theme = theme, modifier = Modifier.fillMaxSize())
            Column(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ChevroletBowtieLogo(modifier = Modifier.size(width = 110.dp, height = 46.dp))
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (speed > 2) "В ДВИЖЕНИИ" else "ПАРКОВКА",
                    color = theme.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1.25f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxWidth()
                    .background(theme.cardBackground, RoundedCornerShape(28.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text("НАВИГАЦИЯ", color = theme.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { launchApp(context, "ru.yandex.yandexnavi") },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFCC00)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f).height(64.dp)
                    ) {
                        Text("Я.Навигатор", color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { launchApp(context, "ru.dublgis.dgismobile") },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f).height(64.dp)
                    ) {
                        Text("2ГИС", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxWidth()
                    .background(theme.cardBackground, RoundedCornerShape(28.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(trackInfo.title, color = theme.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(trackInfo.artist, color = theme.textSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Button(onClick = onPrev, colors = ButtonDefaults.buttonColors(containerColor = theme.background)) {
                        Text("⏮", color = theme.textPrimary, fontSize = 18.sp)
                    }
                    Button(onClick = onPlayPause, colors = ButtonDefaults.buttonColors(containerColor = theme.accentPrimary)) {
                        Text(if (trackInfo.isPlaying) "⏸" else "▶", color = Color.Black, fontSize = 18.sp)
                    }
                    Button(onClick = onNext, colors = ButtonDefaults.buttonColors(containerColor = theme.background)) {
                        Text("⏭", color = theme.textPrimary, fontSize = 18.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun ModernDigitalSpeedometer(speed: Int, theme: CruzeThemePalette, modifier: Modifier = Modifier) {
    val animatedProgress by animateFloatAsState(
        targetValue = (speed.toFloat() / 220f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 300),
        label = "speed"
    )
    Box(modifier = modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            val strokeWidth = 20.dp.toPx()
            val diameter = size.minDimension - strokeWidth
            val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
            val arcSize = Size(diameter, diameter)

            drawArc(
                color = theme.textSecondary.copy(alpha = 0.2f),
                startAngle = 140f,
                sweepAngle = 260f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(listOf(theme.accentPrimary, theme.accentSecondary, theme.accentPrimary)),
                startAngle = 140f,
                sweepAngle = 260f * animatedProgress,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$speed", color = theme.textPrimary, fontSize = 80.sp, fontWeight = FontWeight.Black)
            Text("КМ/Ч", color = theme.accentPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun ChevroletBowtieLogo(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.12f, h * 0.35f)
            lineTo(w * 0.36f, h * 0.35f)
            lineTo(w * 0.36f, h * 0.18f)
            lineTo(w * 0.64f, h * 0.18f)
            lineTo(w * 0.64f, h * 0.35f)
            lineTo(w * 0.96f, h * 0.35f)
            lineTo(w * 0.88f, h * 0.65f)
            lineTo(w * 0.64f, h * 0.65f)
            lineTo(w * 0.64f, h * 0.82f)
            lineTo(w * 0.36f, h * 0.82f)
            lineTo(w * 0.36f, h * 0.65f)
            lineTo(w * 0.04f, h * 0.65f)
            close()
        }
        drawPath(path = path, color = Color(0xFFE5B80B))
        drawPath(path = path, color = Color(0xFFE0E0E0), style = Stroke(width = 4f))
    }
}

@Composable
fun CarMotionVisualizer(speed: Int, theme: CruzeThemePalette, modifier: Modifier = Modifier) {
    val isMoving = speed > 2
    val infiniteTransition = rememberInfiniteTransition(label = "road")
    val roadOffset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isMoving) (1500 / (speed / 15f).coerceAtLeast(1f)).toInt().coerceIn(150, 1200) else 1000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "offset"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val centerX = w / 2f
        val carWidth = w * 0.28f
        val carHeight = h * 0.42f
        val carTop = h * 0.38f

        drawLine(theme.accentPrimary.copy(alpha = 0.5f), Offset(w * 0.35f, h * 0.15f), Offset(w * 0.10f, h), 4f)
        drawLine(theme.accentPrimary.copy(alpha = 0.5f), Offset(w * 0.65f, h * 0.15f), Offset(w * 0.90f, h), 4f)

        val dashCount = 5
        val stepY = (h * 0.85f) / dashCount
        val currentShift = if (isMoving) roadOffset * stepY else 0f
        for (i in 0 until dashCount) {
            val yStart = (h * 0.15f) + (i * stepY) + currentShift
            if (yStart < h) {
                drawLine(theme.textPrimary.copy(alpha = 0.4f), Offset(centerX, yStart), Offset(centerX, (yStart + stepY * 0.4f).coerceAtMost(h)), 6f)
            }
        }

        drawRoundRect(theme.background, Offset(centerX - carWidth / 2f, carTop), Size(carWidth, carHeight), CornerRadius(24f, 24f))
        drawRoundRect(theme.accentPrimary, Offset(centerX - carWidth / 2f, carTop), Size(carWidth, carHeight), CornerRadius(24f, 24f), style = Stroke(width = 4f))
        drawRoundRect(if (isMoving) Color(0x55FF1744) else Color(0xFFFF1744), Offset(centerX - carWidth * 0.42f, carTop + carHeight - 10f), Size(carWidth * 0.84f, 8f), CornerRadius(4f, 4f))
    }
}

data class AppModel(val label: String, val packageName: String, val icon: Drawable)

@Composable
fun AppsGridPage(theme: CruzeThemePalette) {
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
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize().background(theme.background)
    ) {
        items(apps) { app ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { launchApp(context, app.packageName) }.padding(8.dp)
            ) {
                Image(bitmap = app.icon.toBitmap(96, 96).asImageBitmap(), contentDescription = app.label, modifier = Modifier.size(64.dp))
                Spacer(modifier = Modifier.height(8.dp))
                Text(app.label, color = theme.textPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
