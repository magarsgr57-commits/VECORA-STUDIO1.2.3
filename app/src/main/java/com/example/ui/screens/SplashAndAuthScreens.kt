package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.auth.attemptAutoSignIn
import com.example.auth.onGoogleSignInClicked
import com.example.data.i18n.AppStrings
import com.example.ui.components.VexoraLogoImage
import com.example.ui.components.VexoraPrimaryBrush
import com.example.ui.theme.VexoraElectricBlue
import com.example.ui.theme.VexoraObsidian
import com.example.ui.theme.VexoraPurple
import com.example.ui.theme.VexoraPurpleBright
import com.example.ui.theme.VexoraSuccess
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
  strings: AppStrings,
  onSplashFinished: () -> Unit
) {
  var targetProgress by remember { mutableFloatStateOf(0.08f) }
  val progress by animateFloatAsState(
    targetValue = targetProgress,
    animationSpec = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
    label = "splash_progress"
  )

  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  LaunchedEffect(Unit) {
    val credentialManager = CredentialManager.create(context)
    attemptAutoSignIn(
      context = context,
      credentialManager = credentialManager,
      onAuthSuccess = {},
      onUnauthenticated = {},
      scope = scope
    )
    targetProgress = 0.75f
    delay(650)
    targetProgress = 1.0f
    delay(650)
    onSplashFinished()
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(VexoraObsidian)
  ) {
    Image(
      painter = painterResource(id = R.drawable.img_splash_bg_1797014484571),
      contentDescription = "Vexora Studio Atmospheric Splash Background",
      contentScale = ContentScale.Crop,
      modifier = Modifier.fillMaxSize(),
      alpha = 0.85f
    )
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors = listOf(
              VexoraObsidian.copy(alpha = 0.35f),
              VexoraObsidian.copy(alpha = 0.6f),
              VexoraObsidian.copy(alpha = 0.94f)
            )
          )
        )
    )

    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
        .padding(32.dp)
    ) {
      Spacer(Modifier.weight(1f))

      VexoraLogoImage(size = 112.dp)

      Spacer(Modifier.height(24.dp))

      Text(
        text = buildAnnotatedString {
          withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.ExtraBold)) {
            append("VEXORA\n")
          }
          withStyle(SpanStyle(color = VexoraPurpleBright, fontWeight = FontWeight.Bold)) {
            append("STUDIO")
          }
        },
        style = MaterialTheme.typography.displayLarge.copy(fontSize = 34.sp, lineHeight = 38.sp),
        textAlign = TextAlign.Center
      )

      Spacer(Modifier.height(10.dp))

      Text(
        text = strings.tagline,
        style = MaterialTheme.typography.titleMedium,
        color = VexoraElectricBlue
      )

      Spacer(Modifier.weight(1f))

      // Glowing progress bar matching attached reference
      Box(
        modifier = Modifier
          .widthIn(max = 260.dp)
          .fillMaxWidth()
          .height(8.dp)
          .clip(RoundedCornerShape(50))
          .background(Color.White.copy(alpha = 0.14f))
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth(progress.coerceIn(0.05f, 1f))
            .height(8.dp)
            .clip(RoundedCornerShape(50))
            .background(VexoraPrimaryBrush)
        )
      }

      Spacer(Modifier.height(10.dp))

      Text(
        text = "${strings.loading} ${(progress * 100).toInt()}%",
        style = MaterialTheme.typography.labelMedium,
        color = Color.White.copy(alpha = 0.78f)
      )

      Spacer(Modifier.height(32.dp))
    }
  }
}

@Composable
fun AuthScreen(
  strings: AppStrings,
  onAuthSuccess: () -> Unit,
  onSkipLocalMode: () -> Unit
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }
  var isLoading by remember { mutableStateOf(false) }
  var errorMessage by remember { mutableStateOf<String?>(null) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(VexoraObsidian)
  ) {
    Image(
      painter = painterResource(id = R.drawable.img_splash_bg_1797014484571),
      contentDescription = null,
      contentScale = ContentScale.Crop,
      alpha = 0.48f,
      modifier = Modifier.fillMaxSize()
    )

    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
        .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
      ) {
        TextButton(
          onClick = onSkipLocalMode,
          modifier = Modifier.testTag("skip_login_button")
        ) {
          Text(
            text = strings.skipLocalMode,
            color = VexoraElectricBlue,
            style = MaterialTheme.typography.labelLarge
          )
        }
      }

      Spacer(Modifier.weight(0.6f))

      Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.widthIn(max = 460.dp)
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          VexoraLogoImage(size = 86.dp)
          Spacer(Modifier.height(16.dp))
          Text(
            text = strings.appName,
            style = MaterialTheme.typography.headlineLarge,
            color = Color.White,
            fontWeight = FontWeight.Bold
          )
          Spacer(Modifier.height(6.dp))
          Text(
            text = strings.welcomeBack,
            style = MaterialTheme.typography.headlineMedium,
            color = VexoraPurpleBright
          )
          Spacer(Modifier.height(8.dp))
          Text(
            text = strings.signInSubtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.78f),
            textAlign = TextAlign.Center
          )

          Spacer(Modifier.height(24.dp))

          Surface(
            color = Color(0xFF141423).copy(alpha = 0.92f),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, VexoraPurple.copy(alpha = 0.38f), RoundedCornerShape(22.dp))
          ) {
            Column(
              modifier = Modifier.padding(20.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
              Button(
                onClick = {
                  errorMessage = null
                  isLoading = true
                  onGoogleSignInClicked(
                    context = context,
                    credentialManager = credentialManager,
                    onAuthSuccess = {
                      isLoading = false
                      onAuthSuccess()
                    },
                    onAuthError = { msg ->
                      isLoading = false
                      errorMessage = msg
                    },
                    scope = scope,
                    onAuthCancelled = {
                      isLoading = false
                    }
                  )
                },
                enabled = !isLoading,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                  containerColor = Color.Transparent,
                  contentColor = Color.White
                ),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(54.dp)
                  .background(VexoraPrimaryBrush, RoundedCornerShape(16.dp))
                  .testTag("google_sign_in_button")
              ) {
                if (isLoading) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                  )
                } else {
                  Icon(
                    imageVector = Icons.Default.AccountCircle,
                    contentDescription = "Google Sign-In",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                  )
                  Spacer(Modifier.width(10.dp))
                  Text(
                    text = strings.signInWithGoogle,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                  )
                }
              }

              if (errorMessage != null) {
                Surface(
                  color = Color(0xFF3F1D2B),
                  shape = RoundedCornerShape(12.dp),
                  modifier = Modifier.fillMaxWidth()
                ) {
                  Text(
                    text = errorMessage!!,
                    color = Color(0xFFFCA5A5),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                  )
                }
              }
            }
          }
        }
      }

      Spacer(Modifier.weight(1f))

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
      ) {
        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = VexoraSuccess, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(
          text = "100% Real On-Device Media3 Video Engine • No Cloud Watermark on Pro",
          style = MaterialTheme.typography.labelSmall,
          color = Color.White.copy(alpha = 0.65f)
        )
      }
    }
  }
}
