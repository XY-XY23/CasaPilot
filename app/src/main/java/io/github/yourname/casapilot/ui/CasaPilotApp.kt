@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)

package io.github.yourname.casapilot.ui

import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.yourname.casapilot.BuildConfig
import io.github.yourname.casapilot.R
import io.github.yourname.casapilot.browser.BrowserController
import io.github.yourname.casapilot.browser.PageError
import io.github.yourname.casapilot.data.ProbeResult
import io.github.yourname.casapilot.data.ServerConfig
import io.github.yourname.casapilot.data.normalizeServerUrl
import io.github.yourname.casapilot.data.probeServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun CasaPilotApp(controller: BrowserController) {
    var showEditor by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<ServerConfig?>(null) }
    var deleteTarget by remember { mutableStateOf<ServerConfig?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(controller.shellBackgroundColor)
    ) {
        val browserInsets = if (controller.immersive) {
            Modifier.windowInsetsPadding(WindowInsets.ime)
        } else {
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(browserInsets)
        ) {
            AndroidView(
                factory = { controller.webView },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (controller.servers.isEmpty()) {
            OnboardingScreen(controller = controller)
        } else {
            if (controller.pageError == null &&
                controller.activeServer != null &&
                !controller.handleHidden &&
                !controller.loginOverlayVisible
            ) {
                if (!controller.drawerOpen) {
                    EdgeSwipeCatcher(controller = controller)
                }
                EdgeHandle(controller = controller)
            }
            controller.pageError?.let { error ->
                ErrorOverlay(
                    error = error,
                    onRetry = { controller.retry() },
                    onInit = { controller.openInitializationPage() },
                    onModifyServer = {
                        editingServer = controller.activeServer
                        showEditor = editingServer != null
                    }
                )
            }
            if (controller.loginOverlayVisible && controller.activeServer != null) {
                LoginOverlay(
                    controller = controller,
                    onModifyServer = {
                        editingServer = controller.activeServer
                        showEditor = editingServer != null
                    }
                )
            }
            DrawerOverlay(
                controller = controller,
                onEditServer = { server ->
                    editingServer = server
                    showEditor = true
                },
                onAddServer = {
                    editingServer = null
                    showEditor = true
                },
                onDeleteRequest = { server -> deleteTarget = server }
            )
        }
    }

    if (showEditor) {
        ServerEditorSheet(
            controller = controller,
            existing = editingServer,
            onDismiss = { showEditor = false },
            onSaved = { showEditor = false }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.delete_dialog_title)) },
            text = { Text(stringResource(R.string.delete_dialog_message, target.name)) },
            confirmButton = {
                TextButton(onClick = {
                    controller.deleteServer(target.id)
                    deleteTarget = null
                }) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}

@Composable
private fun ErrorOverlay(
    error: PageError,
    onRetry: () -> Unit,
    onInit: () -> Unit,
    onModifyServer: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF080B12))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 22.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp),
            shape = RoundedCornerShape(26.dp),
            color = Color(0xFF111A2C),
            border = BorderStroke(1.dp, Color(0xFF24314A))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF17223A)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = Color(0xFF7DD3FC),
                        modifier = Modifier.size(34.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = error.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFEAF3FF),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = error.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF9FB0CC),
                    textAlign = TextAlign.Center,
                    lineHeight = 21.sp
                )
                if (error.detail.isNotBlank()) {
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF0A1020),
                        border = BorderStroke(1.dp, Color(0xFF1E2A40))
                    ) {
                        Text(
                            text = error.detail,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF7DD3FC),
                            textAlign = TextAlign.Center,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(15.dp)
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.error_retry), fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onInit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(15.dp)
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.error_init))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onModifyServer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(15.dp)
                ) {
                    Icon(Icons.Outlined.Dns, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.error_servers))
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.error_tip),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF64748B),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun LoginOverlay(
    controller: BrowserController,
    onModifyServer: () -> Unit
) {
    val server = controller.activeServer
    var username by remember(server?.id) { mutableStateOf(server?.username ?: "") }
    var password by remember(server?.id) { mutableStateOf(server?.password ?: "") }
    var showPassword by remember(server?.id) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF060A12),
                        Color(0xFF0D1A30),
                        Color(0xFF080B12)
                    )
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        if (controller.loginBusy) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp),
                shape = RoundedCornerShape(26.dp),
                color = Color(0xFF111A2C),
                border = BorderStroke(1.dp, Color(0xFF24314A))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 30.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(38.dp),
                        strokeWidth = 3.dp,
                        color = Color(0xFF7DD3FC)
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = controller.loginMessage.ifBlank {
                            stringResource(R.string.login_overlay_title)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFEAF3FF),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = server?.url ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9FB0CC),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF64748B)
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = { controller.hideLoginOverlayForWebLogin() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.login_use_web),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = onModifyServer,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.error_servers),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        } else {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                shape = RoundedCornerShape(26.dp),
                color = Color(0xFF111A2C),
                border = BorderStroke(1.dp, Color(0xFF24314A))
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 22.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(15.dp))
                                .background(Color(0xFF17223A)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = Color(0xFF7DD3FC),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.login_overlay_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFEAF3FF)
                            )
                            Text(
                                text = server?.url ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF9FB0CC),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.server_username_label)) },
                        leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.server_password_label)) },
                        leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) {
                                        Icons.Outlined.VisibilityOff
                                    } else {
                                        Icons.Outlined.Visibility
                                    },
                                    contentDescription = stringResource(
                                        if (showPassword) R.string.hide_password else R.string.show_password
                                    )
                                )
                            }
                        },
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        )
                    )
                    val err = controller.loginError
                    if (!err.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF2A1620),
                            border = BorderStroke(1.dp, Color(0xFF5B2A3A))
                        ) {
                            Text(
                                text = err,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFFB4C2),
                                lineHeight = 18.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { controller.submitNativeLogin(username, password) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(15.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.login_action),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { controller.retryFromOverlay() },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                            shape = RoundedCornerShape(13.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.login_retry),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        OutlinedButton(
                            onClick = { controller.hideLoginOverlayForWebLogin() },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                            shape = RoundedCornerShape(13.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.login_use_web),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { controller.openInitializationPage() },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                            shape = RoundedCornerShape(13.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.error_init),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        OutlinedButton(
                            onClick = onModifyServer,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                            shape = RoundedCornerShape(13.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.error_servers),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    if (controller.diagnosticSummary.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF0A1020),
                            border = BorderStroke(1.dp, Color(0xFF1E2A40))
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    text = stringResource(R.string.diagnostics_title),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF94A3B8)
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = controller.diagnosticSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF7DD3FC),
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingScreen(controller: BrowserController) {
    val scroll = rememberScrollState()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF060A12),
                        Color(0xFF0D1A30),
                        Color(0xFF090F1D)
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(horizontal = 22.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(20.dp))
            Box(
                modifier = Modifier
                    .size(98.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF12213D), Color(0xFF0A1120))
                        )
                    )
                    .border(1.dp, Color(0xFF2A3D60), RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFEAF3FF)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.onboarding_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF9FB0CC),
                textAlign = TextAlign.Center,
                lineHeight = 21.sp
            )
            Spacer(Modifier.height(26.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.onboarding_form_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(16.dp))
                    ServerFormContent(
                        controller = controller,
                        existing = null,
                        onSaved = {}
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ServerEditorSheet(
    controller: BrowserController,
    existing: ServerConfig?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 32.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(
                        if (existing == null) R.string.action_add_server else R.string.action_edit
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_close)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            key(existing?.id) {
                ServerFormContent(
                    controller = controller,
                    existing = existing,
                    onSaved = onSaved
                )
            }
        }
    }
}

