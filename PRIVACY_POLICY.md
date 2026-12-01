# Privacy Policy

**Ant SMS**  
Effective date: December 1, 2026

Ant SMS is an Android SMS client developed by Muhammet Andiç. This policy describes the data the app accesses and what happens to it.

## Data the app accesses

- **SMS messages:** When Ant SMS is the device's default SMS app, it reads received and sent messages and can send SMS messages at your request. Message content, phone numbers, timestamps, and delivery status are stored in the app's local database. The app may also read and update the Android SMS provider so messages remain available to the device's messaging system.
- **Contacts:** The app reads contact names and phone numbers to label conversations. Contact data is used on the device and is not uploaded by the app.
- **Phone and SIM information:** The app reads active SIM subscription details to let you choose which SIM sends a message. It does not upload this information.
- **App settings and drafts:** Settings, blocked numbers, conversation filing, and drafts are stored locally. Drafts and conversation filing records are included in backup only when you enable Google Drive backup.

## Local storage and sharing

Ant SMS has no developer-operated backend. It does not include advertising or analytics SDKs. SMS history, contacts, SIM details, and settings are not sent to the developer.

The app uses Android's SMS provider for messaging. Your mobile carrier processes SMS messages you send and receive under its own terms and privacy practices.

## Optional Google Drive backup

Drive backup is off unless you enable it and authorize Google Drive. If enabled, Ant SMS uploads a compressed snapshot of messages and conversation filing records to the app's private `appDataFolder` in your Google Account. The snapshot includes message content, sender or recipient phone numbers, and message timestamps. The backup is not encrypted by Ant SMS. Google processes and stores it under Google's terms and privacy policy. The app uses HTTPS to communicate with Google Drive.

You can turn backup off in Ant SMS and revoke the app's Drive access in your Google Account. Turning backup off stops future syncs; it does not remove snapshots already uploaded. Message deletions are not propagated to backups. Manage or remove app data through Google Account controls where available.

## Retention and deletion

The app keeps its local message records, drafts, blocked numbers, and settings until you delete them in the app or remove the app's data from Android settings. The Android SMS provider maintains its own message records; deleting an Ant SMS local record may also update the provider while Ant SMS is the default SMS app.

Ant SMS does not create a developer account and does not hold a separate account that can be deleted. Google Drive copies are retained in your Google Account until you remove them using available Google Account controls. Disabling backup does not delete existing copies.

## Security

Local app data is stored in Android's app-private storage. Drive requests use HTTPS and Google's authorization flow. Drive backup files are not encrypted by Ant SMS, so anyone with access to your Google Account or the app's authorized Drive data may be able to access their contents.

## Children's privacy

Ant SMS is a general-purpose SMS client and is not designed for children under 13. It does not knowingly collect children's personal data for the developer.

## Changes and contact

This policy may be updated when the app's data practices change. The current project and its issue tracker are available at [github.com/muhammetandic/sms-app](https://github.com/muhammetandic/sms-app). Use the repository's Issues page for privacy questions.
