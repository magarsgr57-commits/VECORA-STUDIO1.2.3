package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiAssistantVM"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
  "unavailable",
  "overloaded",
  "high demand",
  "resource exhausted",
  "resource_exhausted",
  "quota",
  "rate limit",
  "too many requests",
  "deadline exceeded"
)

sealed interface GeminiChatUiState {
  data object Idle : GeminiChatUiState
  data object Loading : GeminiChatUiState
  data class Streaming(val text: String) : GeminiChatUiState
  data class Success(val text: String) : GeminiChatUiState
  data class Error(val message: String) : GeminiChatUiState
}

data class StudioRecipe(
  val recipeName: String,
  val lutId: String,
  val vfxId: String,
  val titleOverlay: String,
  val contrastAdjust: Float,
  val saturationAdjust: Float,
  val temperatureAdjust: Float,
  val editingTips: List<String>
)

sealed interface GeminiRecipeUiState {
  data object Idle : GeminiRecipeUiState
  data object Loading : GeminiRecipeUiState
  data class Success(val recipe: StudioRecipe) : GeminiRecipeUiState
  data class Error(val message: String) : GeminiRecipeUiState
}

data class AssistantChatTurn(
  val isUser: Boolean,
  val text: String,
  val hasAttachedFrame: Boolean = false
)

class GeminiAssistantViewModel : ViewModel() {

  private val assistantSystemInstruction = content {
    text(
      "You are the Vexora Studio Assistant inside a professional Android video editing app. " +
        "Help creators craft video scripts, bilingual English and Nepali captions, color grading recipes, " +
        "pacing advice, and transition ideas concisely and practically."
    )
  }

  private val recipeSchema = Schema.obj(
    properties = mapOf(
      "recipeName" to Schema.string(description = "Short creative name for this editing recipe"),
      "lutId" to Schema.enumeration(
        values = listOf(
          "none", "teal_orange", "dark_moody", "golden_film", "vintage_film",
          "cyberpunk", "nature_film", "kodak_2383", "fuji_eterna", "cinema_blue",
          "orange_blue", "bw_noir", "soft_pastel", "anime_color", "night_city",
          "sunset_glow", "wedding_film", "travel_film"
        ),
        description = "Best matching LUT ID from Vexora Studio catalog"
      ),
      "vfxId" to Schema.enumeration(
        values = listOf(
          "elec_lightning", "elec_aura", "elec_sparks", "fire_overlay", "fire_sparks",
          "dig_rgb", "dig_glitch", "cin_flare", "cin_leak", "cin_bokeh", "cin_grain",
          "cin_shake", "wea_rain", "wea_snow", "ani_impact", "ani_speed"
        ),
        description = "Best matching VFX layer ID from Vexora Studio catalog"
      ),
      "titleOverlay" to Schema.string(description = "Short punchy overlay title text (max 32 chars)"),
      "contrastAdjust" to Schema.double(description = "Contrast shift between -0.25 and 0.35"),
      "saturationAdjust" to Schema.double(description = "Saturation shift between -0.4 and 0.4"),
      "temperatureAdjust" to Schema.double(description = "Color temperature shift between -0.35 and 0.35"),
      "editingTips" to Schema.array(
        items = Schema.string(),
        description = "3 short actionable timeline editing tips"
      )
    )
  )

  private fun createChatModel(modelName: String, level: ThinkingLevel): GenerativeModel =
    Firebase.ai.generativeModel(
      modelName = modelName,
      generationConfig = generationConfig {
        thinkingConfig = thinkingConfig {
          thinkingLevel = level
        }
      },
      systemInstruction = assistantSystemInstruction
    )

