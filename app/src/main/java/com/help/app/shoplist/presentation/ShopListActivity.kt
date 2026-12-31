package com.help.app.shoplist.presentation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.help.app.shoplist.presentation.dialog.ModelSettings
import com.help.app.shoplist.presentation.voice.VoiceConsent
import com.help.app.shoplist.presentation.voice.rememberVoiceControls
import com.help.app.shoplist.presentation.vm.ShopListViewModel
import com.help.app.shoplist.presentation.screen.ShopScreen
import com.help.app.shoplist.core.ui.theme.ShoplistTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class ShopListActivity : ComponentActivity() {
    private val shopListViewModel: ShopListViewModel by viewModels()

    override fun onResume() {
        super.onResume()
        shopListViewModel.setForeground(true)
    }

    override fun onPause() {
        shopListViewModel.setForeground(false)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ShoplistTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize()
                ) { innerPadding ->
                    val voice = rememberVoiceControls(shopListViewModel)
                    var settingsOpen by rememberSaveable { mutableStateOf(false) }
                    if (settingsOpen) {
                        ModelSettings(shopListViewModel) { settingsOpen = false }
                    }
                    ShopScreen(
                        modifier = Modifier
                            .padding(innerPadding),
                        voiceConsent = { VoiceConsent(shopListViewModel) },
                        voiceActive = voice.active,
                        onVoiceClick = voice.onClick,
                        onSettingsClick = {
                            if (!shopListViewModel.busy.value) settingsOpen = true
                        },
                        shopItemInfos = shopListViewModel.itemsNeedToShop.collectAsState().value,
                        historyItems = shopListViewModel.historyItems.collectAsState().value,
                        onAddNewProduct = {
                            shopListViewModel.addItem()
                        },
                        onDeleteBoughtProducts = { boughtShopItems ->
                            boughtShopItems.forEach { shopItemInfo ->
                                shopListViewModel.deleteItem(shopItemInfo)
                            }
                        },
                        onUpdateProductInfo = { shopItemInfo ->
                            shopListViewModel.updateItem(shopItemInfo)
                        }, onInputProductDetails = { details ->
                            shopListViewModel.inputProductDetails(details)
                        },
                        onInputCategoryDetails = { details ->
                            shopListViewModel.inputCategoryDetails(details)
                        }
                    )
                }
            }
        }
    }
}


@Preview(
    showBackground = true
)
@Composable
private fun Preview() {
    ShoplistTheme {
        ShopScreen()
    }
}