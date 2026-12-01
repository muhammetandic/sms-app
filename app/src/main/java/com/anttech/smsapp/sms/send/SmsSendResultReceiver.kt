package com.anttech.smsapp.sms.send

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.anttech.smsapp.sms.receive.LogTags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives per-part send results and delivery reports for outgoing messages.
 *
 * Declared in the manifest because the platform delivers these to the sending
 * app even when it was not running when the result arrived; a runtime-registered
 * receiver would miss them.
 *
 * The result *action* is `android.intent.action.VIEW` for sent and
 * `android.intent.action.DIAL` for delivery. `SmsManager.RESULT_SENT_ACTION` and
 * `RESULT_DELIVERY_ACTION` were removed from the public SDK, and the platform
 * sends these exact strings for the pending intents it is given, so they are
 * declared here rather than referenced.
 */
class SmsSendResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra(EXTRA_KIND) ?: return

        val appContext = context.applicationContext
        val token = intent.getLongExtra(EXTRA_TOKEN, -1L)
        val rowId = intent.getLongExtra(EXTRA_ROW_ID, -1L)
        if (token < 0 || rowId < 0) {
            Log.w(LogTags.SEND, "Ignoring send result with missing extras")
            return
        }

        val coordinator = SendGraph.coordinator(appContext)
        // The coordinator routes results through a Mutex and launches suspend
        // persistence work. Without goAsync the broadcast returns immediately and
        // the process can be frozen or killed before the DB write or failure
        // notification executes. Robolectric does not implement goAsync, so it
        // is guarded with runCatching like NotificationActionReceiver.
        val pending = runCatching { goAsync() }.getOrNull()

        scope.launch {
            try {
                when (kind) {
                    KIND_SENT -> {
                        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
                        val code = resultCode
                        Log.d(LogTags.SEND, "Part $partIndex of row $rowId reported code $code")
                        coordinator.onPartResult(token, rowId, partIndex, code)
                    }

                    KIND_DELIVERED -> {
                        Log.d(LogTags.SEND, "Row $rowId reported delivery")
                        coordinator.onDelivered(token, rowId)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(LogTags.SEND, "Failed to handle send result $kind for row $rowId", error)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        const val EXTRA_KIND = "com.anttech.smsapp.extra.KIND"
        const val EXTRA_TOKEN = "com.anttech.smsapp.extra.TOKEN"
        const val EXTRA_ROW_ID = "com.anttech.smsapp.extra.ROW_ID"
        const val EXTRA_PART_INDEX = "com.anttech.smsapp.extra.PART_INDEX"

        const val KIND_SENT = "sent"
        const val KIND_DELIVERED = "delivered"

        /**
         * Process-wide, mirroring [com.anttech.smsapp.sms.receive.SmsReceiveWorker]:
         * a broadcast can arrive while the process is being torn down, and a
         * fresh scope per callback would be cancelled with it.
         */
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun sentIntent(context: Context, token: Long, rowId: Long, partIndex: Int): Intent =
            Intent(context, SmsSendResultReceiver::class.java)
                .putExtra(EXTRA_KIND, KIND_SENT)
                .putExtra(EXTRA_TOKEN, token)
                .putExtra(EXTRA_ROW_ID, rowId)
                .putExtra(EXTRA_PART_INDEX, partIndex)

        fun deliveryIntent(context: Context, token: Long, rowId: Long): Intent =
            Intent(context, SmsSendResultReceiver::class.java)
                .putExtra(EXTRA_KIND, KIND_DELIVERED)
                .putExtra(EXTRA_TOKEN, token)
                .putExtra(EXTRA_ROW_ID, rowId)
    }
}