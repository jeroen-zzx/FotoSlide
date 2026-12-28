package io.github.jeroenzzx.fotoslide.ui

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.Message
import io.github.jeroenzzx.fotoslide.R

/** Fingerprint or face, or else the phone's own PIN, pattern or password. */
private const val WAYS_IN = Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL

/** False when the phone itself has no screen lock, so there is nothing to ask for. */
private fun canAsk(context: Context): Boolean =
    context.getSystemService(BiometricManager::class.java).canAuthenticate(WAYS_IN) !in
        listOf(BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED, BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)

private fun ask(context: Context, onSuccess: () -> Unit) = BiometricPrompt.Builder(context)
    .setTitle(context.getString(R.string.unlock_title))
    .setAllowedAuthenticators(WAYS_IN)
    .build()
    .authenticate(
        CancellationSignal(), context.mainExecutor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        },
    )

@Composable
fun LockScreen(model: MainViewModel) {
    val context = LocalActivity.current ?: LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Whoever removed the phone's screen lock knew it; staying locked would shut the owner out.
    fun unlock() = if (canAsk(context)) ask(context, model::unlocked) else model.unlocked()
    LaunchedEffect(Unit) { lifecycle.withResumed { unlock() } }
    Surface {
        Notice(stringResource(R.string.locked)) { Button(::unlock) { Text(stringResource(R.string.unlock)) } }
    }
}

/** Switching the lock on or off takes unlocking as well. */
@Composable
fun LockRow(model: MainViewModel, lock: Boolean) {
    val context = LocalActivity.current ?: LocalContext.current
    SwitchRow(R.string.setting_lock, lock) { value ->
        if (canAsk(context)) ask(context) { model.setLock(value) }
        else if (value) model.show(Message(R.string.lock_unavailable))
        else model.setLock(false)
    }
}

/** A locked app shouldn't show its photos in the list of recent apps. */
@Composable
fun HideFromRecents(hide: Boolean) {
    val activity: Activity = LocalActivity.current ?: return
    LaunchedEffect(activity, hide) {
        if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!hide)
        else if (hide) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
