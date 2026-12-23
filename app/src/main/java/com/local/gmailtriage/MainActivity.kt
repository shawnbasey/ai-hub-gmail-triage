package com.local.gmailtriage

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Color
import com.local.gmailtriage.data.TriageStore
import com.local.gmailtriage.gmail.GmailApiClient
import com.local.gmailtriage.gmail.GmailPlayAuthManager
import com.local.gmailtriage.ui.TriageScreen

private val LightColors = lightColorScheme(
    primary = Color(0xFF1A6856),
    onPrimary = Color.White,
    background = Color(0xFFF4F7F3),
    surface = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7BD6BE),
    onPrimary = Color(0xFF0E211C),
    background = Color(0xFF121715),
    surface = Color(0xFF19201D)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val store = TriageStore.getInstance(applicationContext)
        val gmailApi = GmailApiClient()
        val authManager = GmailPlayAuthManager(this)

        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors) {
                TriageScreen(
                    store = store,
                    gmailApi = gmailApi,
                    authManager = authManager
                )
            }
        }
    }
}
