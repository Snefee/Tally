package com.snefee.tally.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.snefee.tally.R

// The in-app disclosure that Google Play requires before an app uses the VPN service. It is
// shown once, before the first start, and the VPN only starts after the user agrees.
@Composable
fun VpnDisclosureDialog(onAccept: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        modifier = TallyDialogModifier,
        properties = TallyDialogProperties,
        onDismissRequest = onDecline,
        title = { Text(stringResource(R.string.disclosure_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.disclosure_text))
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept) { Text(stringResource(R.string.disclosure_accept)) }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text(stringResource(R.string.disclosure_decline)) }
        },
    )
}