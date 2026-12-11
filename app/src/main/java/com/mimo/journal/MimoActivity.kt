package com.mimo.journal

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.mimo.journal.ui.MimoTheme
import com.mimo.journal.navigation.MimoNavHost
import com.mimo.journal.widget.FloatingDollService
import com.mimo.journal.widget.WIDGET_SOURCE
import com.mimo.journal.widget.WIDGET_CONTINUE
import com.mimo.journal.widget.WIDGET_ENTRY

class MimoActivity : FragmentActivity() {
    private val model by viewModels<MimoViewModel>()
    private val unlocked = mutableStateOf(false)
    private var authenticating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState == null) handleEntry(intent)
        setContent {
            MimoTheme {
                MimoNavHost(model, unlocked.value, authenticate = ::authenticate)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleEntry(intent)
    }

    override fun onStart() {
        super.onStart()
        FloatingDollService.appVisible.value = true
    }

    override fun onStop() {
        FloatingDollService.appVisible.value = false
        super.onStop()
        if (!authenticating && model.settings.value?.lock == true) unlocked.value = false
    }

    private fun handleEntry(intent: Intent?) {
        when (intent?.action) {
            WIDGET_SOURCE -> model.widgetGreeting.value += 1
            WIDGET_CONTINUE -> model.widgetEntry.value = intent.getStringExtra(WIDGET_ENTRY)
        }
    }

    @Suppress("DEPRECATION")
    private fun authenticate(onSuccess: () -> Unit) {
        if (authenticating) return
        val keyguard = getSystemService(android.app.KeyguardManager::class.java)
        if (!keyguard.isDeviceSecure) {
            model.notice.value = "请先在系统设置中启用设备锁。"
            return
        }
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (Build.VERSION.SDK_INT < 30) {
            val confirm = keyguard.createConfirmDeviceCredentialIntent("解锁 MIMO", "验证设备锁以继续") ?: return
            authenticating = true
            credentialSuccess = onSuccess
            startActivityForResult(confirm, 71)
            return
        }
        authenticating = true
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                authenticating = false
                unlocked.value = true
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                authenticating = false
            }
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("解锁 MIMO")
            .setAllowedAuthenticators(authenticators).build())
    }

    private var credentialSuccess: (() -> Unit)? = null

    @Deprecated("Device credential confirmation for Android 8–10")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 71) return
        authenticating = false
        if (resultCode == RESULT_OK) {
            unlocked.value = true
            credentialSuccess?.invoke()
        }
        credentialSuccess = null
    }
}
