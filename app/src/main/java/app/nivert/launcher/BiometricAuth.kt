package app.nivert.launcher

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.widget.Toast
import androidx.core.content.ContextCompat

object BiometricAuth {
    fun canAuthenticate(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km?.isDeviceSecure == true) return true
        return try {
            val bm = context.getSystemService(Context.BIOMETRIC_SERVICE) as? BiometricManager
                ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val res = bm.canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                res == BiometricManager.BIOMETRIC_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
            }
        } catch (_: Exception) {
            false
        }
    }

    fun authenticate(
        context: Context,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onFailure: (() -> Unit)? = null
    ) {
        if (!canAuthenticate(context)) {
            LiquidToast.show(
                context,
                "Ustaw odcisk palca, twarz lub PIN w ustawieniach Androida, aby używać blokady",
                Toast.LENGTH_LONG
            )
            onFailure?.invoke()
            return
        }

        try {
            val builder = BiometricPrompt.Builder(context)
                .setTitle(title)
                .setSubtitle(subtitle)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
            } else {
                @Suppress("DEPRECATION")
                builder.setDeviceCredentialAllowed(true)
            }

            val prompt = builder.build()
            val cancellationSignal = CancellationSignal()
            val executor = ContextCompat.getMainExecutor(context)

            prompt.authenticate(
                cancellationSignal,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        val isCancel = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                            errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                        if (!isCancel && !errString.isNullOrBlank()) {
                            LiquidToast.show(context, errString.toString(), Toast.LENGTH_SHORT)
                        }
                        onFailure?.invoke()
                    }
                }
            )
        } catch (_: Exception) {
            LiquidToast.show(context, "Nie można uruchomić weryfikacji biometrycznej", Toast.LENGTH_SHORT)
            onFailure?.invoke()
        }
    }
}
