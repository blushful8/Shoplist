package com.help.app.shoplist.presentation.dialog

import com.help.app.shoplist.domain.model.ChatModel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.help.app.shoplist.presentation.vm.ShopListViewModel
import kotlinx.coroutines.CancellationException

@Composable
fun ModelSettings(vm: ShopListViewModel, onDismiss: () -> Unit) {
    var models by remember { mutableStateOf<List<ChatModel>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(vm.selectedModel) }
    LaunchedEffect(Unit) {
        if (!vm.isSignedIn) {
            error = "Увійдіть через кнопку мікрофона, щоб переглянути доступні моделі."
        } else {
            try {
                models = vm.models()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "Не вдалося отримати моделі. Перевірте з’єднання та спробуйте ще раз."
            }
        }
    }
    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text("Модель ChatGPT") },
        text = {
            val available = models
            when {
                error != null -> Text(error.orEmpty())
                available == null -> CircularProgressIndicator()
                else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    item {
                        Text("Останній завершений запит", style = MaterialTheme.typography.titleSmall)
                        Text(
                            vm.lastRequest ?: "Дані будуть доступні після наступної голосової команди.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                        HorizontalDivider()
                    }
                    items(available, key = { it.slug }) { model ->
                        val choose = {
                            vm.selectModel(model.slug)
                            selected = model.slug
                        }
                        Row(
                            Modifier.fillMaxWidth().clickable(onClick = choose).padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = model.slug == (selected ?: available.first().slug), onClick = null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(model.name)
                                if (model.name != model.slug) Text(model.slug, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss() }) { Text("Готово") } }
    )
}
