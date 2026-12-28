package io.github.jeroenzzx.fotoslide

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import io.github.jeroenzzx.fotoslide.ui.FotoSlideUi

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        setContent { FotoSlideUi(model) }
    }

    override fun onStart() {
        super.onStart()
        model.appShown()
    }

    override fun onStop() {
        super.onStop()
        // Folding the phone also stops the screen for a moment.
        if (!isChangingConfigurations) model.appHidden()
    }
}
