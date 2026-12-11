package com.sergiogjoo.iapro.viewmodel

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sergiogjoo.iapro.data.AppDatabase
import com.sergiogjoo.iapro.data.ChatEntity
import com.sergiogjoo.iapro.data.MessageEntity
import com.sergiogjoo.iapro.data.SecureApiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val MAX_MESSAGE_LENGTH = 10_000
private const val TEXT_MODEL = "gemini-2.0-flash"
private const val IMAGE_MODEL = "gemini-2.5-flash-image"

data class Message(
    val text: String,
    val isUser: Boolean,
    val imageBase64: String? = null,
    val id: Long = System.nanoTime()
)

enum class ChatMode(val label: String) {
    PRO("Pro"), ANALISIS("Análisis"), RESUMEN("Resumen"), CREATIVO("Creativo"),
    CODIGO("Código"), APP_WEB("App Web"), APP_ANDROID("App Android"),
    CORREGIR("Corregir errores"), LOGO("Logo / Imagen")
}

val Context.dataStore by preferencesDataStore(name = "settings")

class ChatViewModel : ViewModel() {
    val messages = mutableStateListOf<Message>()
    val currentMode = mutableStateOf(ChatMode.PRO)
    val isLoading = mutableStateOf(false)
    val isInitialized = mutableStateOf(false)
    val inputText = mutableStateOf("")
    val apiKey = mutableStateOf("")
    val showSettings = mutableStateOf(false)
    val darkTheme = mutableStateOf(true)
    val currentChatId = mutableStateOf(0L)
    val statusMessage = mutableStateOf("")

    private lateinit var database: AppDatabase
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    init {
        messages.add(Message("Bienvenido a IA Pro Premium. Configura tu API Key en Ajustes para comenzar.", false))
    }

