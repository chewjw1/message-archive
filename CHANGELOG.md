# Changes

## Unreleased

- **Settings → Help → Buy me a coffee** opens an optional Ko-fi link after confirmation. All features remain free.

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
