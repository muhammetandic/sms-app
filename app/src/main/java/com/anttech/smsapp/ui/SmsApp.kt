package com.anttech.smsapp.ui

import android.content.ContentUris
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.anttech.smsapp.R
import com.anttech.smsapp.data.DataGraph
import com.anttech.smsapp.permission.PermissionSetup
import com.anttech.smsapp.permission.SmsPermissions
import com.anttech.smsapp.sms.send.SendGraph
import com.anttech.smsapp.ui.archive.ArchiveRoute
import com.anttech.smsapp.ui.archive.ArchiveViewModel
import com.anttech.smsapp.ui.compose.ComposeIntentParser
import com.anttech.smsapp.ui.compose.ComposeRoute
import com.anttech.smsapp.ui.compose.ComposeViewModel
import com.anttech.smsapp.ui.conversations.ConversationsRoute
import com.anttech.smsapp.ui.conversations.ConversationsViewModel
import com.anttech.smsapp.notify.cancelConversationNotification
import com.anttech.smsapp.ui.drafts.DraftsRoute
import com.anttech.smsapp.ui.drafts.DraftsViewModel
import com.anttech.smsapp.ui.permission.PermissionGate
import com.anttech.smsapp.ui.permission.PermissionRevokedBanner
import com.anttech.smsapp.ui.permission.openAppSettings
import com.anttech.smsapp.ui.search.SearchRoute
import com.anttech.smsapp.ui.search.SearchViewModel
import com.anttech.smsapp.ui.settings.SettingsRoute
import com.anttech.smsapp.ui.settings.SettingsViewModel
import com.anttech.smsapp.ui.spam.SpamRoute
import com.anttech.smsapp.ui.spam.SpamViewModel
import com.anttech.smsapp.ui.thread.ThreadRoute
import com.anttech.smsapp.ui.thread.ThreadViewModel

private object Routes {
    const val CONVERSATIONS = "conversations"
    const val SPAM = "spam"
    const val DRAFTS = "drafts"
    const val ARCHIVE = "archive"
    const val THREAD = "thread/{conversationId}?recipient={recipient}&messageId={messageId}"
    const val COMPOSE = "compose"
    const val SEARCH = "search"
    const val SETTINGS = "settings"

    fun thread(conversationId: Long, recipient: String, messageId: Long? = null) =
        "thread/$conversationId?recipient=${android.net.Uri.encode(recipient)}&messageId=${messageId ?: -1L}"
}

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

