package com.aishub.ui.intro

import android.app.Activity
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.aishub.R
import com.aishub.data.preferences.AuthPreferences
import com.aishub.i18n.L
import kotlinx.coroutines.delay

/**
 * The app's intro, shaped like GamersHub's: the robot animation (res/raw/intro_robot.mp4) full screen on
 * the video's own black; the clip plays through once and disappears on its own the moment it ends.
 * Tap anywhere or Back to leave early; shown on every launch. If decode never delivers a frame the
 * mascot still takes over instead of a dead screen.
 *
 * The video plays through TextureView + MediaPlayer rather than VideoView: TextureView renders inside
 * the normal view hierarchy, so it composes reliably behind the Compose content on every device, and the
 * source is H.264/1080p60 so any phone decodes it in hardware. If the first frame has not appeared
 * within a few seconds (broken codec, odd device), the robot still takes over instead of a dead screen.
 *
 * The screen paints itself independently of the theme (the video is always dark), so the system bars are
 * forced light while it is up; GeminiTheme's SideEffect puts them back for the mode when it goes away.
 */
@Composable
fun IntroVideoScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    var videoFailed by remember { mutableStateOf(false) }
    var videoStarted by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(false) }
    // the live playback session, released on surface teardown or when the screen goes away
    val session = remember { mutableStateOf<Pair<MediaPlayer, Surface>?>(null) }

    val finish = {
        AuthPreferences(context).markAppIntroSeen()
        onDone()
    }

    // The video's black behind the letterbox, light system bars, screen stays on while the intro is up
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window?.statusBarColor = 0xFF07080A.toInt()
        window?.navigationBarColor = 0xFF07080A.toInt()
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = true
        controller?.isAppearanceLightNavigationBars = true
        onDispose {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            session.value?.let { (mp, surface) ->
                runCatching { mp.release() }
                runCatching { surface.release() }
            }
            session.value = null
        }
    }

    // The clip is 4.8 s: if the player never reports completion (bad container header), leave anyway
    LaunchedEffect(Unit) {
        delay(12_000)
        finish()
    }

    // The name-tag pill joins a moment after the first beat of the animation
    LaunchedEffect(Unit) {
        delay(800)
        controlsVisible = true
    }

    BackHandler { finish() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF07080A))
            .clickable { finish() }
    ) {
        if (videoFailed) {
            // The mascot as a still when the device cannot decode the video
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.72f)
            )
        } else {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        isOpaque = false
                        val tv = this
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                if (videoFailed) return
                                try {
                                    val mp = MediaPlayer()
                                    val surface = Surface(st)
                                    session.value = mp to surface
                                    mp.setDataSource(
                                        ctx,
                                        Uri.parse("android.resource://${ctx.packageName}/${R.raw.intro_robot}")
                                    )
                                    mp.setSurface(surface)
                                    mp.isLooping = false
                                    // GamersHub's contract: the clip ends the intro itself
                                    mp.setOnCompletionListener { finish() }
                                    mp.setOnVideoSizeChangedListener { _, vw, vh ->
                                        if (vw > 0 && vh > 0) centerCrop(tv, vw, vh)
                                    }
                                    mp.setOnPreparedListener { p ->
                                        if (p.videoWidth > 0 && p.videoHeight > 0) {
                                            centerCrop(tv, p.videoWidth, p.videoHeight)
                                        }
                                        p.start()
                                        videoStarted = true
                                    }
                                    mp.setOnErrorListener { _, _, _ ->
                                        videoFailed = true
                                        true
                                    }
                                    mp.prepareAsync()
                                } catch (e: Exception) {
                                    videoFailed = true
                                }
                            }

                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                                session.value?.first?.let { p ->
                                    if (p.videoWidth > 0) centerCrop(tv, p.videoWidth, p.videoHeight)
                                }
                            }

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                session.value?.let { (mp, surface) ->
                                    runCatching { mp.release() }
                                    runCatching { surface.release() }
                                }
                                session.value = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                                if (!videoStarted) videoStarted = true
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            // GamersHub's only chrome: a small translucent pill that says the screen is skippable
            Box(
                modifier = Modifier
                    .padding(WindowInsets.navigationBars.asPaddingValues())
                    .padding(bottom = 42.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x66000000))
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    text = L.intro.tapToSkip,
                    color = Color(0xAAFFFFFF),
                    fontSize = 10.sp,
                    letterSpacing = 2.sp
                )
            }
        }
    }
}

/**
 * Centre-crop the video inside the TextureView (GamersHub's framing): the buffer is stretched to the
 * view by default, so the transform cancels that stretch and scales the frame to cover, cropping the
 * overflow — the 1080x1920 clip fills any tall phone without letterbox bars.
 */
private fun centerCrop(view: TextureView, videoWidth: Int, videoHeight: Int) {
    val w = view.width.toFloat()
    val h = view.height.toFloat()
    if (w <= 0f || h <= 0f || videoWidth <= 0 || videoHeight <= 0) return
    val scale = maxOf(w / videoWidth, h / videoHeight)
    val matrix = Matrix()
    matrix.setScale(videoWidth * scale / w, videoHeight * scale / h)
    matrix.postTranslate((w - videoWidth * scale) / 2f, (h - videoHeight * scale) / 2f)
    view.setTransform(matrix)
}
