# Privacy in SMS Archive 4.0

[Home](README.md) · [Setup](docs/SETUP.md) · [Security reporting](SECURITY.md)

## What leaves the device

The app connects directly to Gmail over IMAP with TLS and server identity checks. There is no project-operated mail relay, advertising SDK or analytics service in this build. Google can process the data you put in your Gmail account. Anyone with access to the mailbox may be able to read or download it. The app provides no end-to-end encryption of archived mail.

- A mailbox check lists folders and reads selected headers in All Mail, Spam and Trash. This can cover **unrelated mail**, including sender and recipient headers. The index keeps evidence for archive comparisons and progress through the mailbox. A preview does not append mail.
- For a new archive, **Set up Gmail labels → Create and check** can create the missing `SMS` or `Call log` labels you approve. Ordinary previews and scheduled tasks cannot create labels. If setup stops partway, any label already created stays in Gmail.
- Approved backups add readable messages under existing Gmail labels. Depending on the selected sources, these can contain texts, phone numbers, names, times, direction, participant lists, photos, video, audio, other files, call types and durations. Call records contain metadata, not recordings.
- Filters run locally. An unrecognized code, private attachment or sensitive conversation can still be uploaded. Review sample results and your source choices.
- Browsing can fetch additional headers, message bodies and attachments. Gmail searches transmit search terms. Grouping and optional preview preparation can make background requests. Choosing **Tap to load** reduces automatic image retrieval. Streaming video still transfers data.

### Optional Ko-fi link

Opening Help makes no request to Ko-fi. Choosing **Settings → Buy me a coffee on Ko-fi → Open Ko-fi** hands the public page address to your browser. SMS Archive includes no message data, Gmail details, identifiers or tracking parameters in the link. Ko-fi and its payment providers handle the visit and any payment outside the app.

## Android access

| Access | Purpose |
| --- | --- |
| SMS | Read messages and MMS attachments visible to Android. Some protected conversations may be unavailable. |
| Call history | Read call records when that source is selected. |
| Contacts | Optionally associate names with numbers. Names may appear in the resulting mail. |
| Internet and network state | Connect to Gmail and apply network preferences. |
| Notifications, background jobs, boot events, wake locks and foreground data sync | Show progress, schedule permitted work and resume eligible tasks. |

The app does not need the default SMS role to write messages. It has no SMS send, SMS write or call-log write permission. The manifest disables Android app backup and requests exclusion from device transfers. Device vendors can differ.

## What remains on the phone

- Your Gmail address and preferences are local. A dedicated Google app password is encrypted using Android Keystore. It grants broad access. Keep it out of support reports and use a unique one for this app.
- The Gmail index, archive metadata, dates, names, matching fingerprints, activity history, filters and unfinished work live in app-private storage. These records can reveal who contacted whom and when. **The database as a whole is not encrypted by this app.** Device security matters. There is no additional biometric lock.
- Offline message text and cached previews use separate encryption. The preview cache is bounded to 256 MiB and 8,192 entries and can be reclaimed by Android. Working copies of mail and media may exist temporarily in private storage during processing. The app cleans up staged mail on completion and at startup.
- An encrypted index export is an additional copy wherever you save it. It includes sensitive metadata and pending records. Protect the export and its separate password. It cannot replace your messages.

## Stop access or remove data

1. Pause active work and disable automatic backups. Use **Settings → Gmail account → Disconnect Gmail**. This removes the saved credential and stops scheduled backups. Local history and duplicate evidence can remain.
2. [Revoke the app password at Google](https://myaccount.google.com/apppasswords). Disconnecting locally does not revoke it at Google.
3. To remove the local archive, finish or cancel pending work and select **Settings → Data & privacy → Delete all local data**. This affects every account in this installation, including filters, history and duplicate evidence. You will need to check Gmail again.
4. Delete exported files separately. Copies in Gmail and original messages on the phone remain. Deleting a Gmail copy during an active backup can make later comparisons ambiguous.

## Screenshots and saved conversations

You can capture the list of conversations, backup results, settings and diagnostics. These screens may show names, phone numbers, types of messages, search terms and account information. Check them before sharing. Android is asked to block screenshots on open conversations, message excerpts and media.

Browse keeps recently shown texts and thumbnails in memory until you leave the screen or change accounts. **Settings → Offline access & photos → Save viewed texts** retains up to 2,000 recently viewed short texts in encrypted storage. Turn it off and confirm to clear those copies. To regroup replies, Browse can reuse an exact match in a saved phone comparison or request selected address and thread headers from Gmail. It stores participant lists encrypted on this device. Grouping does not change Gmail or the phone's messages.

Diagnostic reports are intended for local review. Do not post your mailbox contents, log files, index, phone numbers or private screenshots in a public issue.