/** A SENDTO request from another app, parsed into the composer. */
data class ComposeRequest(
    val recipient: String,
    val body: String,
    val draftId: Long? = null,
    /**
     * True when the draft list's "send" action opened this composer: the message
     * is put on the wire immediately instead of waiting for a second tap. It
     * still runs through [ComposeViewModel.onSend], so an invalid recipient
     * surfaces the normal inline error rather than sending blind.
     */
    val autoSend: Boolean = false,
    /**
     * Distinguishes two deliveries of the same text. Without it, sharing an
     * identical message twice would be treated as one request and the second
     * tap would be dropped.
     */
    val requestToken: Long = 0L,
)

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun SmsNavHost(
    navController: NavHostController,
    isSmsRoleHeld: () -> Boolean,
    requestSmsRole: () -> Unit,
    initialConversationId: Long?,
    composeRequest: ComposeRequest?,
    roleHeldNow: Boolean,
) {
    val context = LocalContext.current
    // Resolved here, at the one place with a Composable context, then handed to
    // the list ViewModels. They format timestamps on a background dispatcher and
    // so cannot reach a resource themselves; without this the conversation lists
    // fall back to the hardcoded English "Yesterday" even on a Turkish device.
    val yesterdayLabel = stringResource(R.string.date_yesterday)
    val navigationScope = rememberCoroutineScope()
    val dataGraph = DataGraph.get(context)
    val repository = dataGraph.messageRepository
    // The conversation store, for the surfaces that work in whole conversations:
    // the inbox, the spam folder, the search list and the deep-link lookup.
    val conversationRepository = dataGraph.conversationRepository
    // One resolver for the whole app, so screens, notifications and the
    // compose picker all share the same contact cache.
    val contactNames = dataGraph.contactNames
    // Pull in the provider's history once the role is held. Runs on every entry
    // rather than once per process: the role can be granted after launch, and
    // messages also arrive while another app holds the role.
    LaunchedEffect(roleHeldNow) {
        if (roleHeldNow) {
            contactNames.preload()
            dataGraph.providerImport.importIfPossible()
        }
    }

    // A notification tap names a conversation id but not an address, so the
    // recipient is resolved from the stored row. Suspended because the query
    // hits Room; navigating with the wrong address would send to the wrong
    // person, so it waits for the real value.
    var pendingDeepLinkId by remember { mutableStateOf(initialConversationId) }
    var initialRecipient by remember { mutableStateOf<String?>(null) }

    // When onNewIntent delivers a new conversation id while the activity is
    // already created, initialConversationId changes but the remembered
    // pendingDeepLinkId does not. This effect propagates the new value.
    LaunchedEffect(initialConversationId) {
        if (initialConversationId != null) {
            pendingDeepLinkId = initialConversationId
        }
    }

    LaunchedEffect(pendingDeepLinkId) {
        initialRecipient = pendingDeepLinkId?.let { conversationRepository.recipientFor(it) }
    }

    // A SENDTO request is one-shot, like the notification deep link above.
    // Keying navigation straight on the request re-opens the composer every time
    // the conversations destination is re-entered, and a send pops back to
    // conversations: the composer would return holding the same recipient and
    // body. Adopting a request only while it differs from the last one served
    // keeps a single delivery from re-opening the composer on recomposition.
    // MainActivity gives every new intent a distinct token, so sharing the same
    // text twice still opens two composers instead of silently dropping one.
    var servedComposeRequest by remember { mutableStateOf<ComposeRequest?>(null) }
    var pendingComposeRequest by remember { mutableStateOf<ComposeRequest?>(null) }
    LaunchedEffect(composeRequest) {
        if (composeRequest != null && composeRequest != servedComposeRequest) {
            pendingComposeRequest = composeRequest
        }
    }

    // An incoming intent must be handled wherever the user currently is. These
    // effects live outside the NavHost so a notification tap or SENDTO received
    // on a thread, in spam, or in the composer is not held back until the user
    // happens to return to the inbox.
    // Deep link from a notification tap. Navigation is keyed on both the id and
    // the resolved address so a slow Room query cannot navigate twice, and so
    // the thread never opens with a blank recipient.
    LaunchedEffect(pendingDeepLinkId, initialRecipient) {
        val conversationId = pendingDeepLinkId
        val recipient = initialRecipient
        if (conversationId != null && recipient != null) {
            pendingDeepLinkId = null
            initialRecipient = null
            navController.navigate(Routes.thread(conversationId, recipient))
        }
    }

    // SENDTO from another app takes precedence over a notification deep link:
    // the caller asked for a composer, and honouring the tap instead would
    // silently drop the recipient they supplied. The request is cleared as it is
    // served, so returning here after a send does not re-open the composer.
    LaunchedEffect(pendingComposeRequest) {
        val request = pendingComposeRequest
        if (request != null) {
            servedComposeRequest = request
            pendingComposeRequest = null
            pendingDeepLinkId = null
            navController.navigate(Routes.COMPOSE)
        }
    }

    NavHost(navController = navController, startDestination = Routes.CONVERSATIONS) {
        composable(Routes.CONVERSATIONS) {
            val viewModel: ConversationsViewModel = viewModel(
                factory = ConversationsViewModel.factory(
                    conversationRepository,
                    isSmsRoleHeld,
                    contactNames,
                    // Reading a conversation - from the list or in the thread - is
                    // the moment its alert has served its purpose, so the batch
                    // actions dismiss the notifications along with the badges.
                    cancelNotification = { ids -> ids.forEach { cancelConversationNotification(context, it) } },
                    yesterdayLabel = yesterdayLabel,
                ),
            )
            ConversationsRoute(
                viewModel = viewModel,
                roleHeldNow = roleHeldNow,
                onOpenConversation = { row ->
                    navController.navigate(Routes.thread(row.id, row.address))
                },
                onRequestSmsRole = requestSmsRole,
                onResume = viewModel::resolveContactNames,
                onOpenSpam = { navController.navigate(Routes.SPAM) },
                onOpenDrafts = { navController.navigate(Routes.DRAFTS) },
                onOpenArchive = { navController.navigate(Routes.ARCHIVE) },
                onOpenSearch = { navController.navigate(Routes.SEARCH) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                // Reached from the app's own floating action button, so unlike the
                // SENDTO path below there is no request to seed and nothing to
                // mark as served: a repeat tap means another blank draft.
                onCompose = {
                    servedComposeRequest = null
                    navController.navigate(Routes.COMPOSE)
                },
            )

            LaunchedEffect(Unit) { viewModel.resolveContactNames() }
        }

        composable(Routes.COMPOSE) {
            // Seed from the request that was served rather than the raw
            // parameter, so the composer is populated even after a send has
            // already cleared the pending copy.
            val request = servedComposeRequest
            val viewModel: ComposeViewModel = viewModel(
                factory = ComposeViewModel.factory(
                    initialRecipient = request?.recipient.orEmpty(),
                    initialDraft = request?.body.orEmpty(),
                    autoSend = request?.autoSend == true,
                    isSmsRoleHeld = isSmsRoleHeld,
                    initialDraftId = request?.draftId,
                    persistDraft = { recipient, body, draftId ->
                        repository.saveDraftForRecipient(recipient, body, draftId)
                    },
                    send = { address, body ->
                        SendGraph.coordinator(context).send(address, body)
                    },
                ),
            )

            // Resolve the seeded recipients to contact names for display. Only
            // the names are registered: the addresses stay in the state and are
            // what gets sent.
            LaunchedEffect(request?.recipient) {
                request?.recipient
                    ?.split(',')
                    ?.map(String::trim)
                    ?.filter(String::isNotEmpty)
                    ?.forEach { address ->
                        contactNames.displayName(address)?.let { name ->
                            viewModel.registerRecipientName(address, name)
                        }
                    }
            }

            val contactLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.PickContact(),
            ) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                // The picker only hands back the number; look the name up so the
                // field shows the contact rather than the raw digits. Anything
                // already typed is committed first so it is not dropped.
                // Contact query runs on IO to avoid main-thread jank.
                navigationScope.launch(Dispatchers.IO) {
                    val number = queryContactPhoneNumber(context.contentResolver, uri)
                        ?: return@launch
                    navigationScope.launch {
                        viewModel.commitRecipientInput()
                        viewModel.addRecipient(number, contactNames.displayName(number))
                    }
                }
            }
            ComposeRoute(
                viewModel = viewModel,
                onBack = {
                    navigationScope.launch {
                        // Text is already saved on edit; this waits for the
                        // latest write before the ViewModel is popped. The
                        // ViewModel owns the draft id, so a row created by an
                        // earlier keystroke is reused here.
                        viewModel.flushDraft()
                        servedComposeRequest = null
                        // Pop one destination so the composer returns to
                        // whichever screen opened it — the thread, the drafts
                        // list or the inbox — rather than always jumping to the
                        // inbox and skipping the one underneath.
                        if (!navController.popBackStack()) {
                            navController.context.findActivity()?.finish()
                        }
                    }
                },
                onRequestSmsRole = requestSmsRole,
                onPickContact = { contactLauncher.launch(null) },
                isSmsRoleHeld = isSmsRoleHeld(),
            )
        }

        // The spam folder. Reads the same conversations as the inbox through a
        // different query, so marking as spam and restoring are one flag change
        // and neither list can hold a row the other still claims.
        composable(Routes.SPAM) {
            val viewModel: SpamViewModel = viewModel(
                factory = SpamViewModel.factory(
                    conversationRepository,
                    contactNames,
                    yesterdayLabel,
                    isSmsRoleHeld,
                ),
            )
            SpamRoute(
                viewModel = viewModel,
                onOpenConversation = { row ->
                    navController.navigate(Routes.thread(row.id, row.address))
                },
                onBack = { navController.popBackStack() },
                isReadOnly = !roleHeldNow,
            )
        }

        // The archive. Reads the same conversations as the inbox through a
        // different query, so archiving and restoring are one flag change
        // and neither list can hold a row the other still claims. Unlike
        // spam an archived conversation is ordinary mail: a new message
        // returns it to the inbox on its own.
        composable(Routes.ARCHIVE) {
            val viewModel: ArchiveViewModel = viewModel(
                factory = ArchiveViewModel.factory(
                    conversationRepository,
                    contactNames,
                    yesterdayLabel,
                    isSmsRoleHeld,
                ),
            )
            ArchiveRoute(
                viewModel = viewModel,
                onOpenConversation = { row ->
                    navController.navigate(Routes.thread(row.id, row.address))
                },
                onBack = { navController.popBackStack() },
                isReadOnly = !roleHeldNow,
            )
        }

        composable(Routes.DRAFTS) {
            val viewModel: DraftsViewModel = viewModel(
                factory = DraftsViewModel.factory(repository, contactNames, yesterdayLabel),
            )
            DraftsRoute(
                viewModel = viewModel,
                onOpenDraft = { row ->
                    servedComposeRequest = ComposeRequest(
                        recipient = row.address,
                        body = row.snippet,
                        draftId = row.id,
                    )
                    navController.navigate(Routes.COMPOSE)
                },
                onSendDraft = { row ->
                    // Same composer, but it sends on open: the row already
                    // showed the body, so a second tap to reach the same send
                    // button is one step too many.
                    servedComposeRequest = ComposeRequest(
                        recipient = row.address,
                        body = row.snippet,
                        draftId = row.id,
                        autoSend = true,
                    )
                    navController.navigate(Routes.COMPOSE)
                },
                onBack = { navController.popBackStack() },
            )
        }

        composable(Routes.SEARCH) {
            val viewModel: SearchViewModel = viewModel(
                factory = SearchViewModel.factory(repository, conversationRepository, contactNames::displayLabel, yesterdayLabel),
            )
            SearchRoute(
                viewModel = viewModel,
                onOpenConversation = { result ->
                    navController.navigate(Routes.thread(result.conversationId, result.address, result.messageId))
                },
                onBack = { navController.popBackStack() },
            )
        }

        composable(Routes.SETTINGS) {
            val viewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.factory(context),
            )
            SettingsRoute(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.THREAD,
            arguments = listOf(
                navArgument("conversationId") { type = NavType.LongType },
                navArgument("recipient") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("messageId") {
                    type = NavType.LongType
                    defaultValue = -1L
                },
            ),
        ) { entry ->
            val conversationId = entry.arguments?.getLong("conversationId") ?: 0L
            val recipient = entry.arguments?.getString("recipient").orEmpty()
            val messageId = entry.arguments?.getLong("messageId")?.takeIf { it != -1L }
            var threadContactName by remember(recipient) { mutableStateOf<String?>(null) }
            LaunchedEffect(recipient) {
                threadContactName = contactNames.displayLabel(recipient)
            }

            val viewModel: ThreadViewModel = viewModel(
                factory = ThreadViewModel.factory(
                    repository = repository,
                    conversationRepository = conversationRepository,
                    conversationId = conversationId,
                    recipient = recipient,
                    isSmsRoleHeld = isSmsRoleHeld,
                    send = { address, body ->
                        SendGraph.coordinator(context).send(address, body)
                    },
                    // Opening the thread is reading the message, so the alert
                    // goes away with the badge rather than contradicting the app.
                    cancelNotification = { cancelConversationNotification(context, conversationId) },
                ),
            )

            ThreadRoute(
                viewModel = viewModel,
                recipient = recipient,
                contactName = threadContactName,
                initialMessageId = messageId,
                resolveContactName = contactNames::displayName,
                roleHeldNow = roleHeldNow,
                onBack = { navController.popBackStack() },
                onRequestSmsRole = requestSmsRole,
                // Forward opens the composer with the body pre-filled and no
                // recipient, exactly as if the user had tapped "share to new
                // message" — the sender chooses who it goes to.
                onForward = { body ->
                    servedComposeRequest = ComposeRequest(recipient = "", body = body)
                    navController.navigate(Routes.COMPOSE)
                },
                // A number tapped inside a message opens the composer with that
                // number pre-filled and a blank body, so the user writes a fresh
                // message to it rather than continuing this thread.
                onMessageNumber = { number ->
                    servedComposeRequest = ComposeRequest(recipient = number, body = "")
                    navController.navigate(Routes.COMPOSE)
                },
            )
        }
    }
}

/** Reads the first phone number for a contact selected from the system picker. */
private fun queryContactPhoneNumber(
    resolver: android.content.ContentResolver,
    contactUri: Uri,
): String? {
    val contactId = runCatching { ContentUris.parseId(contactUri) }.getOrNull() ?: return null
    val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
    return runCatching {
        resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
            arrayOf(contactId.toString()),
            "${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC",
        )?.use { cursor ->
            val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            if (numberIndex >= 0 && cursor.moveToFirst() && !cursor.isNull(numberIndex)) {
                cursor.getString(numberIndex)
            } else {
                null
            }
        }
    }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}
