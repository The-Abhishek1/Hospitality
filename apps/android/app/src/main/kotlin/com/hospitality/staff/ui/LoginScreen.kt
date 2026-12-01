package com.hospitality.staff.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hospitality.staff.SessionViewModel
import com.hospitality.staff.data.Backend

@Composable fun LoginScreen(vm: SessionViewModel) {
    // Passwords are intentionally not saveable across process recreation.
    var email by remember { mutableStateOf("") }; var password by remember { mutableStateOf("") }; var visible by remember { mutableStateOf(false) }
    val error by vm.error.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("h· hospitality", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp)); Heading("Welcome back", "Your hotel's day, in your pocket.")
            Caption("Sign in with your hotel account. Your role decides what you can view and manage.")
            if(!Backend.configured) Notice("This build needs a Supabase public client configuration. See the Android setup guide before building.", true)
            OutlinedTextField(email, { email = it.take(254) }, label = { Text("Email address") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(), visualTransformation = if(visible) VisualTransformation.None else PasswordVisualTransformation(), trailingIcon = { IconButton(onClick = { visible = !visible }) { Icon(if(visible) StaffIcons.VisibilityOff else StaffIcons.Visibility, if(visible) "Hide password" else "Show password") } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if(!busy && email.isNotBlank() && password.isNotBlank()) vm.signIn(email, password) }))
            error?.let { Notice(it, true) }
            Button(onClick = { vm.signIn(email, password) }, enabled = Backend.configured && !busy && email.isNotBlank() && password.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { if(busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary) else Text("Sign in to your hotel") }
            WebButton(null, "forgot-password", "Forgot password?")
            WebButton(null, "signup", "Create a hotel account")
            Caption("Hotel setup and account confirmation open in your browser. Existing hotel staff can sign in immediately after accepting their invitation.")
        }
    }
}
