package com.hospitality.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hospitality.staff.data.Backend
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

sealed interface AuthState {
    data object Loading : AuthState
    data object SignedOut : AuthState
    data class SignedIn(val userId: String) : AuthState
}
class SessionViewModel : ViewModel() {
    private val auth get() = Backend.client.auth
    val state: StateFlow<AuthState> = if(!Backend.configured) MutableStateFlow(AuthState.SignedOut) else auth.sessionStatus.map {
        when(it) {
            is SessionStatus.Authenticated -> it.session.user?.id?.let(AuthState::SignedIn) ?: AuthState.SignedOut
            is SessionStatus.Initializing -> AuthState.Loading
            is SessionStatus.RefreshFailure -> auth.currentUserOrNull()?.id?.let(AuthState::SignedIn) ?: AuthState.SignedOut
            else -> AuthState.SignedOut
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AuthState.Loading)
    val error = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    fun signIn(email: String, password: String) = viewModelScope.launch {
        if(busy.value || !Backend.configured) return@launch
        busy.value = true; error.value = null
        try { auth.signInWith(Email) { this.email = email.trim(); this.password = password } }
        catch(e: CancellationException) { throw e }
        catch(e: Exception) { error.value = when {
            e.message.orEmpty().contains("email_not_confirmed", true) -> "Confirm your email using the message from Hospitality, then sign in."
            e.message.orEmpty().contains("invalid", true) || e.message.orEmpty().contains("credentials", true) -> "Check your email and password, then try again."
            else -> "Couldn't sign in. Check your connection and try again."
        } }
        finally { busy.value = false }
    }
    fun signOut() = viewModelScope.launch {
        busy.value = true
        try { withTimeoutOrNull(3000) { runCatching { auth.signOut(SignOutScope.LOCAL) } } }
        finally { auth.clearSession(); busy.value = false; error.value = null }
    }
}
