package echo.music.iad1tya.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dagger.hilt.android.EntryPointAccessors
import echo.music.iad1tya.LocalDatabase
import echo.music.iad1tya.LocalPlayerConnection
import echo.music.iad1tya.constants.LiquidGlassGlobalEnabledKey
import echo.music.iad1tya.constants.LiquidGlassPlayerEnabledKey
import echo.music.iad1tya.constants.LiquidGlassSurfaceOpacityKey
import echo.music.iad1tya.constants.LiquidGlassSurfaceTintColorKey
import echo.music.iad1tya.constants.PlayerBackgroundStyle
import echo.music.iad1tya.constants.PlayerBackgroundStyleKey
import echo.music.iad1tya.db.entities.LyricsEntity
import echo.music.iad1tya.lyrics.LyricsUtils.parseLyrics
import echo.music.iad1tya.models.MediaMetadata
import echo.music.iad1tya.ui.component.shimmer.ShimmerHost
import echo.music.iad1tya.ui.component.shimmer.TextPlaceholder
import echo.music.iad1tya.utils.rememberEnumPreference
import echo.music.iad1tya.utils.rememberPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun PlayerSyncedLyricsView(
  mediaMetadata: MediaMetadata?,
  positionProvider: () -> Long,
  modifier: Modifier = Modifier,
) {
  val playerConnection = LocalPlayerConnection.current ?: return
  val currentLyrics by playerConnection.currentLyrics.collectAsState(initial = null)
  val context = LocalContext.current
  val database = LocalDatabase.current
  val coroutineScope = rememberCoroutineScope()

  // ZW MUSIC: reuse the user's existing theme and glass preferences.
  val glassGlobal by rememberPreference(LiquidGlassGlobalEnabledKey, defaultValue = true)
  val glassPlayer by rememberPreference(LiquidGlassPlayerEnabledKey, defaultValue = true)
  val glassOpacity by rememberPreference(LiquidGlassSurfaceOpacityKey, defaultValue = 0.4f)
  val glassTintInt by rememberPreference(LiquidGlassSurfaceTintColorKey, defaultValue = 0)
  val playerBackground by rememberEnumPreference(
    PlayerBackgroundStyleKey, defaultValue = PlayerBackgroundStyle.LIQUID_GLASS,
  )
  val glassEnabled = glassGlobal && glassPlayer
  val accent = MaterialTheme.colorScheme.primary
  val glassTint = if (glassTintInt == 0) accent else Color(glassTintInt)
  val foreground = if (playerBackground == PlayerBackgroundStyle.DEFAULT) {
    MaterialTheme.colorScheme.onSurface
  } else Color.White
  val panelBase = if (playerBackground == PlayerBackgroundStyle.DEFAULT) {
    MaterialTheme.colorScheme.surface
  } else Color.Black
  val opacity = glassOpacity.coerceIn(0f, 1f)
  val panelShape = RoundedCornerShape(20.dp)
  val panelModifier = if (glassEnabled) {
    Modifier.clip(panelShape)
      .background(
        Brush.linearGradient(
          listOf(panelBase.copy(alpha = 0.30f + opacity * 0.45f),
            glassTint.copy(alpha = 0.08f + opacity * 0.18f),
            panelBase.copy(alpha = 0.30f + opacity * 0.45f)),
        ),
      )
      .border(
        1.dp,
        Brush.linearGradient(listOf(accent.copy(alpha = 0.65f), Color.White.copy(alpha = 0.15f), accent.copy(alpha = 0.25f))),
        panelShape,
      )
      .padding(horizontal = 14.dp, vertical = 12.dp)
  } else Modifier

  LaunchedEffect(mediaMetadata?.id, currentLyrics) {
    if (mediaMetadata != null && currentLyrics == null) {
      delay(500)
      coroutineScope.launch(Dispatchers.IO) {
        try {
          val existing = database.lyrics(mediaMetadata.id).firstOrNull()
          if (existing != null) return@launch
          val entryPoint =
            EntryPointAccessors.fromApplication(
              context.applicationContext,
              echo.music.iad1tya.di.LyricsHelperEntryPoint::class.java,
            )
          val lyricsHelper = entryPoint.lyricsHelper()
          val fetchedLyricsWithProvider = lyricsHelper.getLyrics(mediaMetadata)
          database.query {
            upsert(
              LyricsEntity(
                mediaMetadata.id,
                fetchedLyricsWithProvider.lyrics ?: "",
                fetchedLyricsWithProvider.providerName,
              ),
            )
          }
        } catch (e: kotlinx.coroutines.CancellationException) {
          throw e
        } catch (e: Exception) {
          // Ignore failures
        }
      }
    }
  }

  val lines =
    remember(currentLyrics) {
      val lyricsText = currentLyrics?.lyrics?.trim()
      if (lyricsText.isNullOrEmpty() || lyricsText == LyricsEntity.LYRICS_NOT_FOUND)
        return@remember emptyList()
      parseLyrics(lyricsText).filter { it.text.isNotBlank() }
    }

  val latestPositionProvider by rememberUpdatedState(positionProvider)
  var currentPosition by remember { mutableLongStateOf(0L) }
  LaunchedEffect(Unit) {
    while (isActive) {
      withFrameMillis {
        currentPosition = latestPositionProvider()
      }
    }
  }

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .padding(horizontal = echo.music.iad1tya.constants.PlayerHorizontalPadding),
    contentAlignment = Alignment.CenterStart,
  ) {
    if (currentLyrics == null) {
      // Loading skeleton
      ShimmerHost(modifier = Modifier.fillMaxWidth().then(panelModifier)) {
        TextPlaceholder(
          height = 20.dp,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth(0.6f),
        )
      }
    } else if (lines.isEmpty()) {
      // No synced lyrics found - just empty state, show nothing
    } else {
      val currentLineIndex =
        remember(currentPosition, lines) {
          val index = lines.indexOfLast { it.time <= currentPosition }
          if (index >= 0) index else 0
        }
      val currentLine = lines.getOrNull(currentLineIndex)?.text ?: ""

      Box(modifier = Modifier.fillMaxWidth().then(panelModifier)) {
        AnimatedContent(
          targetState = currentLine,
          transitionSpec = {
            (fadeIn(animationSpec = tween(400, easing = FastOutSlowInEasing)) +
                slideInVertically(
                  animationSpec =
                    spring(
                      dampingRatio = Spring.DampingRatioNoBouncy,
                      stiffness = Spring.StiffnessLow,
                    ),
                ) { height ->
                  height / 2
                })
              .togetherWith(
                fadeOut(animationSpec = tween(250, easing = FastOutSlowInEasing)) +
                  slideOutVertically(animationSpec = tween(250, easing = FastOutSlowInEasing)) {
                    height ->
                    -height / 2
                  },
              )
              .using(SizeTransform(clip = false))
          },
          label = "ZW SyncedLyrics",
        ) { lineText ->
          Text(
            text = lineText,
            color = foreground,
            style = MaterialTheme.typography.titleLarge.copy(
              fontSize = 22.sp,
              lineHeight = 29.sp,
              fontWeight = FontWeight.Bold,
              letterSpacing = 0.2.sp,
              shadow = if (glassEnabled) Shadow(color = accent.copy(alpha = 0.7f), blurRadius = 12f) else null,
            ),
            textAlign = TextAlign.Start,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }
  }
}
