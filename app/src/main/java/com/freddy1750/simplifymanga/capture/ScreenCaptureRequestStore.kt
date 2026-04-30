package com.freddy1750.simplifymanga.capture

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object ScreenCaptureRequestStore {
    var request by mutableStateOf<ScreenCaptureRequest?>(null)
}
