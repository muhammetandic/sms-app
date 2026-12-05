package com.anttech.smsapp.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import com.anttech.smsapp.permission.PermissionSetup
import com.anttech.smsapp.permission.SmsPermissions
import com.anttech.smsapp.ui.permission.PermissionGate
import com.anttech.smsapp.ui.permission.PermissionRevokedBanner
import com.anttech.smsapp.ui.permission.openAppSettings

@Composable
fun SmsApp(
    initialConversationId: Long? = null,
    composeRequest: ComposeRequest? = null,
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val roleState = rememberSmsRoleState()
    val roleRequestScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Re-read on every resume: the system can revoke SMS access when the role
    // changes, and a stale "granted" would leave the UI offering to send.
    var grantedPermissions by remember { mutableStateOf(SmsPermissions.allGranted(context)) }

    // Whether the grant has ever succeeded decides what a missing permission
    // means: never granted is a first launch and gates, granted-then-revoked is
    // a revocation and must not, because the local store is still readable and
    // hiding it would present data loss to the user.
    var setupCompleted by remember { mutableStateOf(PermissionSetup.everGranted(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                grantedPermissions = SmsPermissions.allGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        // Trust the result map, not a re-read: a denial may be "don't ask again",
        // in which case the flag is genuinely absent and a re-read agrees. The map
        // is still authoritative for permissions the user just granted.
        // Only essential permissions gate the app. A POST_NOTIFICATIONS denial
        // on API 33+ is acceptable: the app works without alerts, and the user
        // can enable them later from system settings.
        grantedPermissions = SmsPermissions.allGranted(context, SmsPermissions.essential)
        if (grantedPermissions) {
            PermissionSetup.markGranted(context)
            setupCompleted = true
        }
    }

    val requestPermissions: () -> Unit = {
        permissionLauncher.launch(SmsPermissions.forCurrentPlatform().toTypedArray())
    }

    // The role request dialog resolves the requester from the calling
    // package, which only exists when the intent is started for result; a
    // fire-and-forget startActivity() makes the dialog dismiss itself
    // before drawing anything.
    val requestSmsRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { roleRequestScope.launch { roleState.refreshAfterRequest() } }

    val requestSmsRole: () -> Unit = {
        roleState.requestIntent()?.let { intent ->
            runCatching { requestSmsRoleLauncher.launch(intent) }
        }
    }

    if (!grantedPermissions && !setupCompleted) {
        PermissionGate(
            missing = SmsPermissions.missing(context),
            onRequestPermissions = requestPermissions,
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // The role banner inside each screen covers a role-loss revocation,
        // since re-taking the role grants the SMS group back. This one only
        // fires while the role is still held — permissions the user switched
        // off by hand cannot be won back by any in-app flow.
        if (!grantedPermissions && roleState.isHeld) {
            PermissionRevokedBanner(onOpenSettings = { openAppSettings(context) })
        }

        SmsNavHost(
            navController = navController,
            isSmsRoleHeld = { roleState.isHeld },
            requestSmsRole = requestSmsRole,
            initialConversationId = initialConversationId,
            composeRequest = composeRequest,
            roleHeldNow = roleState.isHeld,
        )
    }
}
