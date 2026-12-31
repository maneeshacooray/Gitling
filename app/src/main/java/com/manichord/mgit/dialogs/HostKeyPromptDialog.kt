@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.manichord.mgit.dialogs

import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.manichord.mgit.ui.components.onUserTextChange
import com.manichord.mgit.ui.theme.AppTheme
import kotlinx.coroutines.delay
import me.sheimi.sgit.R

/** SSH host key fingerprint prompt: optional paste-to-verify, then a second confirmation. */
object HostKeyPromptDialog {

    interface Listener {
        fun onTrusted()
        fun onCancelled()
    }

    @JvmStatic
    fun show(
        container: ViewGroup,
        title: String,
        message: String,
        host: String,
        fingerprint: String,
        listener: Listener
    ) {
        val composeView = ComposeView(container.context)
        container.addView(composeView)
        var closed = false
        fun close(): Boolean {
            if (closed) {
                return false
            }
            closed = true
            container.removeView(composeView)
            return true
        }

        composeView.setContent {
            val pasted = rememberTextFieldState()
            var confirming by remember { mutableStateOf(false) }
            var mismatch by remember { mutableStateOf(false) }
            var trustCountdown by remember { mutableStateOf(0) }

            LaunchedEffect(confirming) {
                if (confirming) {
                    repeat(3) {
                        delay(1000)
                        trustCountdown--
                    }
                }
            }

            AppTheme {
                AlertDialog(
                    onDismissRequest = { if (close()) listener.onCancelled() },
                    title = {
                        Text(
                            if (confirming) stringResource(R.string.dialog_ssh_host_key_confirm_title)
                            else title
                        )
                    },
                    text = {
                        if (confirming) {
                            Text(
                                stringResource(
                                    R.string.dialog_ssh_host_key_confirm_msg, host, fingerprint
                                )
                            )
                        } else {
                            Column {
                                Text(message)
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    state = pasted,
                                    inputTransformation = onUserTextChange { mismatch = false },
                                    label = {
                                        Text(stringResource(R.string.label_ssh_host_key_fingerprint_hint))
                                    },
                                    lineLimits = TextFieldLineLimits.SingleLine,
                                    isError = mismatch,
                                    supportingText = if (mismatch) {
                                        {
                                            Text(
                                                stringResource(
                                                    R.string.error_ssh_host_key_fingerprint_mismatch
                                                )
                                            )
                                        }
                                    } else null
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = !confirming || trustCountdown == 0,
                            shapes = ButtonDefaults.shapes(),
                            onClick = {
                            when {
                                confirming -> if (close()) listener.onTrusted()
                                pasted.text.isBlank() -> {
                                    trustCountdown = 3
                                    confirming = true
                                }
                                fingerprintsMatch(fingerprint, pasted.text.toString()) -> {
                                    if (close()) listener.onTrusted()
                                }
                                else -> mismatch = true
                            }
                        }) {
                            Text(
                                if (confirming && trustCountdown > 0) {
                                    stringResource(
                                        R.string.label_trust_host_key_countdown, trustCountdown
                                    )
                                } else {
                                    stringResource(R.string.label_trust_host_key)
                                }
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                            if (close()) listener.onCancelled()
                        }) {
                            Text(stringResource(R.string.label_cancel))
                        }
                    }
                )
            }
        }
    }

    private val sha256Fingerprint = Regex("SHA256:[A-Za-z0-9+/=]+", RegexOption.IGNORE_CASE)

    private fun fingerprintsMatch(expected: String, pasted: String): Boolean =
        normalizeFingerprint(expected) == normalizeFingerprint(pasted)

    private fun normalizeFingerprint(value: String): String {
        // Accept a bare fingerprint or a full ssh-keygen line such as
        // "256 SHA256:... user@host (ED25519)".
        val token = sha256Fingerprint.find(value)?.value
            ?: value.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        return token.lowercase().removePrefix("sha256:")
    }
}
