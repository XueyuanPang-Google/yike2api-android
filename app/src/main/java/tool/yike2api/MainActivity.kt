package tool.yike2api

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

class MainActivity : FragmentActivity() {
    private var pendingUnlock: (() -> Unit)? = null
    private var prompt: BiometricPrompt? = null

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    pendingUnlock?.invoke()
                }
            }
        )
        setContent {
            val app = App.instance
            val systemDark = isSystemInDarkTheme()
            val dark = when (app.settings.darkMode) {
                1 -> false
                2 -> true
                else -> systemDark
            }
            YikeTheme(dark) {
                YikeApp(app) { onSuccess -> deviceUnlock(onSuccess) }
            }
        }
    }

    private fun deviceUnlock(onSuccess: () -> Unit) {
        pendingUnlock = onSuccess
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("解锁 yike2api")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        try {
            prompt?.authenticate(info)
        } catch (_: Exception) {
        }
    }
}

@Composable
fun YikeTheme(dark: Boolean, content: @Composable () -> Unit) {
    val colors = if (dark) {
        darkColorScheme(
            primary = Color(0xFF4CC2FF),
            background = Color(0xFF0B0F14),
            surface = Color(0xFF121820),
            surfaceVariant = Color(0xFF1A2330)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF0A84FF),
            background = Color(0xFFF7F9FC),
            surface = Color(0xFFFFFFFF),
            surfaceVariant = Color(0xFFEFF3F8)
        )
    }
    MaterialTheme(colorScheme = colors, content = content)
}
