@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.manichord.mgit.ssh

import androidx.compose.material3.ButtonDefaults
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import android.util.Base64
import com.manichord.mgit.MainActivity
import com.manichord.mgit.ui.components.onUserTextChange
import com.manichord.mgit.ui.theme.AppTheme
import me.sheimi.android.views.SheimiDialogFragment
import me.sheimi.sgit.R
import me.sheimi.sgit.ssh.PrivateKeyUtils
import org.acra.ktx.sendWithAcra
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.PrivateKeyFactory
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.AlgorithmParameterGenerator
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.DSAParameterSpec
import java.security.spec.ECGenParameterSpec

class PrivateKeyGenerate : SheimiDialogFragment() {

    private enum class KeyType(val label: String) {
        ED25519("Ed25519"),
        ECDSA("ECDSA (P-256)"),
        RSA("RSA"),
        DSA("DSA")
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val activity = (requireActivity() as MainActivity).currentPrivateKeyManageHost!!

        return ComposeView(requireContext()).apply {
            setContent {
                val filename = rememberTextFieldState()
                val keySize = rememberTextFieldState("4096")
                var keyType by remember { mutableStateOf(KeyType.ED25519) }
                var errorRes by remember { mutableStateOf<Int?>(null) }

                AppTheme {
                    AlertDialog(
                        onDismissRequest = { dismiss() },
                        title = { Text(stringResource(R.string.label_dialog_generate_key)) },
                        text = {
                            Column {
                                OutlinedTextField(
                                    state = filename,
                                    inputTransformation = onUserTextChange { errorRes = null },
                                    label = { Text(stringResource(R.string.label_new_file_name)) },
                                    lineLimits = TextFieldLineLimits.SingleLine,
                                    isError = errorRes != null,
                                    supportingText = errorRes?.let { res -> { Text(stringResource(res)) } }
                                )
                                OutlinedTextField(
                                    state = keySize,
                                    label = { Text(stringResource(R.string.label_key_size)) },
                                    lineLimits = TextFieldLineLimits.SingleLine,
                                    enabled = keyType == KeyType.RSA || keyType == KeyType.DSA
                                )
                                KeyType.entries.forEach { type ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(
                                            selected = keyType == type,
                                            onClick = { keyType = type }
                                        )
                                        Text(
                                            type.label,
                                            modifier = Modifier.selectable(
                                                selected = keyType == type,
                                                onClick = { keyType = type }
                                            )
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                                val newFilename = filename.text.toString().trim()
                                val size = keySize.text.toString().toIntOrNull() ?: 0
                                when {
                                    newFilename.isEmpty() -> {
                                        errorRes = R.string.alert_new_filename_required
                                    }
                                    newFilename.contains("/") -> {
                                        errorRes = R.string.alert_filename_format
                                    }
                                    keyType == KeyType.RSA && (size < 1024 || size > 16384) -> {
                                        errorRes = if (size < 1024) R.string.alert_too_short_key_size
                                        else R.string.alert_too_long_key_size
                                    }
                                    keyType == KeyType.DSA && size !in setOf(1024, 2048, 3072) -> {
                                        errorRes = R.string.alert_dsa_key_size
                                    }
                                    File(PrivateKeyUtils.getPrivateKeyFolder(), newFilename).exists() -> {
                                        errorRes = R.string.alert_key_exists
                                    }
                                    else -> {
                                        if (generateKey(newFilename, keyType, size)) {
                                            activity.refreshList()
                                            dismiss()
                                        } else {
                                            errorRes = R.string.error_generate_key_failed
                                        }
                                    }
                                }
                            }) {
                                Text(stringResource(R.string.label_generate_key))
                            }
                        },
                        dismissButton = {
                            TextButton(shapes = ButtonDefaults.shapes(), onClick = { dismiss() }) {
                                Text(stringResource(R.string.label_cancel))
                            }
                        }
                    )
                }
            }
        }
    }

    private fun generateKey(filename: String, type: KeyType, keySize: Int): Boolean {
        val newKey = File(PrivateKeyUtils.getPrivateKeyFolder(), filename)
        val newPubKey = File(PrivateKeyUtils.getPublicKeyFolder(), filename)
        return try {
            val (privateBlob, publicLine) = when (type) {
                KeyType.ED25519 -> {
                    val generator = Ed25519KeyPairGenerator()
                    generator.init(Ed25519KeyGenerationParameters(SecureRandom()))
                    val keyPair = generator.generateKeyPair()
                    val publicKey = keyPair.public as Ed25519PublicKeyParameters
                    Pair(
                        OpenSSHPrivateKeyUtil.encodePrivateKey(keyPair.private),
                        publicKeyLine(publicKey)
                    )
                }
                else -> {
                    val keyPair = generateJcaKeyPair(type, keySize)
                    Pair(
                        OpenSSHPrivateKeyUtil.encodePrivateKey(
                            PrivateKeyFactory.createKey(keyPair.private.encoded)
                        ),
                        PublicKeyEntry.toString(keyPair.public) + " mgit\n"
                    )
                }
            }

            val encoded = Base64.encodeToString(privateBlob, Base64.NO_WRAP)
            FileOutputStream(newKey).use { out ->
                out.write("-----BEGIN OPENSSH PRIVATE KEY-----\n".toByteArray(Charsets.US_ASCII))
                encoded.chunked(70).forEach { line ->
                    out.write((line + "\n").toByteArray(Charsets.US_ASCII))
                }
                out.write("-----END OPENSSH PRIVATE KEY-----\n".toByteArray(Charsets.US_ASCII))
            }
            FileOutputStream(newPubKey).use { out ->
                out.write(publicLine.toByteArray(Charsets.US_ASCII))
            }
            true
        } catch (e: Exception) {
            Timber.e(e, "Failed to generate SSH key")
            RuntimeException("Failed to generate SSH key", e).sendWithAcra()
            newKey.delete()
            newPubKey.delete()
            false
        }
    }

    private fun generateJcaKeyPair(type: KeyType, keySize: Int): java.security.KeyPair {
        return when (type) {
            KeyType.ECDSA -> {
                val generator = KeyPairGenerator.getInstance("EC", "BC")
                generator.initialize(ECGenParameterSpec("secp256r1"))
                generator.generateKeyPair()
            }
            KeyType.RSA -> {
                val generator = KeyPairGenerator.getInstance("RSA", "BC")
                generator.initialize(keySize, SecureRandom())
                generator.generateKeyPair()
            }
            KeyType.DSA -> {
                val paramGenerator = AlgorithmParameterGenerator.getInstance("DSA", "BC")
                paramGenerator.init(keySize, SecureRandom())
                val params = paramGenerator.generateParameters()
                    .getParameterSpec(DSAParameterSpec::class.java)
                val generator = KeyPairGenerator.getInstance("DSA", "BC")
                generator.initialize(params)
                generator.generateKeyPair()
            }
            else -> throw IllegalArgumentException("Unsupported key type: $type")
        }
    }

    private fun publicKeyLine(publicKey: Ed25519PublicKeyParameters): String {
        val type = "ssh-ed25519".toByteArray(Charsets.US_ASCII)
        val key = publicKey.encoded
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { data ->
            data.writeInt(type.size)
            data.write(type)
            data.writeInt(key.size)
            data.write(key)
        }
        val encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        return "ssh-ed25519 $encoded mgit\n"
    }
}