  private fun createRecipeModel(modelName: String, level: ThinkingLevel): GenerativeModel =
    Firebase.ai.generativeModel(
      modelName = modelName,
      generationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = recipeSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
          thinkingLevel = level
        }
      },
      systemInstruction = assistantSystemInstruction
    )

  private val primaryChatModel by lazy {
    createChatModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
  }

  private val fallbackChatModel by lazy {
    createChatModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
  }

  private val primaryRecipeModel by lazy {
    createRecipeModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
  }

  private val fallbackRecipeModel by lazy {
    createRecipeModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
  }

  private val _chatUiState = MutableStateFlow<GeminiChatUiState>(GeminiChatUiState.Idle)
  val chatUiState: StateFlow<GeminiChatUiState> = _chatUiState.asStateFlow()

  private val _recipeUiState = MutableStateFlow<GeminiRecipeUiState>(GeminiRecipeUiState.Idle)
  val recipeUiState: StateFlow<GeminiRecipeUiState> = _recipeUiState.asStateFlow()

  private val _chatMessages = MutableStateFlow<List<AssistantChatTurn>>(emptyList())
  val chatMessages: StateFlow<List<AssistantChatTurn>> = _chatMessages.asStateFlow()

  private val modelHistory = mutableListOf<Content>()

  private fun isTransientAiFailure(e: Exception): Boolean {
    if (e is RequestTimeoutException || e is QuotaExceededException) {
      return true
    }
    if (e is ServerException) {
      val message = e.message.orEmpty().lowercase()
      if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
        return false
      }
      return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
        TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
    }
    return false
  }

  private suspend fun <T> runWithFallback(
    primary: GenerativeModel,
    fallback: GenerativeModel,
    block: suspend (GenerativeModel) -> T
  ): T {
    try {
      return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
    } catch (e: TimeoutCancellationException) {
      currentCoroutineContext().ensureActive()
      Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      if (!isTransientAiFailure(e)) {
        throw e
      }
      Log.w(TAG, "Primary model hit transient error; falling back", e)
    }
    return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
  }

  fun generateStudioRecipe(sceneDescription: String) {
    val cleanPrompt = sceneDescription.trim()
    if (cleanPrompt.isEmpty()) {
      _recipeUiState.value = GeminiRecipeUiState.Error("Enter a scene mood or video style first.")
      return
    }
    viewModelScope.launch {
      _recipeUiState.value = GeminiRecipeUiState.Loading
      try {
        val jsonString = runWithFallback(
          primary = primaryRecipeModel,
          fallback = fallbackRecipeModel
        ) { model ->
          val buffer = StringBuilder()
          val fullPrompt = "Design a Vexora Studio timeline recipe for this video scene: $cleanPrompt"
          model.generateContentStream(fullPrompt).collect { chunk ->
            buffer.append(chunk.text.orEmpty())
          }
          buffer.toString()
        }
        if (jsonString.isBlank()) {
          _recipeUiState.value = GeminiRecipeUiState.Error("Gemini returned an empty recipe.")
          return@launch
        }

        val json = JSONObject(jsonString)
        val tipsArray = json.optJSONArray("editingTips")
        val tips = if (tipsArray != null) {
          (0 until tipsArray.length()).map { tipsArray.getString(it) }
        } else {
          emptyList()
        }

        val recipe = StudioRecipe(
          recipeName = json.optString("recipeName", "Custom Studio Look"),
          lutId = json.optString("lutId", "teal_orange"),
          vfxId = json.optString("vfxId", "cin_flare"),
          titleOverlay = json.optString("titleOverlay", "VEXORA STUDIO"),
          contrastAdjust = json.optDouble("contrastAdjust", 0.1).toFloat().coerceIn(-0.4f, 0.4f),
          saturationAdjust = json.optDouble("saturationAdjust", 0.1).toFloat().coerceIn(-0.5f, 0.5f),
          temperatureAdjust = json.optDouble("temperatureAdjust", 0.0).toFloat().coerceIn(-0.4f, 0.4f),
          editingTips = tips
        )
        _recipeUiState.value = GeminiRecipeUiState.Success(recipe)
      } catch (e: TimeoutCancellationException) {
        Log.e(TAG, "Recipe generation timed out after fallback attempt", e)
        _recipeUiState.value = GeminiRecipeUiState.Error("Generation timed out. Please try again.")
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e(TAG, "Failed to generate studio recipe", e)
        _recipeUiState.value = GeminiRecipeUiState.Error(
          e.localizedMessage ?: "Failed to generate recipe."
        )
      }
    }
  }

  fun sendAssistantMessage(context: Context, userMessage: String, attachedImageUri: Uri? = null) {
    val cleanPrompt = userMessage.trim()
    if (cleanPrompt.isEmpty() && attachedImageUri == null) return

    val effectivePrompt = cleanPrompt.ifBlank {
      "Analyze this frame and recommend lighting, color grading, VFX, and pacing edits."
    }

    viewModelScope.launch {
      _chatMessages.value = _chatMessages.value + AssistantChatTurn(
        isUser = true,
        text = effectivePrompt,
        hasAttachedFrame = attachedImageUri != null
      )
      _chatUiState.value = GeminiChatUiState.Loading

      try {
        val bitmap = if (attachedImageUri != null) {
          withContext(Dispatchers.IO) { decodeScaledBitmap(context, attachedImageUri) }
        } else {
          null
        }

        val userTurnContent = content("user") {
          if (bitmap != null) image(bitmap)
          text(effectivePrompt)
        }

        val replyText = runWithFallback(
          primary = primaryChatModel,
          fallback = fallbackChatModel
        ) { model ->
          val chat = model.startChat(history = modelHistory.toList())
          val accumulated = StringBuilder()
          chat.sendMessageStream(userTurnContent).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
              accumulated.append(delta)
              _chatUiState.value = GeminiChatUiState.Streaming(accumulated.toString())
            }
          }
          accumulated.toString()
        }

        if (replyText.isNotBlank()) {
          modelHistory.add(content("user") { text(effectivePrompt) })
          modelHistory.add(content("model") { text(replyText) })
          _chatMessages.value = _chatMessages.value + AssistantChatTurn(isUser = false, text = replyText)
          _chatUiState.value = GeminiChatUiState.Success(replyText)
        } else {
          _chatUiState.value = GeminiChatUiState.Error("Gemini returned an empty response.")
        }
      } catch (e: TimeoutCancellationException) {
        Log.e(TAG, "Assistant stream timed out after fallback attempt", e)
        _chatUiState.value = GeminiChatUiState.Error("Request timed out. Please try again.")
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e(TAG, "Assistant stream failed", e)
        _chatUiState.value = GeminiChatUiState.Error(
          e.localizedMessage ?: "Failed to connect to Gemini."
        )
      }
    }
  }

  fun clearChatHistory() {
    modelHistory.clear()
    _chatMessages.value = emptyList()
    _chatUiState.value = GeminiChatUiState.Idle
  }

  private fun decodeScaledBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
      val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
          val maxDim = maxOf(info.size.width, info.size.height)
          if (maxDim > 1024) {
            val scale = 1024f / maxDim
            decoder.setTargetSize(
              (info.size.width * scale).toInt().coerceAtLeast(1),
              (info.size.height * scale).toInt().coerceAtLeast(1)
            )
          }
          decoder.isMutableRequired = true
        }
      } else {
        @Suppress("DEPRECATION")
        MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
      }
      val maxDim = maxOf(raw.width, raw.height)
      if (maxDim > 1024) {
        val scale = 1024f / maxDim
        Bitmap.createScaledBitmap(
          raw,
          (raw.width * scale).toInt().coerceAtLeast(1),
          (raw.height * scale).toInt().coerceAtLeast(1),
          true
        )
      } else {
        raw
      }
    } catch (e: Exception) {
      Log.e(TAG, "Failed to decode frame bitmap", e)
      null
    }
  }
}
