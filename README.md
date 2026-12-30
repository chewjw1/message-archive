<img src="brand/SMS-Backup-Logo.svg" width="64" alt="">

# SMS Archive – Android SMS and MMS backup to Gmail

Back up texts, supported photos and videos, and optional call history to Gmail. Search old conversations by person, year or message, even if you no longer have the phone that sent them.

**Already using [SMS Backup+](https://github.com/jberkel/sms-backup-plus)?** This free, open-source Android app can continue your existing Gmail archive. Compare it with your phone, review what’s missing and choose what to save.

[**Visit SMS Archive**](https://chewjw1.github.io/message-archive/) · [Setup guide](docs/SETUP.md) · [Privacy](PRIVACY.md) · [How matching works](docs/ARCHITECTURE.md) · [Build and test](docs/TESTING.md) · [Changes](CHANGELOG.md)

## Download for Android 9 or later

**4.0.0-beta02 · Prerelease** · [**Signed APK**](https://github.com/chewjw1/message-archive/releases/download/v4.0.0-beta02/SMS-Archive-4.0.0-beta02.apk) · [ZIP with the same APK](https://github.com/chewjw1/message-archive/releases/download/v4.0.0-beta02/SMS-Archive-4.0.0-beta02.zip) · [Release notes and checksums](https://github.com/chewjw1/message-archive/releases/tag/v4.0.0-beta02)

The app connects directly to Gmail. There are no ads or analytics. A dedicated Google app password gives broad mailbox access, and the scan can read headers of unrelated mail. Backups are readable in Gmail. Try a spare phone and a dedicated test account first.

<p>
  <img src="docs/images/browse.png" width="32%" alt="Search archived conversations by name, number, message or year">
  <img src="docs/images/ready.png" width="32%" alt="Preview of the number of items ready to back up to Gmail">
</p>

*Screens use fictional test data.*

## How to continue an SMS Backup+ archive

1. Pause other apps and phones backing up to the same Gmail account. Keep an independent copy of important messages. SMS Archive installs separately from SMS Backup+ and earlier private builds. Each keeps its own index, filters and pending work.
2. **Turn off Gmail’s IMAP folder size limits before scanning.** Show the original `SMS` and `Call log` labels in IMAP. [Check the other required labels and account settings](docs/SETUP.md). The app pauses if the counts suggest Gmail may only be showing part of a folder.
3. Connect the same account and preview a short date range. Verify existing matches before approving a backup. Older messages sometimes have only a timestamp to match against.

Starting with an empty Gmail account? You can [create missing labels](docs/SETUP.md) after connecting. Automatic backups are off until you enable them.

## What you can do

- **Back up** Android-visible SMS, MMS and supported attachments, plus optional call history. Try up to ten items first, pause a larger batch and resume it later. Automatic backups start off.
- **Browse** by person, group, year or media type. Inspect older copies even if the original phone is gone. Coverage depends on recognized Gmail headers.
- **Check the result.** The app separates new Gmail confirmations from existing matches and items that need review. Two distinct texts sent in the same second can require manual checking.

RCS coverage varies by phone and messaging app. A conversation may appear as MMS or be absent. This build does not import WhatsApp, LINE or textPlus. Recovery checks are read-only. The app cannot write messages back to your phone.

## First backup and verification

1. Read the [account and permission requirements](docs/SETUP.md). Use a dedicated Google app password. Never enter your regular Google password.
2. Open the signed APK on Android. If you downloaded the ZIP, extract the APK first. The separate GitHub source archives are for developers.
3. Choose **Backup → More options → Try up to 10 items**. This sends real messages to Gmail. [Check the copies and attachments](docs/SETUP.md#write-a-small-batch-and-verify-it) and scan the same range again. Keep your originals even when the counts match.

## Support SMS Archive

If SMS Archive helped you keep a conversation you care about, you can [buy me a coffee on Ko-fi](https://ko-fi.com/chewjw). Every feature is free, and tips are optional.

## Build from source

Use a reviewed checkout with JDK 17 and Android SDK 35. No signing secrets are required for a local debug build.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The repository contains source and synthetic tests. A public stable release still needs [device and mailbox validation](docs/TESTING.md). No production signing material is included.

## Contributing

See [how to contribute](CONTRIBUTING.md) and [how to report a security issue privately](SECURITY.md). Keep personal messages, addresses, exports, tokens and logs out of issues and pull requests.

Based on [SMS Backup+ 1.6.0-BETA9](https://github.com/jberkel/sms-backup-plus/tree/fd33c3209c80598632d0323237fc86fa4ffea710) by Jan Berkel and contributors. This project is maintained separately. See the [Apache 2.0 license](LICENSE) and [notices](NOTICE).
