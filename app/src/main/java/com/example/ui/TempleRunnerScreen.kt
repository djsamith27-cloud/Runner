package com.example.ui

import android.opengl.GLSurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.CustomAssetsState
import com.example.game.BiomeType
import com.example.game.GamePhase
import com.example.render.TempleGlRenderer
import com.example.ui.theme.TempleCoinGold
import com.example.ui.theme.TempleCoinRim
import com.example.ui.theme.TempleEspresso
import com.example.ui.theme.TempleGold
import com.example.ui.theme.TempleGoldDeep
import com.example.ui.theme.TempleHudSurface
import com.example.ui.theme.TempleScrim
import com.example.ui.theme.TempleStoneBorder
import kotlin.math.abs

@Composable
fun TempleRunnerScreen(
    viewModel: TempleViewModel,
    modifier: Modifier = Modifier
) {
    val hudState by viewModel.hudState.collectAsStateWithLifecycle()
    val customState by viewModel.customAssetsState.collectAsStateWithLifecycle()
    val pickerError by viewModel.pickerError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 18.dp.toPx() }
    val focusRequester = remember { FocusRequester() }

    val bgPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> uri?.let { viewModel.onCustomBackgroundPicked(it) } }
    )
    val glbPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> uri?.let { viewModel.onCustomCharacterPicked(it) } }
    )

    val glSurfaceView = remember {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(
                TempleGlRenderer(
                    context = context.applicationContext,
                    gameEngine = viewModel.gameEngine,
                    customAssets = viewModel.customAssets
                )
            )
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }

    DisposableEffect(lifecycleOwner, glSurfaceView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glSurfaceView.onResume()
                Lifecycle.Event.ON_PAUSE -> glSurfaceView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TempleEspresso)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.DirectionLeft, Key.A -> {
                            viewModel.moveLeft(); true
                        }
                        Key.DirectionRight, Key.D -> {
                            viewModel.moveRight(); true
                        }
                        Key.DirectionUp, Key.W, Key.Spacebar -> {
                            viewModel.jump(); true
                        }
                        Key.DirectionDown, Key.S -> {
                            viewModel.slide(); true
                        }
                        Key.Enter -> {
                            if (hudState.phase != GamePhase.RUNNING) {
                                viewModel.startGame(); true
                            } else false
                        }
                        else -> false
                    }
                } else false
            }
    ) {
        // 3D OpenGL ES Viewport
        AndroidView(
            factory = { glSurfaceView },
            modifier = Modifier
                .fillMaxSize()
                .testTag("temple_gl_canvas")
        )

        // Touch swipe gesture layer placed above AndroidView so GLSurfaceView never swallows swipes
        if (hudState.phase == GamePhase.RUNNING) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startPos = down.position
                            var triggered = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                if (!triggered) {
                                    val dx = change.position.x - startPos.x
                                    val dy = change.position.y - startPos.y
                                    if (maxOf(abs(dx), abs(dy)) >= swipeThresholdPx) {
                                        triggered = true
                                        if (abs(dx) > abs(dy)) {
                                            if (dx < 0f) viewModel.moveLeft() else viewModel.moveRight()
                                        } else {
                                            if (dy < 0f) viewModel.jump() else viewModel.slide()
                                        }
                                    }
                                }
                                change.consume()
                                if (!change.pressed) break
                            }
                        }
                    }
            )
        }

        // Top HUD Bar + Biome Badge + Boss Health Bar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HudBar(
                distanceMeters = hudState.distanceMeters,
                coins = hudState.coins,
                bestScore = hudState.bestScore,
                modifier = Modifier.fillMaxWidth()
            )

            if (hudState.phase == GamePhase.RUNNING) {
                Spacer(modifier = Modifier.height(8.dp))
                BiomeBadge(biome = hudState.biome)

                AnimatedVisibility(
                    visible = hudState.bossActive,
                    enter = fadeIn() + scaleIn(initialScale = 0.92f),
                    exit = fadeOut() + scaleOut(targetScale = 0.92f)
                ) {
                    BossHealthBar(
                        level = hudState.bossLevel,
                        hp = hudState.bossHp,
                        maxHp = hudState.bossMaxHp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                AnimatedVisibility(
                    visible = hudState.showBossWarning,
                    enter = fadeIn() + scaleIn(initialScale = 0.86f),
                    exit = fadeOut()
                ) {
                    BossBanner(
                        text = stringResource(R.string.boss_warning),
                        accentColor = Color(0xFFFF6E40),
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }

                AnimatedVisibility(
                    visible = hudState.showBossDefeated,
                    enter = fadeIn() + scaleIn(initialScale = 0.86f),
                    exit = fadeOut()
                ) {
                    BossBanner(
                        text = stringResource(R.string.boss_defeated),
                        accentColor = Color(0xFF69F0AE),
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }
        }

        // Start & Game Over Menu Overlay
        AnimatedVisibility(
            visible = hudState.phase != GamePhase.RUNNING,
            enter = fadeIn() + scaleIn(initialScale = 0.94f),
            exit = fadeOut() + scaleOut(targetScale = 0.96f),
            modifier = Modifier.fillMaxSize()
        ) {
            MenuOverlay(
                phase = hudState.phase,
                distanceMeters = hudState.distanceMeters,
                coins = hudState.coins,
                bestScore = hudState.bestScore,
                customState = customState,
                pickerError = pickerError,
                onPickBackground = {
                    viewModel.clearPickerError()
                    bgPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onPickCharacter = {
                    viewModel.clearPickerError()
                    glbPickerLauncher.launch(arrayOf("*/*"))
                },
                onResetCustom = { viewModel.resetCustomAssets() },
                onPlayClick = { viewModel.startGame() }
            )
        }
    }
}

@Composable
private fun HudBar(
    distanceMeters: Int,
    coins: Int,
    bestScore: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.widthIn(max = 680.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        HudBadge(modifier = Modifier.testTag("hud_distance")) {
            Icon(
                imageVector = Icons.Rounded.DirectionsRun,
                contentDescription = stringResource(R.string.cd_distance_icon),
                tint = TempleGold,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.hud_distance_format, distanceMeters),
                style = MaterialTheme.typography.titleMedium.copy(
                    shadow = Shadow(color = Color.Black, offset = Offset(0f, 2f), blurRadius = 4f)
                ),
                color = Color.White
            )
        }

        HudBadge(modifier = Modifier.testTag("hud_coins")) {
            GoldCoinIcon(size = 18.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = coins.toString(),
                style = MaterialTheme.typography.titleMedium.copy(
                    shadow = Shadow(color = Color.Black, offset = Offset(0f, 2f), blurRadius = 4f)
                ),
                color = TempleCoinGold
            )
        }

        HudBadge(modifier = Modifier.testTag("hud_best")) {
            Icon(
                imageVector = Icons.Rounded.EmojiEvents,
                contentDescription = stringResource(R.string.cd_best_trophy),
                tint = TempleGold,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.hud_best_format, bestScore),
                style = MaterialTheme.typography.titleMedium.copy(
                    shadow = Shadow(color = Color.Black, offset = Offset(0f, 2f), blurRadius = 4f)
                ),
                color = Color.White
            )
        }
    }
}

@Composable
private fun HudBadge(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = TempleHudSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, TempleStoneBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            content()
        }
    }
}

