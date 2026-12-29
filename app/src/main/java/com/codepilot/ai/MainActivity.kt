package com.codepilot.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.codepilot.ai.ui.CodePilotApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CodePilotApplication).container
        setContent {
            // CodePilotApp installs the Deep Cosmic theme and a Material3
            // Scaffold as the root surface (dark window background also set
            // in res/values/themes.xml to avoid a light flash at launch).
            CodePilotApp(container = container)
        }
    }
}