    fun initDatabase(context: Context) {
        if (isInitialized.value) return
        database = AppDatabase.getDatabase(context)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    darkTheme.value = context.dataStore.data
                        .map { it[booleanPreferencesKey("dark_theme")] ?: true }.first()
                    val chats = database.chatDao().getAllChats().first()
                    if (chats.isEmpty()) {
                        currentChatId.value = database.chatDao().insertChat(ChatEntity(title = "Nuevo chat"))
                    } else {
                        currentChatId.value = chats.first().id
                        loadMessages(chats.first().id)
                    }
                }
                isInitialized.value = true
            }.onFailure {
                statusMessage.value = "No se pudo cargar el historial."
            }
        }
    }

    private suspend fun loadMessages(chatId: Long) {
        val stored = database.chatDao().getMessages(chatId).first()
        messages.clear()
        if (stored.isEmpty()) {
            messages.add(Message("Nuevo chat iniciado. ¿En qué puedo ayudarte?", false))
        } else {
            stored.forEach { messages.add(Message(it.text, it.isUser, it.imageBase64, it.id)) }
        }
    }

    fun loadApiKey(context: Context) {
        viewModelScope.launch {
            val stored = context.dataStore.data
                .map { it[stringPreferencesKey("gemini_api_key")] ?: "" }.first()
            val decrypted = SecureApiKeyStore.decrypt(stored).ifBlank {
                stored.takeIf { it.isNotBlank() && !it.contains(":") }.orEmpty()
            }
            apiKey.value = decrypted
            if (decrypted.isNotBlank() && !stored.contains(":")) {
                context.dataStore.edit { it[stringPreferencesKey("gemini_api_key")] = SecureApiKeyStore.encrypt(decrypted) }
            }
        }
    }

    fun saveApiKey(context: Context, key: String) {
        val cleanKey = key.trim()
        viewModelScope.launch {
            context.dataStore.edit { it[stringPreferencesKey("gemini_api_key")] = SecureApiKeyStore.encrypt(cleanKey) }
            apiKey.value = cleanKey
            showSettings.value = false
            statusMessage.value = if (cleanKey.isBlank()) "API Key eliminada" else "API Key guardada"
        }
    }

    fun toggleTheme(context: Context) {
        val newValue = !darkTheme.value
        darkTheme.value = newValue
        viewModelScope.launch {
            context.dataStore.edit { it[booleanPreferencesKey("dark_theme")] = newValue }
        }
    }

    fun sendMessage(context: Context) {
        val text = inputText.value.trim()
        if (text.isEmpty() || text.length > MAX_MESSAGE_LENGTH || isLoading.value || !isInitialized.value) return
        if (apiKey.value.isBlank()) {
            showSettings.value = true
            statusMessage.value = "Configura tu API Key de Gemini antes de enviar un mensaje."
            return
        }
        val chatId = currentChatId.value
        messages.add(Message(text, true))
        inputText.value = ""
        isLoading.value = true
        statusMessage.value = ""

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    database.chatDao().insertMessage(MessageEntity(chatId = chatId, text = text, isUser = true))
                    if (currentMode.value == ChatMode.LOGO) {
                        generateImage(text)
                    } else {
                        callGeminiText(text, currentMode.value)
                    }
                }.getOrElse { ResultText("No se pudo procesar la solicitud. Revisa tu conexión e inténtalo de nuevo.") }
            }
            messages.add(Message(result.text, false, result.imageBase64))
            withContext(Dispatchers.IO) {
                database.chatDao().insertMessage(
                    MessageEntity(chatId = chatId, text = result.text, isUser = false, imageBase64 = result.imageBase64)
                )
            }
            isLoading.value = false
        }
    }

    fun newChat() {
        if (!isInitialized.value || isLoading.value) return
        viewModelScope.launch {
            val id = withContext(Dispatchers.IO) { database.chatDao().insertChat(ChatEntity(title = "Nuevo chat")) }
            currentChatId.value = id
            messages.clear()
            messages.add(Message("Nuevo chat iniciado. ¿En qué puedo ayudarte?", false))
        }
    }

    fun clearCurrentChat() {
        if (!isInitialized.value || isLoading.value) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { database.chatDao().clearMessages(currentChatId.value) }
            messages.clear()
            messages.add(Message("Conversación limpiada. ¿Qué hacemos ahora?", false))
            statusMessage.value = "Conversación limpiada"
        }
    }

    private fun generateImage(prompt: String): ResultText {
        return try {
            val body = buildJsonObject {
                putJsonArray("contents") {
                    add(buildJsonObject {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", "Generate a high quality logo or image: $prompt. Clean, professional, modern design.") })
                        }
                    })
                }
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") { add(JsonPrimitive("IMAGE")) }
                    putJsonObject("imageConfig") { put("aspectRatio", "1:1") }
                }
            }.toString()
            val response = executeGemini(IMAGE_MODEL, body)
            val data = json.decodeFromString<GeminiImageResponse>(response)
                .candidates?.firstOrNull()?.content?.parts?.firstOrNull { it.inlineData != null }
                ?.inlineData?.data
            if (data != null) ResultText("Imagen generada:", data) else ResultText("No se pudo generar la imagen.")
        } catch (error: GeminiApiException) {
            ResultText(geminiErrorMessage(error.statusCode))
        } catch (_: IOException) {
            ResultText("No hay conexión a internet. Comprueba tu red y vuelve a intentarlo.")
        } catch (_: Exception) {
            ResultText("No se pudo generar la imagen. Vuelve a intentarlo.")
        }
    }

    private fun callGeminiText(userText: String, mode: ChatMode): ResultText {
        return try {
            val systemPrompt = when (mode) {
                ChatMode.APP_WEB -> "Genera una aplicación web completa en un solo archivo HTML, moderna y funcional."
                ChatMode.APP_ANDROID -> "Genera código Android completo con Kotlin y Jetpack Compose, claro y funcional."
                ChatMode.CORREGIR -> "Analiza el error, explica la causa y entrega el código corregido."
                ChatMode.CODIGO -> "Proporciona código limpio, seguro y comentado."
                ChatMode.RESUMEN -> "Resume con precisión y estructura la información importante."
                ChatMode.ANALISIS -> "Analiza el problema paso a paso y ofrece recomendaciones prácticas."
                ChatMode.CREATIVO -> "Responde con ideas originales, útiles y bien organizadas."
                else -> "Responde de forma profesional, precisa y útil."
            }
            val body = buildJsonObject {
                putJsonArray("contents") {
                    add(buildJsonObject {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", "$systemPrompt\n\n$userText") })
                        }
                    })
                }
                putJsonObject("generationConfig") {
                    put("temperature", 0.6)
                    put("maxOutputTokens", 8192)
                }
            }.toString()
            val text = json.decodeFromString<GeminiResponse>(executeGemini(TEXT_MODEL, body))
                .candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
            ResultText(text?.takeIf { it.isNotBlank() } ?: "La IA no devolvió contenido.")
        } catch (error: GeminiApiException) {
            ResultText(geminiErrorMessage(error.statusCode))
        } catch (_: IOException) {
            ResultText("No hay conexión a internet. Comprueba tu red y vuelve a intentarlo.")
        } catch (_: Exception) {
            ResultText("Gemini devolvió una respuesta que la app no pudo interpretar.")
        }
    }

    private fun geminiErrorMessage(statusCode: Int): String = when (statusCode) {
        400 -> "Gemini rechazó la solicitud. Comprueba el modelo o el contenido del mensaje."
        401, 403 -> "La API Key no es válida o no tiene permisos. Revisa tu clave en Ajustes."
        404 -> "El modelo de Gemini no está disponible para esta API Key."
        429 -> "Se alcanzó el límite de Gemini. Espera unos segundos y vuelve a intentarlo."
        in 500..599 -> "Gemini está temporalmente fuera de servicio. Inténtalo más tarde."
        else -> "Gemini devolvió un error ($statusCode). Revisa tu API Key e inténtalo de nuevo."
    }

    private fun executeGemini(model: String, requestBody: String): String {
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=${apiKey.value}")
            .post(requestBody.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw GeminiApiException(response.code)
            return body
        }
    }

    fun setMode(mode: ChatMode) { currentMode.value = mode }
}

private class GeminiApiException(val statusCode: Int) : IOException("Gemini HTTP $statusCode")

data class ResultText(val text: String, val imageBase64: String? = null)

@Serializable data class GeminiResponse(val candidates: List<Candidate>? = null)
@Serializable data class GeminiImageResponse(val candidates: List<ImageCandidate>? = null)
@Serializable data class Candidate(val content: Content? = null)
@Serializable data class ImageCandidate(val content: ImageContent? = null)
@Serializable data class Content(val parts: List<Part>? = null)
@Serializable data class ImageContent(val parts: List<ImagePart>? = null)
@Serializable data class Part(val text: String? = null)
@Serializable data class ImagePart(val text: String? = null, val inlineData: InlineData? = null)
@Serializable data class InlineData(val mimeType: String? = null, val data: String? = null)