@Composable
private fun BiomeBadge(
    biome: BiomeType,
    modifier: Modifier = Modifier
) {
    val (labelRes, icon, tint) = when (biome) {
        BiomeType.SUNSET -> Triple(R.string.biome_sunset, Icons.Rounded.WbSunny, TempleGold)
        BiomeType.RAIN -> Triple(R.string.biome_rain, Icons.Rounded.WaterDrop, Color(0xFF64D8FF))
        BiomeType.VOLCANO -> Triple(R.string.biome_volcano, Icons.Rounded.LocalFireDepartment, Color(0xFFFF7043))
        BiomeType.SNOW -> Triple(R.string.biome_snow, Icons.Rounded.AcUnit, Color(0xFFB3E5FC))
    }
    val label = stringResource(labelRes)
    Surface(
        modifier = modifier.testTag("biome_badge"),
        shape = RoundedCornerShape(20.dp),
        color = TempleHudSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, tint.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White
            )
        }
    }
}

@Composable
private fun BossHealthBar(
    level: Int,
    hp: Int,
    maxHp: Int,
    modifier: Modifier = Modifier
) {
    val targetFraction = (hp.toFloat() / maxHp.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(targetValue = targetFraction, label = "boss_hp")

    Surface(
        modifier = modifier
            .widthIn(max = 320.dp)
            .fillMaxWidth()
            .testTag("boss_health_bar"),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xCC1E0E0A),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF6E40))
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = stringResource(R.string.boss_title),
                        tint = Color(0xFFFF8A65),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "${stringResource(R.string.boss_title)} · Lv $level",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFFFCCBC)
                    )
                }
                Text(
                    text = "$hp / $maxHp",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp),
                color = Color(0xFFFF5252),
                trackColor = Color(0x55FFFFFF)
            )
        }
    }
}

