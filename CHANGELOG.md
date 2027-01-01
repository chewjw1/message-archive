# Changes

## 4.0.0-rc04

- Choose **Received**, **Sent** or **All** in the full gallery or a conversation. Direction follows each message, including group replies. Older items with no direction appear only in **All**.
- Daily backups target a local time, initially 2 a.m. Adjust **Start time** in **Settings → Automatic backups**. Updating preserves the original start date, selected sources and backup history. Automatic backup stays off if it was off.
- Raise the daily batch size from 100 to 1,000. Slow connections can trigger smaller batches. The app checks outstanding uploads before continuing and keeps uncertain items for review. Hourly and weekly limits stay at 100 per batch.

## 4.0.0-rc03

- Browse puts search and the year picker on one line, moves media and refresh into the title bar, and replaces repeated phone numbers with contact initials and group icons.
- Recheck visible split replies even when a previous pass finished or a background job is looking through older messages. Reuse exact saved phone comparisons where possible. Otherwise request selected Gmail headers and verify the recipients. A thin progress bar appears during the check.
- Leave the owner number setting in Settings. Remove the troubleshooting prompt from Browse and the owner reminder inside conversations.

## 4.0.0-rc02

- The home screen shows how many items Gmail confirmed and how many remain. Tap the unconfirmed count to see types, dates, reasons and next steps. Items awaiting a receipt are never automatically resent on that basis.
- Browse groups MMS and RCS replies by their complete set of participants, regardless of sender or order. A local repair pass can group old replies. **Group replies split? → My numbers** can match incoming replies to outgoing ones.
- The grouping change only affects how Browse displays the archive. Unknown or conflicting recipients can still leave replies separate.

## 4.0.0-rc01

- Backup guides setup and duplicate checks. Browse has its own optional Gmail scan and Refresh button.
- Settings groups filters and dates with the selected sources. Automatic backups show the next eligible attempt and the last run. The voluntary Ko-fi link appears in Settings and requires confirmation.
- Short messages load in batches. Browse reuses text and photo previews during a session. Encrypted offline saving is optional.
- Screenshots work on setup, the chat list, status and diagnostics. Open conversations, excerpts and media request screenshot protection.

## 4.0.0-beta02

- Start with an empty Gmail account or a small archive. Create missing labels only after confirming the account and exact label names. Routine checks remain read-only.
- Remember a completed empty scan so a first upload can proceed after approval. Stop on ambiguous IMAP limits, unexpected empty destinations, broken header pages or unstable folder identifiers.
- See an eight-hour summary in **Settings → Automatic backups → Recent activity**. It uses the existing 12-attempt local history.
- Exercise lost first confirmations, an eight-hour simulated interruption, queue reopening, label consent and duplicate checks. [Overnight testing on physical phones](docs/TESTING.md) is still open.

## 4.0.0-beta01

First source beta of SMS Archive. This independent fork targets existing large SMS Backup+ archives in Gmail. Its application ID and signing process are separate from earlier private installations.

- Review missing items before uploading, try a small batch, resume a queue and schedule hourly, daily or weekly checks.
- Separate confirmed uploads, existing matches and cases needing review. Explain the minimum archive size and the risk of two backup apps writing to one account before sign-in.
- Search conversations across years, group supported SMS and MMS together, filter media and inspect historic coverage. Recovery checks remain read-only.
- Keep credential handling, encrypted preview caching, filtering, automatic work and data deletion controls documented in [Privacy](PRIVACY.md).
- Update RecyclerView, WorkManager and concurrent futures. Remove unused upstream resources, embedded service configuration and private signing steps. Add automated build, lint and snapshot checks.

The project derives from [SMS Backup+ 1.6.0-BETA9](https://github.com/jberkel/sms-backup-plus/tree/fd33c3209c80598632d0323237fc86fa4ffea710) via an earlier private development series. Historical identifiers in classes, tests and file notices preserve that lineage. The new app uses its own UI, Gmail comparison engine, durable queue, coverage catalog, browser, scheduling and privacy controls. See [NOTICE](NOTICE) and [LICENSE](LICENSE).
