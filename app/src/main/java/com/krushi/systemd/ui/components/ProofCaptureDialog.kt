package com.krushi.systemd.ui.components

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.permissions.PermissionChecker
import com.krushi.systemd.ui.state.ProofCaptureUiState
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens
import com.krushi.systemd.ui.theme.LockInVerifiedPillTextStyle

@Composable
fun ProofCaptureDialog(
    uiState: ProofCaptureUiState,
    onDismiss: () -> Unit,
    onSelectTask: (Long) -> Unit,
    onPrepareCameraUri: () -> Uri,
    onCameraExternalStarted: () -> Unit,
    onCameraExternalFinished: () -> Unit,
    onCameraResult: (Boolean) -> Unit,
    onCameraPermissionDenied: (Boolean) -> Unit,
    onPdfResult: (Uri?) -> Unit
) {
    if (!uiState.isOpen) return

    val context = LocalContext.current
    val activity = context as? Activity

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        onCameraExternalFinished()
        onCameraResult(saved)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted || ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            val uri = onPrepareCameraUri()
            onCameraExternalStarted()
            takePictureLauncher.launch(uri)
        } else {
            val permanentlyDenied = activity?.let {
                !ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
            } ?: false
            onCameraPermissionDenied(permanentlyDenied)
        }
    }

    val openPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        onCameraExternalFinished()
        onPdfResult(uri)
    }

    AlertDialog(
        onDismissRequest = { if (!uiState.isProcessing) onDismiss() },
        containerColor = LockInColors.Card,
        titleContentColor = LockInColors.Ink,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MatteStatusTag(
                    text = if (uiState.canEndSessionEarly) "EARLY FINISH" else "PROOF OF STUDY",
                    dotColor = LockInColors.Orange
                )
                Text(
                    text = if (uiState.canEndSessionEarly) "UPLOAD PROOF" else "ADD PROOF",
                    style = MaterialTheme.typography.headlineLarge
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (uiState.canEndSessionEarly) {
                        "Verified notes or a session-modified PDF will end this Strict session early."
                    } else if (uiState.isStrictSessionActive) {
                        "Saves proof to your vault. Timer keeps running until 25m focus passes."
                    } else {
                        "Take a live photo or pick a PDF modified today to verify study notes."
                    },
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.bodySmall
                )

                if (uiState.selectableTasks.isNotEmpty()) {
                    Text(
                        text = "TASK FOR THIS PROOF",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        uiState.selectableTasks.forEach { task ->
                            val selected = task.id == uiState.selectedTaskId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
                                    .clip(MaterialTheme.shapes.small)
                                    .background(if (selected) LockInColors.Matte else LockInColors.Card)
                                    .border(
                                        width = LockInDimens.HairlineBorder,
                                        color = if (selected) LockInColors.Orange else LockInColors.Line,
                                        shape = MaterialTheme.shapes.small
                                    )
                                    .clickable(enabled = !uiState.isProcessing) {
                                        onSelectTask(task.id)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = task.title,
                                    color = LockInColors.Ink,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                if (selected) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "ACTIVE",
                                        color = LockInColors.Ink,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(LockInColors.Matte)
                        .border(LockInDimens.HairlineBorder, LockInColors.Line, MaterialTheme.shapes.small)
                        .padding(12.dp)
                ) {
                    val checksNote = buildString {
                        append("Offline checks: unique file, new photo, at least ${SystemDConfig.OCR_MIN_WORDS} words")
                        if (SystemDConfig.OCR_KEYWORD_CHECK_ENABLED && uiState.expectedKeywords.isNotEmpty()) {
                            append(", matching keyword (${uiState.expectedKeywords.take(3).joinToString(", ")})")
                        }
                        append(".")
                    }
                    Text(
                        text = checksNote,
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (uiState.isProcessing) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = LockInColors.Orange,
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Checking notes offline...",
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    MattePrimaryButton(
                        text = "TAKE LIVE PHOTO",
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                val uri = onPrepareCameraUri()
                                onCameraExternalStarted()
                                takePictureLauncher.launch(uri)
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }
                    )

                    MatteSecondaryButton(
                        text = "CHOOSE SESSION PDF",
                        onClick = {
                            onCameraExternalStarted()
                            openPdfLauncher.launch(arrayOf("application/pdf"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!uiState.errorMessage.isNullOrBlank()) {
                    Text(
                        text = uiState.errorMessage,
                        color = LockInColors.Red,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (uiState.needsCameraSettings) {
                        MatteSecondaryButton(
                            text = "OPEN APP SETTINGS",
                            onClick = { PermissionChecker.openAppDetailsSettings(context) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            MatteSecondaryButton(
                text = "CANCEL",
                enabled = !uiState.isProcessing,
                onClick = onDismiss,
                contentColor = LockInColors.Muted
            )
        }
    )
}

@Composable
fun ProofVerifiedBannerOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    if (!visible) return
    val shape = RoundedCornerShape(LockInDimens.PillRadius)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = LockInDimens.PillTopMargin),
        contentAlignment = Alignment.TopCenter
    ) {
        Row(
            modifier = Modifier
                .width(LockInDimens.PillWidthVerified)
                .height(LockInDimens.PillHeight)
                .clip(shape)
                .background(LockInColors.Green)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Canvas(modifier = Modifier.size(16.dp)) {
                val w = size.width
                val h = size.height
                val path = Path().apply {
                    moveTo(w * 0.14f, h * 0.54f)
                    lineTo(w * 0.42f, h * 0.80f)
                    lineTo(w * 0.86f, h * 0.22f)
                }
                drawPath(
                    path = path,
                    color = LockInColors.Card,
                    style = Stroke(
                        width = 2.2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "PROOF VERIFIED",
                color = LockInColors.Card,
                style = LockInVerifiedPillTextStyle,
                maxLines = 1
            )
        }
    }
}
