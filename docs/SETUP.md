# First backup

[Home](../README.md) · [Privacy and deletion](../PRIVACY.md) · [Testing](TESTING.md)

## Before entering an app password

1. Use an Android 9 or later test device and a Gmail account you control. Keep the original messages and an independent copy. Pause other apps or phones writing to the same account.
2. In Gmail on the web, check the labels and IMAP settings. Make **All Mail**, **Spam**, **Trash** and the selected archive labels visible to IMAP. Turn off folder size limits. The app will not create or rename labels.

   | Selection | Required existing mail |
   | --- | --- |
   | Any backup or coverage check | More than 10,000 messages in All Mail |
   | SMS or MMS | More than 10,000 messages under the exact label `SMS` |
   | Calls | At least one entry under the exact label `Call log` |

   The app also checks that the mailbox contains enough recognizable backup headers. A large unrelated folder will not substitute for a backup. If your archive is smaller, stop here. Do not pad the folder or remove safety checks.
3. Verify that you can create a dedicated [Google app password](https://support.google.com/accounts/answer/185833?hl=en). This requires 2-Step Verification. Some accounts cannot use app passwords. This build has no alternative login. Never enter your usual Google password.
4. [Build and install](TESTING.md) from a reviewed checkout. A debug APK is for a test device. Different app IDs and different signing keys do not share private storage. Installing this beta leaves an older app in place with its own saved work.

## Choose what leaves the phone

1. In **Settings → What to back up**, select only the sources you want to test. Start with one source and a small **Date range**. Android must allow SMS access for texts and media. Call history and contact names have separate permissions. If Android denies access, leave the affected source off. Never interpret an access failure as proof of an empty history.
2. Check **Settings → Message filters**. **Balanced** skips common automated traffic and codes. **Complete** disables automatic filtering. **Custom** lets you choose rules. Filters can miss spam and exclude genuine messages. Check **Backup → Details → Backup checks → Skipped by filters** after a preview.
3. In **Backup → Connect Gmail**, enter the address and dedicated 16-character app password, then tap **Connect and check**. A preview reads Gmail. It does not save new messages to Gmail.
4. When prompted, choose **Scan Gmail** for a new index, or restore a compatible index first. A large mailbox can take a long time. Keep a reliable connection and power available. Completed pages are saved. Resume an interrupted check before assuming coverage is complete.
5. Under **Backup → Details**, inspect **Last check**. Confirm the account, source selection and date range before continuing.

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
| Review | A conflict or missing confirmation remains. | Open **Details → Backup checks**. Check Gmail before retrying. |
| Skipped by filters | A local rule excluded an item. | Review samples before widening the date range. |

“Checked” measures progress through a plan. A finished run can still have items to review. Do not use aggregate counts as permission to delete the originals.

## Find older messages

Use **Browse** to find a person or group. Tap **All years** before or after choosing a conversation. **Media** separates photos, videos and other files. Search locally first, then choose **Search Gmail** to look beyond cached text. **Backup → Details → By year** shows dated archive evidence. Older Gmail-only records can appear even if they are absent on this phone.

**Settings → Advanced tools → RCS diagnostics** reports what Android exposes. RCS shown as ordinary MMS cannot be reliably separated without an explicit marker. Compare known messages with your messaging app. A missing year can also mean incomplete coverage or unrecognized headers.

## Schedule, recover and disconnect

- After a successful check, use **Settings → Automatic backups → Frequency**. Pick hourly, daily or weekly and select **Enable automatic backups**. The default interval is daily. Android chooses the actual time. Check **Recent activity** for the outcome. Each scheduled pass handles up to 100 items.
- **Settings → Photo previews** offers **Automatic**, **Unmetered only** and **Tap to load**. Optional preparation while charging on unmetered Wi-Fi starts off. Videos use network data when streamed.
- For a stopped run, check connectivity and **Details** first. Resume the saved queue. If the app reports uncertain mail, let it check for the existing copy. Stop if uncertainty persists. A second writer or deleting the index can cause duplicates.
- Under **Settings → Advanced tools → Backup index**, export with a separate password of at least 12 characters. Store the password separately. Restore only into an empty destination for the same Gmail account before the first full scan. Recheck Gmail afterward. This file excludes message bodies, media, passwords, coverage data, filter settings and approval to upload. It cannot migrate an active queue.
- To stop access, use **Settings → Gmail account → Disconnect Gmail** and revoke the app password in your Google account. See [data retention](../PRIVACY.md) before resetting anything.