@Composable
private fun ServerFormContent(
    controller: BrowserController,
    existing: ServerConfig?,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember(existing?.id) { mutableStateOf(existing?.name ?: "") }
    var address by remember(existing?.id) { mutableStateOf(existing?.url ?: "") }
    var username by remember(existing?.id) { mutableStateOf(existing?.username ?: "") }
    var password by remember(existing?.id) { mutableStateOf(existing?.password ?: "") }
    var showPassword by remember(existing?.id) { mutableStateOf(false) }
    var note by remember(existing?.id) { mutableStateOf(existing?.note ?: "") }
    var addressError by remember(existing?.id) { mutableStateOf<String?>(null) }
    var credentialsError by remember(existing?.id) { mutableStateOf<String?>(null) }
    var testing by remember(existing?.id) { mutableStateOf(false) }
    var probe by remember(existing?.id) { mutableStateOf<ProbeResult?>(null) }

    val commonAddresses = remember {
        listOf(
            "http://192.168.1.10:80",
            "http://192.168.1.10",
            "http://casaos.local"
        )
    }
    val recentAddresses = remember(controller.servers, existing?.id) {
        controller.servers
            .sortedByDescending { it.lastUsedAt }
            .map { it.url }
            .filter { it != existing?.url }
            .distinct()
            .take(4)
    }

    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.server_name_label)) },
        placeholder = { Text(stringResource(R.string.server_name_placeholder)) },
        leadingIcon = { Icon(Icons.Outlined.Home, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = address,
        onValueChange = {
            address = it
            addressError = null
            probe = null
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.server_address_label)) },
        placeholder = { Text(stringResource(R.string.server_address_placeholder)) },
        leadingIcon = { Icon(Icons.Outlined.Language, contentDescription = null) },
        singleLine = true,
        isError = addressError != null,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Done
        ),
        supportingText = {
            val err = addressError
            if (err != null) {
                Text(err)
            } else {
                Text(stringResource(R.string.address_helper))
            }
        }
    )
    Spacer(Modifier.height(4.dp))
    AddressChips(
        label = stringResource(R.string.common_addresses),
        urls = commonAddresses,
        onPick = {
            address = it
            addressError = null
            probe = null
        }
    )
    if (recentAddresses.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        AddressChips(
            label = stringResource(R.string.recent_addresses),
            urls = recentAddresses,
            onPick = {
                address = it
                addressError = null
                probe = null
            }
        )
    }
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = username,
        onValueChange = {
            username = it
            credentialsError = null
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.server_username_label)) },
        placeholder = { Text(stringResource(R.string.server_username_placeholder)) },
        leadingIcon = { Icon(Icons.Outlined.Person, contentDescription = null) },
        singleLine = true,
        isError = credentialsError != null,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Next
        )
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = password,
        onValueChange = {
            password = it
            credentialsError = null
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.server_password_label)) },
        placeholder = { Text(stringResource(R.string.server_password_placeholder)) },
        leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = { showPassword = !showPassword }) {
                Icon(
                    imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = stringResource(
                        if (showPassword) R.string.hide_password else R.string.show_password
                    )
                )
            }
        },
        visualTransformation = if (showPassword) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        singleLine = true,
        isError = credentialsError != null,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done
        ),
        supportingText = {
            val err = credentialsError
            if (err != null) {
                Text(err)
            } else {
                Text(stringResource(R.string.auto_login_helper))
            }
        }
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = note,
        onValueChange = { note = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.server_note_label)) },
        placeholder = { Text(stringResource(R.string.server_note_placeholder)) },
        leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
    )
    Spacer(Modifier.height(18.dp))

    OutlinedButton(
        onClick = {
            val normalized = normalizeServerUrl(address)
            if (normalized == null) {
                addressError = context.getString(R.string.error_invalid_address)
            } else {
                addressError = null
                testing = true
                probe = null
                scope.launch {
                    val result = probeServer(normalized)
                    probe = result
                    testing = false
                }
            }
        },
        enabled = !testing,
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
        shape = RoundedCornerShape(15.dp)
    ) {
        if (testing) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_testing))
        } else {
            Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_test))
        }
    }

    probe?.let { result ->
        Spacer(Modifier.height(10.dp))
        val resultColor = if (result.ok) Color(0xFF22C55E) else MaterialTheme.colorScheme.error
        val resultText = if (result.ok) {
            stringResource(R.string.connection_ok, (result.latencyMs ?: 0L).toInt())
        } else {
            stringResource(R.string.connection_failed, result.message)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (result.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = resultColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = resultText,
                color = resultColor,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    Spacer(Modifier.height(16.dp))
    Button(
        onClick = {
            val normalized = normalizeServerUrl(address)
            val trimmedUsername = username.trim()
            val incompleteCredentials = (trimmedUsername.isNotBlank() && password.isEmpty()) ||
                (trimmedUsername.isEmpty() && password.isNotEmpty())
            addressError = if (normalized == null) {
                context.getString(R.string.error_invalid_address)
            } else {
                null
            }
            credentialsError = if (incompleteCredentials) {
                context.getString(R.string.error_credentials_incomplete)
            } else {
                null
            }
            if (normalized != null && !incompleteCredentials) {
                controller.saveServer(
                    existing?.id,
                    name,
                    normalized,
                    note,
                    trimmedUsername,
                    password
                )
                val toastRes = if (trimmedUsername.isNotBlank() && password.isNotEmpty()) {
                    R.string.toast_server_saved_auto_login
                } else {
                    R.string.toast_server_saved
                }
                Toast.makeText(context, toastRes, Toast.LENGTH_SHORT).show()
                onSaved()
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.action_save),
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun AddressChips(
    label: String,
    urls: List<String>,
    onPick: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            urls.forEach { url ->
                AssistChip(
                    onClick = { onPick(url) },
                    label = {
                        Text(
                            text = url,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun EdgeSwipeCatcher(controller: BrowserController) {
    val onRight = controller.handleOnRight
    val density = LocalDensity.current
    val openThreshold = with(density) { 28.dp.toPx() }
    var inwardTotal by remember { mutableFloatStateOf(0f) }

    Box(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(if (onRight) Alignment.CenterEnd else Alignment.CenterStart)
                .fillMaxHeight()
                .width(24.dp)
                .pointerInput(onRight, openThreshold) {
                    detectHorizontalDragGestures(
                        onDragStart = { inwardTotal = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val inward = if (onRight) -dragAmount else dragAmount
                            inwardTotal += inward
                            if (inwardTotal >= openThreshold) {
                                inwardTotal = 0f
                                controller.drawerOpen = true
                            }
                        },
                        onDragEnd = { inwardTotal = 0f },
                        onDragCancel = { inwardTotal = 0f }
                    )
                }
        )
    }
}

@Composable
private fun EdgeHandle(controller: BrowserController) {
    var interacting by remember { mutableStateOf(false) }
    var idle by remember { mutableStateOf(true) }

    LaunchedEffect(interacting, controller.drawerOpen) {
        if (interacting || controller.drawerOpen) {
            idle = false
        } else {
            delay(2000)
            idle = true
        }
    }

    val targetAlpha = when {
        controller.drawerOpen -> 0.12f
        interacting -> 0.95f
        idle -> 0.55f
        else -> 0.80f
    }
    val capsuleAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(450),
        label = "handleAlpha"
    )

    val density = LocalDensity.current
    val insetModifier = if (controller.immersive) {
        Modifier
    } else {
        Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .then(insetModifier)
    ) {
        val handleHeight = 76.dp
        val maxY = (maxHeight - handleHeight).coerceAtLeast(0.dp)
        val handleY = maxY * controller.handleFraction
        val onRight = controller.handleOnRight

        Box(
            modifier = Modifier
                .align(if (onRight) Alignment.TopEnd else Alignment.TopStart)
                .offset(y = handleY)
                .width(34.dp)
                .height(handleHeight)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { controller.drawerOpen = true })
                }
                .pointerInput(maxY, density) {
                    detectVerticalDragGestures(
                        onDragStart = { interacting = true },
                        onDragEnd = {
                            interacting = false
                            controller.updateHandleFraction(controller.handleFraction, true)
                        },
                        onDragCancel = {
                            interacting = false
                            controller.updateHandleFraction(controller.handleFraction, true)
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val range = with(density) { maxY.toPx() }.coerceAtLeast(1f)
                            controller.updateHandleFraction(
                                controller.handleFraction + dragAmount / range,
                                false
                            )
                        }
                    )
                },
            contentAlignment = if (onRight) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .width(18.dp)
                    .height(64.dp)
                    .alpha(capsuleAlpha)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.secondary
                            )
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(22.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.75f))
                )
            }
        }
    }
}

@Composable
private fun DrawerOverlay(
    controller: BrowserController,
    onEditServer: (ServerConfig) -> Unit,
    onAddServer: () -> Unit,
    onDeleteRequest: (ServerConfig) -> Unit
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val drawerWidth = minOf(screenWidth * 0.88f, 380.dp)
    val onRight = controller.handleOnRight
    val density = LocalDensity.current
    val closeThresholdPx = with(density) { 72.dp.toPx() }
    val drawerWidthPx = with(density) { drawerWidth.toPx() }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(controller.drawerOpen) {
        if (!controller.drawerOpen) dragOffset = 0f
    }

    BackHandler(enabled = controller.drawerOpen) {
        controller.drawerOpen = false
    }

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = controller.drawerOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.48f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        controller.drawerOpen = false
                    }
            )
        }

        AnimatedVisibility(
            visible = controller.drawerOpen,
            enter = slideInHorizontally(tween(240)) { if (onRight) it else -it },
            exit = slideOutHorizontally(tween(200)) { if (onRight) it else -it },
            modifier = Modifier.align(if (onRight) Alignment.CenterEnd else Alignment.CenterStart)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(drawerWidth)
                    .graphicsLayer { translationX = dragOffset }
                    .pointerInput(onRight, closeThresholdPx, drawerWidthPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragOffset = 0f },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val next = dragOffset + dragAmount
                                dragOffset = if (onRight) {
                                    next.coerceIn(-drawerWidthPx, 24f)
                                } else {
                                    next.coerceIn(-24f, drawerWidthPx)
                                }
                            },
                            onDragEnd = {
                                val closing = if (onRight) {
                                    dragOffset <= -closeThresholdPx
                                } else {
                                    dragOffset >= closeThresholdPx
                                }
                                if (closing) controller.drawerOpen = false
                                dragOffset = 0f
                            },
                            onDragCancel = { dragOffset = 0f }
                        )
                    },
                shape = if (onRight) {
                    RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)
                } else {
                    RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
                },
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                shadowElevation = 12.dp
            ) {
                DrawerContent(
                    controller = controller,
                    onEditServer = onEditServer,
                    onAddServer = onAddServer,
                    onDeleteRequest = onDeleteRequest
                )
            }
        }
    }
}