@Composable
private fun BossBanner(
    text: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.testTag("boss_banner"),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xD91A1008),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, accentColor)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = accentColor,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun MenuOverlay(
    phase: GamePhase,
    distanceMeters: Int,
    coins: Int,
    bestScore: Int,
    customState: CustomAssetsState,
    pickerError: String?,
    onPickBackground: () -> Unit,
    onPickCharacter: () -> Unit,
    onResetCustom: () -> Unit,
    onPlayClick: () -> Unit
) {
    val isGameOver = phase == GamePhase.GAME_OVER

    if (isGameOver) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            TempleScrim,
                            Color(0xD2140A00)
                        )
                    )
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .background(
                        color = Color(0x991B1208),
                        shape = RoundedCornerShape(24.dp)
                    )
                    .border(
                        width = 1.dp,
                        color = TempleStoneBorder,
                        shape = RoundedCornerShape(24.dp)
                    )
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.menu_title_game_over),
                    style = MaterialTheme.typography.displayMedium,
                    color = TempleGold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.testTag("game_over_summary")
                ) {
                    Text(
                        text = "$distanceMeters m  ·  ",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    GoldCoinIcon(size = 18.dp)
                    Text(
                        text = " $coins  ·  Best $bestScore",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0x660E0700),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.menu_controls_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.88f),
                        textAlign = TextAlign.Center,
                        lineHeight = 22.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                Button(
                    onClick = onPlayClick,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TempleGold,
                        contentColor = TempleGoldDeep
                    ),
                    modifier = Modifier
                        .height(54.dp)
                        .widthIn(min = 190.dp)
                        .testTag("play_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.btn_play_again),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            }
        }
    } else {
        // READY state: keep the center clear so the 3D Doctor Doom character is showcased cleanly
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x66140A00),
                        0.28f to Color.Transparent,
                        0.62f to Color.Transparent,
                        1.0f to Color(0xCC140A00)
                    )
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Text(
                text = stringResource(R.string.menu_title_start),
                style = MaterialTheme.typography.displayMedium.copy(
                    shadow = Shadow(color = Color.Black, offset = Offset(0f, 3f), blurRadius = 8f)
                ),
                color = TempleGold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .background(
                        color = Color(0xB81B1208),
                        shape = RoundedCornerShape(22.dp)
                    )
                    .border(
                        width = 1.dp,
                        color = TempleStoneBorder,
                        shape = RoundedCornerShape(22.dp)
                    )
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.menu_subtitle_start),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.95f),
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.menu_controls_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.84f),
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )

                Spacer(modifier = Modifier.height(10.dp))

                CustomAssetsRow(
                    customState = customState,
                    pickerError = pickerError,
                    onPickBackground = onPickBackground,
                    onPickCharacter = onPickCharacter,
                    onResetCustom = onResetCustom
                )

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = onPlayClick,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TempleGold,
                        contentColor = TempleGoldDeep
                    ),
                    modifier = Modifier
                        .height(52.dp)
                        .widthIn(min = 190.dp)
                        .testTag("play_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.btn_play),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomAssetsRow(
    customState: CustomAssetsState,
    pickerError: String?,
    onPickBackground: () -> Unit,
    onPickCharacter: () -> Unit,
    onResetCustom: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onPickBackground,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    if (customState.hasCustomBackground) Color(0xFF69F0AE) else TempleStoneBorder
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("pick_bg_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = stringResource(R.string.btn_custom_bg),
                    tint = if (customState.hasCustomBackground) Color(0xFF69F0AE) else TempleGold,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = stringResource(
                        if (customState.hasCustomBackground) R.string.custom_bg_active else R.string.btn_custom_bg
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
            }

            OutlinedButton(
                onClick = onPickCharacter,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    if (customState.hasCustomCharacter) Color(0xFF69F0AE) else TempleStoneBorder
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("pick_glb_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = stringResource(R.string.btn_custom_glb),
                    tint = if (customState.hasCustomCharacter) Color(0xFF69F0AE) else TempleGold,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = stringResource(
                        if (customState.hasCustomCharacter) R.string.custom_glb_active else R.string.btn_custom_glb
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
            }

            if (customState.hasCustomBackground || customState.hasCustomCharacter) {
                IconButton(
                    onClick = onResetCustom,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reset_custom_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.btn_reset_custom),
                        tint = Color(0xFFFF8A65)
                    )
                }
            }
        }

        if (pickerError != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = pickerError,
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFFF8A65),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun GoldCoinIcon(
    size: Dp,
    modifier: Modifier = Modifier
) {
    val cd = stringResource(R.string.cd_coin_icon)
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = cd }
    ) {
        val r = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(color = TempleCoinGold, radius = r, center = center)
        drawCircle(
            color = TempleCoinRim,
            radius = r - 1.5f,
            center = center,
            style = Stroke(width = 2.5f)
        )
        drawCircle(
            color = Color(0xFFFFF2A6),
            radius = r * 0.38f,
            center = Offset(center.x - r * 0.2f, center.y - r * 0.2f)
        )
    }
}
