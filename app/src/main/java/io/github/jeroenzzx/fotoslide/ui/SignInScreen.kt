package io.github.jeroenzzx.fotoslide.ui

import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.jeroenzzx.fotoslide.MainViewModel
import io.github.jeroenzzx.fotoslide.Message
import io.github.jeroenzzx.fotoslide.R
import io.github.jeroenzzx.fotoslide.SignIn
import io.github.jeroenzzx.fotoslide.data.Source
import io.github.jeroenzzx.fotoslide.net.Detour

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

    Box(Modifier.fillMaxSize().navigationBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp).glass().padding(20.dp),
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
                        singleLine = true, colors = fieldColours(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { model.startSignIn(address) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PrimaryButton(stringResource(R.string.sign_in), { model.startSignIn(address) }, Modifier.fillMaxWidth(), enabled = address.isNotBlank())
                    QuietButton(stringResource(R.string.use_phone_only), { model.chooseSource(Source.PHONE) }, Modifier.fillMaxWidth())
                }
                is SignIn.Doubt -> DoubtNotice(signIn.detour, model::answerDoubt)
                SignIn.Busy -> CircularProgressIndicator()
                is SignIn.Waiting -> {
                    Text(stringResource(R.string.sign_in_waiting))
                    PrimaryButton(stringResource(R.string.open_again), { open(signIn.url) }, Modifier.fillMaxWidth())
                    QuietButton(stringResource(R.string.cancel), model::cancelSignIn, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Going on takes two deliberate taps, and stopping is the button that stands out. */
@Composable
private fun DoubtNotice(detour: Detour, onAnswer: (Boolean) -> Unit) {
    var understood by remember(detour) { mutableStateOf(false) }
    Text(stringResource(R.string.doubt_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.error)
    if (detour.found != detour.typed) Text(stringResource(R.string.doubt_host, detour.typed, detour.found))
    if (detour.plain) Text(stringResource(R.string.doubt_plain, detour.found))
    Text(stringResource(R.string.doubt_advice))
    PrimaryButton(stringResource(R.string.doubt_stop), { onAnswer(false) }, Modifier.fillMaxWidth())
    Row(
        Modifier.fillMaxWidth().focusLine(INSIDE).toggleable(understood, role = Role.Checkbox) { understood = it }.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(understood, null)
        Text(stringResource(R.string.doubt_understood, detour.found))
    }
    QuietButton(stringResource(R.string.doubt_go_on), { onAnswer(true) }, Modifier.fillMaxWidth(), enabled = understood)
}

private fun openPage(context: Context, url: String): Boolean {
    val uri = url.toUri()
    return runCatching { CustomTabsIntent.Builder().build().launchUrl(context, uri) }
        .recoverCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        .isSuccess
}