@Composable
private fun DrawerContent(
    controller: BrowserController,
    onEditServer: (ServerConfig) -> Unit,
    onAddServer: () -> Unit,
    onDeleteRequest: (ServerConfig) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = controller.activeServer
    var checking by remember { mutableStateOf(false) }
    var probeState by remember { mutableStateOf<ProbeResult?>(null) }
    var probeTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(controller.drawerOpen, active?.id, probeTick) {
        if (controller.drawerOpen && active != null) {
            controller.refreshDiagnostics()
            checking = true
            probeState = null
            val result = probeServer(active.url)
            probeState = result
            checking = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 16.dp, bottom = 28.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.control_center),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.app_name) + " · v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { controller.drawerOpen = false }) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.action_close)
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Dns,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = active?.name ?: stringResource(R.string.server_status),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = active?.url ?: "—",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { probeTick++ }) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.action_test)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val statusColor = when {
                        checking -> MaterialTheme.colorScheme.tertiary
                        probeState?.ok == true -> Color(0xFF22C55E)
                        probeState?.ok == false -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    if (checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = statusColor
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    val statusText = when {
                        checking -> stringResource(R.string.status_checking)
                        probeState?.ok == true -> stringResource(R.string.status_online) +
                            " · " + (probeState?.latencyMs ?: 0L) + " ms"
                        probeState?.ok == false -> stringResource(R.string.status_offline) +
                            " · " + (probeState?.message ?: "")
                        else -> stringResource(R.string.status_checking)
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (probeState?.ok == false && !checking) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QuickAction(
                icon = Icons.Outlined.Home,
                label = stringResource(R.string.action_back_home),
                modifier = Modifier.weight(1f)
            ) { controller.goHome() }
            QuickAction(
                icon = Icons.Outlined.Refresh,
                label = stringResource(R.string.action_refresh),
                modifier = Modifier.weight(1f)
            ) { controller.reload() }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QuickAction(
                icon = if (controller.immersive) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                label = stringResource(
                    if (controller.immersive) R.string.action_immersive_off else R.string.action_immersive_on
                ),
                modifier = Modifier.weight(1f)
            ) { controller.toggleImmersive() }
            QuickAction(
                icon = Icons.Outlined.DeleteSweep,
                label = stringResource(R.string.action_clear_cache),
                modifier = Modifier.weight(1f)
            ) {
                controller.clearWebViewCache()
                Toast.makeText(context, R.string.toast_cache_cleared, Toast.LENGTH_SHORT).show()
            }
        }
        Spacer(Modifier.height(10.dp))
        QuickAction(
            icon = Icons.Outlined.Settings,
            label = stringResource(R.string.action_open_init),
            modifier = Modifier.fillMaxWidth()
        ) { controller.openInitializationPage() }
        Spacer(Modifier.height(10.dp))
        QuickAction(
            icon = Icons.Outlined.Language,
            label = stringResource(
                if (controller.desktopUa) R.string.action_ua_mobile else R.string.action_ua_desktop
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            controller.toggleUserAgent()
            val toastRes = if (controller.desktopUa) R.string.toast_ua_desktop else R.string.toast_ua_mobile
            Toast.makeText(context, toastRes, Toast.LENGTH_SHORT).show()
        }

        Spacer(Modifier.height(24.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.servers_section),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onAddServer) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.action_add_server))
            }
        }
        Spacer(Modifier.height(4.dp))

        controller.servers.forEach { server ->
            ServerCard(
                server = server,
                isActive = server.id == active?.id,
                onSelect = { controller.switchServer(server.id) },
                onEdit = { onEditServer(server) },
                onDelete = { onDeleteRequest(server) },
                onSetDefault = {
                    controller.setDefaultServer(server.id)
                    Toast.makeText(context, R.string.toast_default_set, Toast.LENGTH_SHORT).show()
                },
                onTest = {
                    scope.launch {
                        val result = probeServer(server.url)
                        val message = if (result.ok) {
                            context.getString(
                                R.string.toast_server_test_ok,
                                server.name,
                                (result.latencyMs ?: 0L).toInt()
                            )
                        } else {
                            context.getString(
                                R.string.toast_server_test_failed,
                                server.name,
                                result.message
                            )
                        }
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                }
            )
            Spacer(Modifier.height(10.dp))
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.handle_section),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(
                selected = !controller.handleOnRight,
                onClick = { controller.changeHandleSide(false) },
                enabled = !controller.handleHidden,
                label = { Text(stringResource(R.string.handle_left)) }
            )
            FilterChip(
                selected = controller.handleOnRight,
                onClick = { controller.changeHandleSide(true) },
                enabled = !controller.handleHidden,
                label = { Text(stringResource(R.string.handle_right)) }
            )
        }
        Spacer(Modifier.height(10.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.hide_handle_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.hide_handle_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = controller.handleHidden,
                    onCheckedChange = { controller.changeHandleHidden(it) }
                )
            }
        }

        if (controller.diagnosticSummary.isNotBlank()) {
            Spacer(Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.diagnostics_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF0A1020),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    text = controller.diagnosticSummary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF7DD3FC),
                    lineHeight = 18.sp
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.about_section),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.about_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 19.sp
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.open_source_license),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun QuickAction(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ServerCard(
    server: ServerConfig,
    isActive: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSetDefault: () -> Unit,
    onTest: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable { onSelect() },
        shape = RoundedCornerShape(20.dp),
        color = if (isActive) {
            colors.primaryContainer.copy(alpha = 0.55f)
        } else {
            colors.surfaceVariant.copy(alpha = 0.55f)
        },
        border = BorderStroke(
            1.dp,
            if (isActive) colors.primary.copy(alpha = 0.65f) else colors.outlineVariant
        )
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = server.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isActive) {
                    Spacer(Modifier.width(6.dp))
                    BadgeChip(
                        text = stringResource(R.string.current_badge),
                        color = colors.primary
                    )
                }
                if (server.isDefault) {
                    Spacer(Modifier.width(6.dp))
                    BadgeChip(
                        text = stringResource(R.string.default_badge),
                        color = colors.secondary
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = server.url,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (server.username.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.server_auto_login_user, server.username),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (server.note.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = server.note,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onTest,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Wifi,
                        contentDescription = stringResource(R.string.action_test),
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onSetDefault,
                    enabled = !server.isDefault,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (server.isDefault) Icons.Filled.Star else Icons.Outlined.Star,
                        contentDescription = stringResource(R.string.set_default),
                        tint = if (server.isDefault) colors.tertiary else colors.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.action_edit),
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = colors.error,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BadgeChip(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    )
}
