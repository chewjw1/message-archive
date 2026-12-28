# How a backup works

The implementation is in [the Android service package](../app/src/main/java/sms/backup/plus/service). The Java namespace remains compatible with the upstream source. The Android application ID identifies the installed app and its local storage.

## From a phone record to Gmail

1. **Select and filter.** `Device` and the phone readers enumerate permitted rows. `MessageFilter` applies the selected rules before upload. A permission failure must not be treated as empty history.
2. **Index.** `Mailbox` examines Gmail labels and scans selected headers using non-marking reads. `Index` records comparison evidence and per-folder checkpoints. Reuse requires a consistent mailbox identity and checkpoint. A changed folder or inconsistent response can require a fresh check.
3. **Preview.** `Engine` and `PlanPage` prepare a scoped set of candidate identities. A preview is distinct from write authorization. A changed phone row or scope can invalidate approval. Manual and scheduled work have separate approval rules.
4. **Reserve, then append.** The uploader records a local reservation before sending an IMAP APPEND to the existing archive label. A timeout after the server accepted mail is an uncertain outcome. It cannot be retried as if the upload definitely failed.
5. **Confirm.** Read the assigned Gmail UID and expected backup headers back. A matching receipt supports a confirmation. Missing evidence stays pending for reconciliation. The app can reduce parallelism when the connection slows or Gmail limits requests.
6. **Resume.** `Backfill` and `BackfillJob` keep the manual queue and progress. `AutoSchedule` and `ArchiveWorker` handle optional periodic runs. Manual work has priority. The local queue is meaningful only in its original installation.

## Why a count is not proof

A matching key supplies stronger evidence than a historical timestamp. Some older records lack a modern key. Two different messages can fall in one timestamp slot. A possible collision may be held to avoid an extra copy. The app makes no global exactly-once guarantee across independent phones, deleted mail or lost local state. Compare individual messages and attachments before making any destructive decision.

## Browsing is separate from uploading

`InventoryRun` and `Catalog` maintain dated coverage. A draft scan is kept separate from published results. `History`, `HistoryMail` and the conversation browser use local metadata and fetch details on demand. `GroupSweep` looks for missing participant information. Incomplete evidence can keep replies separate to avoid merging unrelated groups. `PreviewCache` stores bounded thumbnails. `RecoveryCheck` evaluates archive evidence without inserting messages into Android.

The [index export](SETUP.md) can transfer comparison evidence to a compatible empty installation. It does not transfer the coverage catalog, user settings or permission to upload.
