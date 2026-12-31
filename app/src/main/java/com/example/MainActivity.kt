package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.configureAppCheck
import com.example.ui.UniversAppScreen
import com.example.ui.UniversViewModel
import com.example.ui.theme.UniversAiTheme

class MainActivity : ComponentActivity() {
    private val viewModel: UniversViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or Firebase operations.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            val themePreference by viewModel.themePreference.collectAsStateWithLifecycle()
            UniversAiTheme(themePreference = themePreference) {
                UniversAppScreen(viewModel = viewModel)
            }
        }
    }
}
