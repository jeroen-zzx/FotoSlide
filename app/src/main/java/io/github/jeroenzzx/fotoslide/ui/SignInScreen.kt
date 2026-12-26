package io.github.jeroenzzx.fotoslide.ui

import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.Message
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.SignIn
import io.github.jeroenzzx.fotoslide.data.Source

@Composable
fun SignInScreen(model: MainViewModel, signIn: SignIn) {
    val context = LocalContext.current
    var address by rememberSaveable { mutableStateOf("") }
    // Survives folding the phone, so the page doesn't open a second time.
    var opened by rememberSaveable { mutableStateOf("") }

    fun open(url: String) {
        if (!openPage(context, url)) model.show(Message(R.string.error_no_browser))
    }
    LaunchedEffect(signIn) {
        if (signIn is SignIn.Waiting && opened != signIn.url) {
            opened = signIn.url
            open(signIn.url)
        }
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.sign_in_title), style = MaterialTheme.typography.headlineMedium)
            when (signIn) {
                SignIn.Idle -> {
                    Text(stringResource(R.string.sign_in_intro))
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text(stringResource(R.string.server_address)) },
                        placeholder = { Text("cloud.example.com") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { model.startSignIn(address) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button({ model.startSignIn(address) }, Modifier.fillMaxWidth(), enabled = address.isNotBlank()) {
                        Text(stringResource(R.string.sign_in))
                    }
                    TextButton({ model.chooseSource(Source.PHONE) }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.use_phone_only))
                    }
                }
                SignIn.Busy -> CircularProgressIndicator()
                is SignIn.Waiting -> {
                    Text(stringResource(R.string.sign_in_waiting))
                    Button({ open(signIn.url) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.open_again)) }
                    TextButton(model::cancelSignIn, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
    }
}

private fun openPage(context: Context, url: String): Boolean {
    val uri = url.toUri()
    return runCatching { CustomTabsIntent.Builder().build().launchUrl(context, uri) }
        .recoverCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        .isSuccess
}
