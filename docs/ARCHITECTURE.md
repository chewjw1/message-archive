# How a backup works

The implementation is in [the Android service package](../app/src/main/java/sms/backup/plus/service). The Java namespace remains compatible with the upstream source. The Android application ID identifies the installed app and its local storage.

## From a phone record to Gmail

1. **Select and filter.** `Device` and the phone readers enumerate permitted rows. `MessageFilter` applies the selected rules before upload. A permission failure must not be treated as empty history.
2. **Index.** `Mailbox` examines Gmail labels and scans selected headers using non-marking reads. `Index` records comparison evidence and per-folder checkpoints. Reuse requires a consistent mailbox identity and checkpoint. A changed folder or inconsistent response can require a fresh check.
3. **Preview.** `Engine` and `PlanPage` prepare a scoped set of candidate identities. A preview is distinct from write authorization. A changed phone row or scope can invalidate approval. Manual and scheduled work have separate approval rules.
4. **Reserve, then append.** The uploader records a local reservation before sending an IMAP APPEND to the existing archive label. A timeout after the server accepted mail is an uncertain outcome. It cannot be retried as if the upload definitely failed.
5. **Confirm.** Read the assigned Gmail UID and expected backup headers back. A matching receipt supports a confirmation. Missing evidence stays pending for reconciliation. The app can reduce parallelism when the connection slows or Gmail limits requests.
6. **Resume.** `Backfill` and `BackfillJob` keep the manual queue and progress. `AutoSchedule` and `ArchiveWorker` handle optional periodic runs. Manual work has priority. The local queue is meaningful only in its original installation.

## First scan and label setup

A normal preview lists Gmail folders and never creates them. A missing destination can produce a setup offer. The separate confirmation is bound to the current credentials, source selection and exact set of missing labels. Setup lists folders again before creating anything, checks the live consent before each operation and verifies the resulting labels. Automatic work, retries and upload workers cannot create labels.

Both inventory and backup checks use Gmail’s special-use folder names, stable UID metadata and [documented folder limits](https://developers.google.com/workspace/gmail/api/reference/rest/v1/ImapSettings). A matching All Mail limit or an unresolved Spam or Trash limit stops the check. A selected label larger than All Mail or too few recognizable backup headers also stops the check. A label can itself match a smaller limit when All Mail exceeds it.

The index distinguishes an absent checkpoint from a completed empty scan. After explicit scan approval and successful checks of All Mail, Spam and Trash, an empty All Mail checkpoint records the folder identity, UIDVALIDITY and zero position. New mail starts at position one. A new mailbox generation needs a fresh check. The local populated-label guard is separate from the portable index and prevents silently treating a known destination as a fresh one.

## Why a count is not proof

A matching key supplies stronger evidence than a historical timestamp. Some older records lack a modern key. Two different messages can fall in one timestamp slot. A possible collision may be held to avoid an extra copy. The app makes no global exactly-once guarantee across independent phones, deleted mail or lost local state. Compare individual messages and attachments before making any destructive decision.

## Browsing is separate from uploading

`InventoryRun` and `Catalog` maintain dated coverage. A draft scan is kept separate from published results. `History`, `HistoryMail` and the conversation browser use local metadata and fetch details on demand. `GroupSweep` looks for missing participant information. Incomplete evidence can keep replies separate to avoid merging unrelated groups. `PreviewCache` stores bounded thumbnails. `RecoveryCheck` evaluates archive evidence without inserting messages into Android.

The conversation index normalizes phone numbers and matches sorted participant sets. The parser checks address roles against the mail addresses and rejects incomplete or conflicting roles. A reference with an installation identifier and matching Android thread number can corroborate a complete group envelope. A thread number alone cannot join messages. If the owner remains unknown, incoming replies stay separate from sent messages until an owner number resolves them.

Visible one-message groups are checked independently of any background checkpoint. A saved, exact phone comparison can supply the participant list offline. Other repairs use bounded read-only header queries with immutable Gmail IDs. New roster evidence, group totals, and the cursor of a background sweep are committed transactionally. Source identities, upload keys and receipt matching stay unchanged.

The home summary separates the upload plan from the preceding scan. Status details compare planned rows against receipts and page through saved exceptions without reading bodies or issuing uploads. A pending upload is never presumed lost. Short message reads use bounded IMAP requests with identity checks. Only short, complete texts are reused in memory.

The [index export](SETUP.md) can transfer comparison evidence to a compatible empty installation. It does not transfer the coverage catalog, user settings or permission to upload.
