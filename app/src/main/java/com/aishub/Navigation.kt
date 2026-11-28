package com.aishub

import androidx.compose.runtime.Composable
import com.aishub.ui.chat.ChatScreen
import com.aishub.ui.chat.ChatViewModel

@Composable
fun MainNavigation(viewModel: ChatViewModel? = null) {
    if (viewModel != null) {
        ChatScreen(viewModel = viewModel)
    } else {
        ChatScreen()
    }
}
