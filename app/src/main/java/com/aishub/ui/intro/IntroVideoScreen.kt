package com.aishub.ui.intro

import android.app.Activity
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.aishub.R
import com.aishub.data.preferences.AuthPreferences
import com.aishub.i18n.L
import kotlinx.coroutines.delay

/**
 * The app's intro: the robot animation (res/raw/intro_robot.webm) full screen on the video's own black,
 * the name and the way in. Shown once, the first launch after install (AuthPreferences.hasSeenAppIntro);
 * "Get started", "Skip" and Back all finish it.
 *
 * The screen paints itself independently of the theme (the video is always dark), so the system bars are
 * forced light while it is up; GeminiTheme's SideEffect puts them back for the mode when it goes away.
 */
@Composable
fun IntroVideoScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    var videoFailed by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(false) }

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
        }
    }

    // The name and buttons join a moment after the first beat of the animation
    LaunchedEffect(Unit) {
        delay(800)
        controlsVisible = true
    }

    BackHandler { finish() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF07080A))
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
                    VideoView(ctx).apply {
                        setBackgroundColor(AndroidColor.parseColor("#07080A"))
                        setVideoURI(Uri.parse("android.resource://${ctx.packageName}/${R.raw.intro_robot}"))
                        setOnPreparedListener { mp ->
                            mp.isLooping = true
                            start()
                        }
                        setOnErrorListener { _, _, _ ->
                            videoFailed = true
                            true
                        }
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .padding(WindowInsets.navigationBars.asPaddingValues())
                    .padding(bottom = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    color = Color.White,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = L.components.appPermissions.welcomeToAishub,
                    color = Color(0xFF9BA0A8),
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(26.dp))
                Button(
                    onClick = { finish() },
                    shape = RoundedCornerShape(27.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDB133B),
                        contentColor = Color.White
                    ),
                    elevation = null,
                    modifier = Modifier
                        .width(248.dp)
                        .height(54.dp)
                ) {
                    Text(
                        text = L.intro.getStarted,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(onClick = { finish() }) {
                    Text(
                        text = L.intro.skip,
                        color = Color(0xFF9BA0A8),
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}
