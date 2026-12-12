package com.sami.assistant.ui.components

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import com.sami.assistant.ai.PendingApprovalRequest
import com.sami.assistant.ui.SamiColors

@Composable
fun ApprovalDialog(
    request: PendingApprovalRequest,
    onApprove: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SamiColors.SurfaceNavy,
        title = { Text("ব্যবহারকারীর অনুমোদন প্রয়োজন", color = SamiColors.TextPrimary) },
        text = { Text(request.summaryBengali, color = SamiColors.TextMuted) },
        confirmButton = {
            Button(
                onClick = onApprove,
                colors = ButtonDefaults.buttonColors(containerColor = SamiColors.SoftBlue)
            ) { Text("অনুমোদন ও খুলুন", color = SamiColors.DeepBlack) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("বাতিল", color = SamiColors.TextPrimary) }
        }
    )
}
