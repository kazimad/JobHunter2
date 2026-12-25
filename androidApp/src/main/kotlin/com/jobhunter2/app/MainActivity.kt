package com.jobhunter2.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jobhunter2.app.navigation.AppNavigation
import com.jobhunter2.app.theme.JobHunterTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            JobHunterTheme { AppNavigation(application as JobHunterApp) }
        }
    }
}
