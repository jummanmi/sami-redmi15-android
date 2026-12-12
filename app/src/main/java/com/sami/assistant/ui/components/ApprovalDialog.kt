package com.sami.assistant.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sami.assistant.ai.PendingApprovalRequest
import com.sami.assistant.ui.SamiColors

@Composable
fun ApprovalDialog(
    request: PendingApprovalRequest,
    onApprove: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var draftText by remember(request.step, request.initialDraft) {
        mutableStateOf(request.initialDraft)
    }
    val canConfirm = !request.hasEditableDraft || draftText.trim().isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SamiColors.SurfaceNavy,
        title = { Text("ব্যবহারকারীর অনুমোদন প্রয়োজন", color = SamiColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(request.summaryBengali, color = SamiColors.TextMuted, fontSize = 14.sp)
                if (request.hasEditableDraft) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        label = { Text("বার্তা / লেখার খসড়া", color = SamiColors.CyanGlow) },
                        placeholder = { Text("এখানে বার্তার লেখা লিখুন...", color = SamiColors.TextMuted) },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = SamiColors.TextPrimary,
                            unfocusedTextColor = SamiColors.TextPrimary,
                            focusedBorderColor = SamiColors.SoftBlue,
                            unfocusedBorderColor = SamiColors.BorderNavy
                        )
                    )
                    if (draftText.isBlank()) {
                        Text(
                            text = "অনুগ্রহ করে পাঠানোর আগে বার্তার লেখা লিখুন",
                            color = SamiColors.DangerRed,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApprove(draftText.trim()) },
                enabled = canConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = SamiColors.SoftBlue)
            ) { Text("অনুমোদন ও খুলুন", color = SamiColors.DeepBlack) }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("বাতিল", color = SamiColors.TextPrimary) }
        }
    )
}
