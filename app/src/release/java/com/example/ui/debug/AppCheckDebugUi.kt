package com.example.ui.debug

import androidx.compose.runtime.Composable

@Composable
fun DebugAppCheckHubCard(onClick: () -> Unit) = Unit

@Composable
fun DebugAppCheckAuthButton(onClick: () -> Unit) = Unit

@Composable
fun DebugAppCheckInlineButton(onClick: () -> Unit) = Unit

@Composable
fun DebugAppCheckOverlay(
    visible: Boolean,
    onDismiss: () -> Unit
) = Unit
