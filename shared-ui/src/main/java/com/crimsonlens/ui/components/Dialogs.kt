package com.crimsonlens.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.crimsonlens.ui.theme.CrimsonColors
import com.crimsonlens.ui.theme.CrimsonType

/** Shared dark dialog surface: #1C1D21, 1dp outline, 10dp radius, 16dp padding. */
@Composable
internal fun CrimsonDialogContainer(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val shape = RoundedCornerShape(10.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .background(CrimsonColors.SurfaceAlt, shape)
                .border(1.dp, CrimsonColors.Outline, shape)
                .padding(16.dp)
        ) {
            content()
        }
    }
}

/** Confirmation dialog with a destructive variant. */
@Composable
fun CrimsonDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    dismissText: String = "取消",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false
) {
    CrimsonDialogContainer(onDismiss = onDismiss) {
        Text(
            text = title,
            style = CrimsonType.Title,
            color = CrimsonColors.TextPrimary
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = message,
            style = CrimsonType.Body,
            color = CrimsonColors.TextSecondary
        )
        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)
        ) {
            CrimsonButton(text = dismissText, onClick = onDismiss)
            CrimsonButton(
                text = confirmText,
                onClick = onConfirm,
                primary = !destructive,
                danger = destructive
            )
        }
    }
}

/** Single-field dark input dialog; trims on confirm and ignores blank names. */
@Composable
fun TextInputDialog(
    title: String,
    initialText: String = "",
    label: String = "名称",
    confirmText: String = "确定",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initialText) }
    val trimmed = text.trim()
    val valid = trimmed.isNotEmpty()

    CrimsonDialogContainer(onDismiss = onDismiss) {
        Text(
            text = title,
            style = CrimsonType.Title,
            color = CrimsonColors.TextPrimary
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            singleLine = true,
            label = { Text(label, style = CrimsonType.Label, color = CrimsonColors.TextSecondary) },
            shape = RoundedCornerShape(8.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = CrimsonColors.TextPrimary,
                unfocusedTextColor = CrimsonColors.TextPrimary,
                focusedContainerColor = CrimsonColors.Background,
                unfocusedContainerColor = CrimsonColors.Background,
                cursorColor = CrimsonColors.Accent,
                focusedBorderColor = CrimsonColors.Accent,
                unfocusedBorderColor = CrimsonColors.Outline,
                focusedLabelColor = CrimsonColors.TextSecondary,
                unfocusedLabelColor = CrimsonColors.TextSecondary
            )
        )
        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)
        ) {
            CrimsonButton(text = "取消", onClick = onDismiss)
            CrimsonButton(
                text = confirmText,
                onClick = { if (valid) onConfirm(trimmed) },
                primary = true,
                enabled = valid
            )
        }
    }
}
