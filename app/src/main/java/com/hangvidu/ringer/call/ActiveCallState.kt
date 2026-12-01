package com.hangvidu.ringer.call

import com.hangvidu.ringer.model.CallPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object ActiveCallState {
    private val _activeCall = MutableStateFlow<CallPayload?>(null)
    val activeCall: StateFlow<CallPayload?> = _activeCall.asStateFlow()

    fun setRinging(payload: CallPayload) {
        _activeCall.value = payload
    }

    fun clear() {
        _activeCall.value = null
    }
}
