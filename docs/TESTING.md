# Build, test and release

[Setup](SETUP.md) · [Architecture](ARCHITECTURE.md) · [Security](../SECURITY.md)

## Reproduce the build

Use JDK 17, Python 3.9 or later, Android SDK Platform 35, Android Build Tools 34.0.0 and 35.0.0, and platform-tools for device installation. Set `ANDROID_HOME` or use an untracked `local.properties` with `sdk.dir`. Use the included Gradle 8.7 wrapper. The distribution checksum is pinned in the wrapper properties. The first build downloads artifacts from Google Maven, Maven Central, JitPack and Gradle. Robolectric also downloads Android runtimes. On GitHub, the workflow checks the SHA-256 hashes of the Android 10 and 15 test runtimes from Google’s Maven Central mirror or Maven Central before using them. If both sources are unavailable, the job stops before running tests.

On Linux or macOS, run the following from the repository root.

```sh
./gradlew --version
python3 tools/check-release.py --staged
./tools/test-android.sh
```

The source check reads the Git index, including tracked files in a clean clone. For a downloaded source ZIP, run `python3 tools/check-release.py /path/to/source.zip` instead. On Windows use a Bash environment or run the Gradle tasks in [the script](../tools/test-android.sh) with `gradlew.bat`.

| Build | ID | Use |
| --- | --- | --- |
| Debug | `org.smsarchive.android.debug` | Locally debug-signed. Install only on a test device. |
| Release | `org.smsarchive.android` | Unsigned. No release keystore or credentials required to compile. |

Install a local debug build with Android platform-tools and a test device you control.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

If a signature mismatch occurs, stop. Do not uninstall an older app or clear its storage to make the test work. A fresh package cannot access that other app’s data.

## Automated coverage

The [workflow](../.github/workflows/android.yml) checks the tracked snapshot, Android permissions and local privacy rules. It builds both variants, runs release lint and runs the JVM suite. The result checker rejects skipped, missing or failing tests and unexpected package IDs. Configured lint exclusions remain visible in [app/lint.xml](../app/lint.xml). Passing these checks does not establish device reliability or verify Gmail delivery.

The tests use local databases, scripted IMAP, simulated Android providers and invented contacts. No Google password, personal device or production mailbox belongs in CI.

| Focus | Examples in the test suite |
| --- | --- |
| Upgrade and resume | `Upgrade312Test`, `Backfill36Test`, `IndexCopyTest` |
| First backup, label consent and interrupted first upload | `SmallArchiveTest`, `LabelSetupTest` |
| Mailbox limits and receipts | `WireTest`, `Mailbox382Test`, `Integrity38Test` |
| Interruptions and schedules | `Reliability318Test`, `Schedule318Test`, `Scheduled319Test`, `Pipeline382Test` |
| Account boundaries and caches | `Privacy315Test`, `Privacy318Test`, `PublicReadinessProbeTest` |
| Browse, filters and completion UI | `History313Test`, `Media3172Test`, `FilterFlowTest`, `Design38Test` |

## RC4 checks

- Install over RC3 with Daily enabled. Open the app once. Check the original source selection, the 2 a.m. local target and the next attempt. Change **Start time** and check that there is still only one schedule. Repeat with automatic backups disabled and confirm they stay off.
- The simulated Gmail tests use a 1,007-item queue, an interrupted batch and a slow connection. For a phone test, use the overnight procedure below with **Daily** and a start time inside the test window. Compare each confirmed copy with the originals and check the next local start after the last batch.
- Open **Browse → Media**, choose **Received**, scroll several pages and switch to videos. Compare with **Sent** and **All**. Repeat for a group and a single year. Check that unclassified directions appear only in **All**.

## Overnight device check

Use a spare phone, a dedicated test mailbox and synthetic messages. Leave other backup apps for the account paused. Keep any exported test results private.

1. Start with an empty archive. Cancel label creation once and check Gmail. Approve only the missing labels and run the initial scan. Confirm Gmail contains no new messages until you approve a backup.
2. Back up a known sample, check each Gmail copy and repeat the scan twice. In **Settings → Automatic backups**, select **Hourly** and enable it. Record the start time. Scheduled backups consider new items, so add distinct test texts and media after enabling.
3. Leave the phone on unmetered Wi-Fi with sufficient battery and the screen off. Interrupt the network during one attempt, restore it, then reboot and unlock the phone. Leave the app closed for the remainder of an eight-hour window.
4. Open **Settings → Automatic backups → Recent activity**. The first section summarizes attempts started in the past eight hours, bounded to the latest 12. Review individual timestamps and any gaps. Android can defer scheduled work. Zero attempts is inconclusive.
5. Independently reconcile each test item with Gmail, including attachments and any uncertain uploads. Repeat the comparison after a fresh check. Any duplicate, unexplained omission or abandoned pending write fails the test. Disable the test schedule after recording the result.

## Release candidate checks

Use synthetic messages. Test five replies from two speakers in a ten-person chat. Include the sender as a carbon copy, vary country-code formatting, and give a different first raw address. Upgrade from five separate rows with the old pass marked complete. Verify one conversation, the original speaker on each message, and separate chats for the same contacts. Reopen to verify the saved result. Check a seven-person group and one with a different participant. Check the media and refresh icons, year picker, and large text. Browse should never show a troubleshooting prompt.

Verify the home screen after a clean backup and one with exceptions. Count confirmations, holds and pending receipts separately. Tap the count, check a specific timestamp and verify that merely opening the list cannot send any email. Verify screenshots on the list, inside a thread, and after returning. Test offline reads, account switching and clearing cached text.

## Required field work before stable release

The following checks are **open**. A simulated night, a local debug build and a scripted mailbox are insufficient to mark them complete.

- [ ] On two actual Android phones, including a device with aggressive background restrictions, verify first launch, denial and revocation of each permission, readable progress, large fonts, screen reader labels, narrow layouts and light/dark mode.
- [ ] With a dedicated Gmail test archive, compare known SMS, text-only MMS, group replies, a photo, video, call, filtered code and two different same-second messages. Check individual headers, direction, times, participants and attachment bytes. Re-run twice. Require zero unexplained additions and a reason for every hold. Verify small and empty archives work, each possible folder cap stops uploads and a disappearing populated label blocks new writes.
- [ ] Run overnight with the screen off. Interrupt Wi-Fi, change networks, reboot and resume. Verify each uncertain append is reconciled before another attempt. Compare **Recent activity** against independent mailbox counts.
- [ ] Upgrade two signed builds with the same public package and certificate over a paused queue. Confirm index checkpoints, coverage, pending rows, schedule and filter choices. Restore a test index into an empty installation, reject a different account and verify a changed mailbox forces a check.
- [ ] Revoke an app password, simulate low storage, disconnect and switch accounts. Verify previous thumbnails, offline messages, temporary files and queries do not surface in the new account. Check offline mode and background data choices.
- [ ] Review all dependency licenses and security updates, inherited lint exclusions and supported Android versions. Verify private reporting, release signing custody, the exact commit and published checksums before distributing signed builds.

Record the commit, device family, Android version, synthetic test set, counts before and after, expected result and actual result. Keep credentials, raw messages and personal identifiers out of the record. Block stable distribution on a silent loss, duplicate write, incorrect confirmation or cross-account disclosure.
