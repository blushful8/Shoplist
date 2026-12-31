package com.help.app.shoplist.presentation.voice

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.help.app.shoplist.presentation.vm.ShopListViewModel

@Composable
fun VoiceConsent(vm: ShopListViewModel) {
    val visible by vm.offerSystem.collectAsState()
    if (!visible) return
    androidx.compose.material3.Surface(
        modifier = androidx.compose.ui.Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        color = com.help.app.shoplist.core.ui.theme.SurfaceLightColor,
        contentColor = com.help.app.shoplist.core.ui.theme.OnBackgroundLight,
        shadowElevation = 6.dp
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Розпізнавання української", style = MaterialTheme.typography.titleMedium)
            Text("Системний сервіс Android може надсилати аудіо на сервер. Дозволити його для диктування?",
                modifier = Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { vm.offerSystem.value = false }) { Text("Скасувати") }
                Button(
                    onClick = {
                        vm.offerSystem.value = false
                        vm.startSystem.value = true
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = com.help.app.shoplist.core.ui.theme.AddShopButtonColor,
                        contentColor = androidx.compose.ui.graphics.Color.White
                    )
                ) { Text("Дозволити") }
            }
        }
    }
}