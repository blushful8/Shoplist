package com.help.app.shoplist.presentation.voice

import android.Manifest

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.help.app.shoplist.presentation.vm.ShopListViewModel

class VoiceControls(val active: Boolean, val onClick: () -> Unit)

@Composable
fun rememberVoiceControls(vm: ShopListViewModel): VoiceControls {
    val context = LocalContext.current
    val busy by vm.busy.collectAsState()
    val message by vm.message.collectAsState()
    var dialog by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    val preferences = remember { context.getSharedPreferences("voice", 0) }
    var useSystem by remember { mutableStateOf(preferences.getBoolean("system", false)) }
    var startSystem by remember { mutableStateOf(false) }
    val offerSystem by vm.offerSystem.collectAsState()
    val recognizer = remember(useSystem) {
        if (useSystem) {
            runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        } else
        if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
            runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
        else null
    }
    DisposableEffect(recognizer) {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(results: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) {
                listening = false
                android.util.Log.w("ShoplistVoice", "Speech error $error, system=$useSystem")
                val reason = when (error) {
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "Сервіс не підтримує українську мову."
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Українська мовна модель недоступна."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Перевірте дозвіл на мікрофон."
                    SpeechRecognizer.ERROR_AUDIO -> "Не вдалося записати звук."
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Мовлення не розпізнано."
                    else -> "Помилка розпізнавання Android ($error)."
                }
                if (!useSystem && (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                    error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)) {
                    vm.offerSystem.value = true
                } else vm.message.value = reason
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (text.isNullOrBlank()) onError(SpeechRecognizer.ERROR_NO_MATCH)
                else {
                    if (useSystem) preferences.edit().putBoolean("system", true).apply()
                    vm.addSpokenItems(text)
                }
            }
        })
        onDispose { recognizer?.destroy() }
    }
    fun listen() {
        if (recognizer == null) {
            if (!useSystem) vm.offerSystem.value = true
            else vm.message.value = "Системне розпізнавання мовлення недоступне."
            return
        }
        listening = true
        recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "uk-UA")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !useSystem)
        })
    }
    LaunchedEffect(useSystem) {
        if (startSystem) {
            startSystem = false
            listen()
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) listen() else vm.message.value = "Дозвольте доступ до мікрофона для диктування."
    }
    val controls = VoiceControls(busy || listening) {
        when {
            busy -> vm.cancelLogin()
            listening -> recognizer?.stopListening()
            offerSystem -> Unit
            !vm.isSignedIn -> dialog = true
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> listen()
            else -> permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    if (dialog) {
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("ChatGPT") },
            text = { Text("Shoplist використовує ваш тариф ChatGPT для додавання продуктів.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = false
                    vm.login()
                }) { Text("Увійти через ChatGPT") }
            }
        )
    }
    LaunchedEffect(message) {
        if (message != null) {
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
            vm.message.value = null
        }
    }
    LaunchedEffect(useSystem, vm.startSystem.collectAsState().value) {
        if (vm.startSystem.value && !useSystem) {
            vm.startSystem.value = false
            preferences.edit().putBoolean("system", true).apply()
            startSystem = true
            useSystem = true
        }
    }
    return controls
}
