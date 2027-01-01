# First backup

[Home](../README.md) · [Privacy and deletion](../PRIVACY.md) · [Testing](TESTING.md)

## Before entering an app password

1. Use an Android 9 or later test device and a Gmail account you control. Keep the original messages and an independent copy. Pause other apps or phones writing to the same account.
2. In Gmail on the web, go to **Settings → See all settings → Forwarding and POP/IMAP**. Under **Folder size limits**, choose **Do not limit the number of messages in an IMAP folder**. Save changes. Under **Labels**, show **All Mail**, **Spam** and **Trash** in IMAP. See [Google’s IMAP settings guide](https://support.google.com/a/users/answer/11339703).

   | What you want to save | Gmail label |
   | --- | --- |
   | Texts, MMS and supported media | `SMS` |
   | Call history | `Call log` |

   **Existing archive** — Show the original labels in IMAP. Keep the exact spelling and spaces. If a previously populated label looks empty or disappears, check the account and label settings before continuing.

   **New archive** — Start with an empty mailbox or any amount of existing mail. You can [create the labels in Gmail](https://support.google.com/mail/answer/118708) or use the confirmation in the app after connecting. You only need labels for selected sources.

3. Verify that you can create a dedicated [Google app password](https://support.google.com/accounts/answer/185833?hl=en). This requires 2-Step Verification. Some accounts cannot use app passwords. This build has no alternative login. Never enter your usual Google password.
4. Open the [signed RC4 APK](https://github.com/chewjw1/message-archive/releases/download/v4.0.0-rc04/SMS-Archive-4.0.0-rc04.apk). If you downloaded the APK ZIP, extract it first. For a matching public installation through RC3, select **Update**. Stop if Android asks you to uninstall. Installations with a different application ID or certificate are separate. You can also [build from source](TESTING.md).

## Choose what leaves the phone

1. In **Settings → What to back up**, select only the sources you want to test. Start with one source and a small **Date range**. Android must allow SMS access for texts and media. Call history and contact names have separate permissions. If Android denies access, leave the affected source off. Never interpret an access failure as proof of an empty history.
2. Check **Settings → What to back up → Message filters**. **Balanced** skips common automated traffic and codes. **Complete** disables automatic filtering. **Custom** lets you choose rules. Filters can miss spam and exclude genuine messages. Check **Backup → Details → Backup checks → Skipped by filters** after a preview.
3. In **Backup → Connect Gmail**, enter the address and dedicated 16-character app password, then tap **Connect and check**. A preview reads Gmail. It does not save new messages to Gmail.
4. If Gmail labels are missing, choose **Check labels again** after making your existing labels visible. For a new archive, tap **Set up Gmail labels**. Verify the address and names, then tap **Create and check**. This creates only the listed labels. It grants no permission to upload messages. If interrupted, check which labels are visible before trying again. Turn off automatic backups before adding a new destination.
5. When prompted, choose **Scan Gmail** for a new index, or restore a compatible index first. A large mailbox can take a long time. Keep a reliable connection and power available. Completed pages are saved. Resume an interrupted check before assuming coverage is complete.
6. Under **Backup → Details**, inspect **Last check**. Confirm the account, source selection and date range before continuing.

### If Gmail reports an exact folder limit

Gmail can show only the newest [1,000, 2,000, 5,000 or 10,000 emails per folder](https://developers.google.com/workspace/gmail/api/reference/rest/v1/ImapSettings). At one of those counts, the app may be unable to distinguish a complete view from a limited one. Check the settings above, then retry. If limits are already off, wait for the affected count to change. Keep your index and originals. An `SMS` label with exactly 10,000 entries can still work when All Mail is larger.

## Write a small batch and verify it

1. Choose **Backup → More options → Try up to 10 items**. This writes real emails. Select MMS alone if you want the trial to include media.
2. In Gmail, open individual messages under `label:SMS` or `label:"Call log"`. Search the original message dates. Gmail can group emails into older threads. Check direction, participants, timestamps and the actual attachments.
3. Check the same range again. Confirmed items should not be proposed a second time. If they are, pause and keep the index and queue intact. Never clear storage to resolve a missing Gmail confirmation.
4. When the trial checks out, choose **Back up now** for the reviewed items. **Pause backup** keeps the queue. **Cancel backup** abandons the remaining plan. Neither action removes mail already written.

## Read the result

| Screen | Meaning | What to do |
| --- | --- | --- |
| Confirmed | The app has evidence of a Gmail copy for the upload. | Spot-check the contents and media. |
| Matched | An existing archive entry satisfied the comparison. Some older backups have only timing evidence. | Review historical overlap separately. |
| Awaiting Gmail | An upload may already have reached Gmail. | Tap the unconfirmed count and **Check Gmail** to verify the copy before retrying. |
| Skipped | The check left an item out or the backup could not confirm it. | Open the count to see the item type, time, reason and next step. Items such as oversized attachments may require a separate copy. |
| Skipped by filters | A local rule excluded an item. | Review samples before widening the date range. |

After an incomplete backup, tap **Check for new items** to check your selected date range again. The app checks Gmail first because a message can arrive even if the connection drops before Gmail confirms it. Keep your originals.

<figure>
  <img src="images/exceptions.png" width="275" alt="Backup finished with three skipped items and one awaiting Gmail. Tap See 4 unconfirmed items for details.">
  <figcaption>In this example, Gmail confirmed 12,396 of 12,400 items. Tap the count of four to see what happened to each one.</figcaption>
</figure>

## Find older messages

Choose **Browse → Scan Gmail** to build a searchable list. The scan is optional for backup. Tap a conversation to read it, or use the search bar to find a name, number or message. Tap **All years** to pick a year. **Search Gmail** looks beyond cached text.

Tap the photo icon beside **Conversations**, then **Received** to see what people sent you. Choose **Sent** for your own messages. **All** includes older mail with unknown direction. The choice stays active as you change media types. You can also filter within a chat.

The circular arrows refresh your index. Press and hold an icon to see its label. **Backup → Details → By year** shows dated archive evidence.

Open **Browse** on Wi-Fi to let the app check previously split group replies. Your saved number carries over. The check uses existing comparison data and requests missing Gmail headers. There’s no need to upload again. You can manage your own numbers under **Settings → Names and numbers**. Missing or conflicting participants may leave messages separate.

<figure>
  <img src="images/browse-compact-dark.png" width="275" alt="The first row is a group with five messages. Separate conversations appear below it.">
  <figcaption>Paired initials indicate a group. Individual conversations stay separate. Both examples use fictional data.</figcaption>
</figure>

**Settings → Help → Diagnostics → RCS diagnostics** reports what Android exposes. RCS shown as ordinary MMS cannot be reliably separated without an explicit marker. Compare known messages with your messaging app. A missing year can also mean incomplete coverage or unrecognized headers.

## Schedule, recover and disconnect

- After a successful check, open **Settings → Automatic backups**. Choose **Daily**, set **Start time** (initially 2 a.m. local time), then select **Enable automatic backups**. If Daily is already on, open the updated app once to apply the new time. Leave it enabled to keep your original start date.
- Automatic backups cover new items since you enabled them, subject to your filters. Android can delay the start. The phone needs an unmetered connection and enough battery. Daily batches can include up to 1,000 items. Slow uploads can finish in smaller batches. Additional batches run automatically unless something needs attention.
- Hourly handles up to 100 items per run. Weekly continues in batches of up to 100. Check **Next attempt** and **Last run** or open **Recent activity** for the latest 12 attempts and an eight-hour summary.
- **Settings → Offline access & photos** offers **Automatic**, **Unmetered only** and **Tap to load**. Optional preparation while charging on unmetered Wi-Fi starts off. Videos use network data when streamed.
- For a stopped run, check connectivity and **Details** first. Resume the saved queue. If the app reports uncertain mail, let it check for the existing copy. Stop if uncertainty persists. A second writer or deleting the index can cause duplicates.
- Under **Settings → Data & privacy → Backup index**, export with a separate password of at least 12 characters. Store the password separately. Restore only into an empty destination for the same Gmail account before the first full scan. Recheck Gmail afterward. This file excludes message bodies, media, passwords, coverage data, filter settings and approval to upload. It cannot migrate an active queue.
- To stop access, use **Settings → Gmail account → Disconnect Gmail** and revoke the app password in your Google account. See [data retention](../PRIVACY.md) before resetting anything.
