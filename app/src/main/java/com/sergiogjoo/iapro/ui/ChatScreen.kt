package com.sergiogjoo.iapro.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sergiogjoo.iapro.ui.theme.Muted
import com.sergiogjoo.iapro.viewmodel.ChatMode
import com.sergiogjoo.iapro.viewmodel.ChatViewModel
import com.sergiogjoo.iapro.viewmodel.Message

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(viewModel: ChatViewModel = viewModel()) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showClearDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.initDatabase(context)
        viewModel.loadApiKey(context)
    }
    LaunchedEffect(viewModel.messages.size) {
        if (viewModel.messages.isNotEmpty()) listState.animateScrollToItem(viewModel.messages.lastIndex)
    }
    LaunchedEffect(viewModel.statusMessage.value) {
        viewModel.statusMessage.value.takeIf { it.isNotBlank() }?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.statusMessage.value = ""
        }
    }

    if (viewModel.showSettings.value) SettingsDialog(viewModel, context)
    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Limpiar conversación") },
            text = { Text("Se borrarán los mensajes de este chat. Esta acción no se puede deshacer.") },
            confirmButton = {
                Button(onClick = { viewModel.clearCurrentChat(); showClearDialog = false }) { Text("Limpiar") }
            },
            dismissButton = { TextButton(onClick = { showClearDialog = false }) { Text("Cancelar") } }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("IA Pro", fontWeight = FontWeight.Bold)
                        Text(if (viewModel.isInitialized.value) "Asistente premium" else "Cargando historial...", fontSize = 12.sp, color = Muted)
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::newChat, enabled = viewModel.isInitialized.value && !viewModel.isLoading.value) {
                        Icon(Icons.Default.Add, "Nuevo chat")
                    }
                    IconButton(onClick = { showClearDialog = true }, enabled = viewModel.isInitialized.value && !viewModel.isLoading.value) {
                        Icon(Icons.Default.DeleteSweep, "Limpiar chat")
                    }
                    IconButton(onClick = { viewModel.showSettings.value = true }) {
                        Icon(Icons.Default.Settings, "Ajustes")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.background)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(viewModel.messages, key = { it.id }) { message ->
                    MessageBubble(message) { text ->
                        clipboard.setText(AnnotatedString(text))
                        viewModel.statusMessage.value = "Respuesta copiada"
                    }
                }
                if (viewModel.isLoading.value) item { TypingIndicator() }
            }

            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                items(ChatMode.entries.toList()) { mode ->
                    FilterChip(
                        selected = viewModel.currentMode.value == mode,
                        onClick = { viewModel.setMode(mode) },
                        label = { Text(mode.label, fontSize = 11.sp) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = viewModel.inputText.value,
                    onValueChange = { if (it.length <= 10_000) viewModel.inputText.value = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Escribe tu mensaje...") },
                    supportingText = { Text("Modo: ${viewModel.currentMode.value.label}") },
                    shape = RoundedCornerShape(20.dp),
                    maxLines = 5,
                    enabled = viewModel.isInitialized.value && !viewModel.isLoading.value,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { viewModel.sendMessage(context) })
                )
                FloatingActionButton(
                    onClick = { viewModel.sendMessage(context) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp)
                ) {
                    if (viewModel.isLoading.value) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    else Icon(Icons.AutoMirrored.Filled.Send, "Enviar")
                }
            }
        }
    }
}

@Composable
private fun SettingsDialog(viewModel: ChatViewModel, context: Context) {
    var visible by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { viewModel.showSettings.value = false },
        title = { Text("Ajustes de IA Pro") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Configura Gemini para activar las respuestas y generación de imágenes.", fontSize = 13.sp, color = Muted)
                OutlinedTextField(
                    value = viewModel.apiKey.value,
                    onValueChange = { viewModel.apiKey.value = it },
                    label = { Text("API Key de Gemini") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Mostrar API Key")
                        }
                    }
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Tema oscuro", fontWeight = FontWeight.Medium)
                        Text("Cambia el aspecto de la aplicación", fontSize = 12.sp, color = Muted)
                    }
                    Switch(checked = viewModel.darkTheme.value, onCheckedChange = { viewModel.toggleTheme(context) })
                }
            }
        },
        confirmButton = {
            Button(onClick = { viewModel.saveApiKey(context, viewModel.apiKey.value) }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = { viewModel.showSettings.value = false }) { Text("Cerrar") } }
    )
}

@Composable
private fun MessageBubble(message: Message, onCopy: (String) -> Unit) {
    val isUser = message.isUser
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.widthIn(max = 340.dp)
        ) {
            Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 8.dp, bottom = 8.dp)) {
                if (message.text.isNotBlank()) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            text = message.text,
                            modifier = Modifier.weight(1f),
                            color = if (isUser) Color.White else MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp,
                            fontFamily = if (message.text.length > 300) FontFamily.Monospace else FontFamily.Default
                        )
                        if (!isUser) IconButton(onClick = { onCopy(message.text) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.ContentCopy, "Copiar respuesta", modifier = Modifier.size(16.dp))
                        }
                    }
                }
                message.imageBase64?.let { base64 ->
                    runCatching {
                        val bytes = Base64.decode(base64, Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { bitmap ->
                            Spacer(Modifier.height(8.dp))
                            Image(bitmap.asImageBitmap(), "Imagen generada", Modifier.fillMaxWidth().height(220.dp), contentScale = ContentScale.Fit)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TypingIndicator() {
    Row(
        Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        Text("IA Pro está pensando...", fontSize = 12.sp, color = Muted)
    }
}
