package com.anttech.smsapp.sms.receive

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/** Durable adapter between the SMS_DELIVER broadcast and the receive handler. */
class SmsReceiveWork(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val fileName = inputData.getString(KEY_PARTS_FILE) ?: return Result.failure()
        return processFile(applicationContext, fileName)
    }

    companion object {
        private const val KEY_PARTS_FILE = "parts_file"
        private const val DIRECTORY = "sms-incoming"
        private const val UNIQUE_WORK = "incoming-sms"

        /** Handles one queued batch, separated from WorkManager for direct tests. */
        internal suspend fun processFile(context: Context, fileName: String): Result {
            val directory = File(context.filesDir, DIRECTORY)
            val file = File(directory, fileName)
            if (!file.canonicalPath.startsWith(directory.canonicalPath + File.separator)) {
                Log.e(LogTags.RECEIVE, "Refused SMS queue file outside the app directory")
                return Result.failure()
            }
            if (!file.isFile) {
                Log.e(LogTags.RECEIVE, "SMS queue file is missing: $fileName")
                return Result.failure()
            }

            // A corrupt queue file will never parse, however often WorkManager
            // retries it. Worse, retrying holds the APPEND_OR_REPLACE chain open
            // and blocks every later batch behind one bad file. Parsing is
            // separated so only store failures retry; a truncated file is dropped.
            val parts = try {
                readParts(file)
            } catch (unreadable: Exception) {
                Log.e(LogTags.RECEIVE, "Discarding corrupt SMS queue file: $fileName", unreadable)
                file.delete()
                return Result.failure()
            }

            return try {
                SmsReceiveWorker.handle(context, parts)
                file.delete()
                Result.success()
            } catch (throwable: Throwable) {
                Log.e(LogTags.RECEIVE, "Failed to handle queued incoming SMS", throwable)
                Result.retry()
            }
        }

        fun enqueue(context: Context, parts: List<SmsPart>): Boolean = runCatching {
            val appContext = context.applicationContext
            val directory = File(appContext.filesDir, DIRECTORY).apply { mkdirs() }
            val file = File(directory, "${UUID.randomUUID()}.sms")
            writeParts(file, parts)
            WorkManager.getInstance(appContext).enqueueUniqueWork(
                UNIQUE_WORK,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<SmsReceiveWork>()
                    .setInputData(workDataOf(KEY_PARTS_FILE to file.name))
                    .build(),
            )
        }.onFailure { throwable ->
            Log.e(LogTags.RECEIVE, "Could not persist incoming SMS", throwable)
        }.isSuccess

        private fun writeParts(file: File, parts: List<SmsPart>) {
            DataOutputStream(FileOutputStream(file)).use { output ->
                output.writeInt(parts.size)
                parts.forEach { part ->
                    output.writeUTF(part.originatingAddress)
                    output.writeUTF(part.messageBody)
                    output.writeLong(part.timestampMillis)
                }
            }
        }

        private fun readParts(file: File): List<SmsPart> =
            DataInputStream(FileInputStream(file)).use { input ->
                val count = input.readInt()
                // A corrupt queue file with a huge or negative integer would throw
                // OutOfMemoryError or NegativeArraySizeException when allocating the
                // list. Cap at a realistic maximum (20 parts) and reject negative.
                require(count in 1..20) { "Invalid part count in queue file: $count" }
                List(count) {
                    SmsPart(
                        originatingAddress = input.readUTF(),
                        messageBody = input.readUTF(),
                        timestampMillis = input.readLong(),
                    )
                }
            }
    }
}
