<img src="brand/SMS-Backup-Logo.svg" width="64" alt="">

# SMS Archive – Android SMS and MMS backup to Gmail

Back up texts, supported photos and videos, and optional call history to Gmail. Search old conversations by person, year or message, even if you no longer have the phone that sent them.

**Already using [SMS Backup+](https://github.com/jberkel/sms-backup-plus)?** This free, open-source Android app can continue your existing Gmail archive. Compare it with your phone, review what’s missing and choose what to save.

[**Visit SMS Archive**](https://chewjw1.github.io/message-archive/) · [Setup guide](docs/SETUP.md) · [Privacy](PRIVACY.md) · [How matching works](docs/ARCHITECTURE.md) · [Build and test](docs/TESTING.md) · [Changes](CHANGELOG.md)

## Download for Android 9 or later

**4.0.0-rc04 · Prerelease** · [**Download signed APK**](https://github.com/chewjw1/message-archive/releases/download/v4.0.0-rc04/SMS-Archive-4.0.0-rc04.apk) · [APK in a ZIP](https://github.com/chewjw1/message-archive/releases/download/v4.0.0-rc04/SMS-Archive-4.0.0-rc04.zip) · [Source ZIP](https://github.com/chewjw1/message-archive/releases/download/v4.0.0-rc04/SMS-Archive-4.0.0-rc04-Source.zip) · [Release notes](https://github.com/chewjw1/message-archive/releases/tag/v4.0.0-rc04) · [SHA-256 checksums](https://github.com/chewjw1/message-archive/releases/download/v4.0.0-rc04/SHA256SUMS.txt)

**Updating from a public beta or RC1–RC3?** Open the signed APK and choose **Update**. Keep the app installed and its data intact. Stop if Android asks you to uninstall. If you already installed RC4, you have this build.

**New in RC4**

- **See what people sent you.** In **Browse**, tap the photo icon, then **Received**. Switch between photos, videos and other types without losing your selection. The same filter works inside a conversation.
- **Back up overnight.** Under **Settings → Automatic backups**, choose **Daily** and a local **Start time**. The default is 2 a.m. Daily backups handle up to 1,000 items per batch and automatically continue on busy days.

The app connects directly to Gmail. There are no ads or analytics. A dedicated Google app password gives broad mailbox access, and the scan can read headers of unrelated mail. Backups are readable in Gmail. Try a spare phone and a dedicated test account first.

<p>
  <img src="docs/images/ready.png" width="31%" alt="Ready to back up after checking Gmail">
  <img src="docs/images/browse-compact-dark.png" width="31%" alt="Five replies grouped together above separate one-to-one conversations">
  <img src="docs/images/exceptions.png" width="31%" alt="Four unconfirmed items with a link to the reason for each">
</p>

*Screens use fictional test data.*

## How to continue an SMS Backup+ archive

1. Pause other apps and phones backing up to the same Gmail account. Keep an independent copy of important messages. SMS Archive installs separately from SMS Backup+ and earlier private builds. Each keeps its own index, filters and pending work.
2. **Turn off Gmail’s IMAP folder size limits before scanning.** Show the original `SMS` and `Call log` labels in IMAP. [Check the other required labels and account settings](docs/SETUP.md). The app pauses if the counts suggest Gmail may only be showing part of a folder.
3. Connect the same account and preview a short date range. Verify existing matches before approving a backup. Older messages sometimes have only a timestamp to match against.

Starting with an empty Gmail account? You can [create missing labels](docs/SETUP.md) after connecting. Automatic backups are off until you enable them.

## What you can do

- **Back up** SMS, MMS, supported attachments and optional call history. Backup checks Gmail for existing copies before you approve a batch. You can try up to ten items first.
- **Browse → Scan Gmail** builds a searchable conversation list. This separate scan is optional for backup. Search by person, message or year. The icons beside **Conversations** open media or refresh the list.
- **Check the result.** Tap the unconfirmed count to see which items were skipped or still need a Gmail check, why and what to do next. The app checks for an existing copy before retrying an uncertain upload.
- **Schedule backups** under **Settings → Automatic backups**. See the last result and next eligible attempt. Android can delay a run until you have an unmetered connection and enough battery.

RCS coverage varies by phone and messaging app. A conversation may appear as MMS or be absent. This build does not import WhatsApp, LINE or textPlus. Recovery checks are read-only. The app cannot write messages back to your phone.

## First backup and verification

1. Read the [account and permission requirements](docs/SETUP.md). Use a dedicated Google app password. Never enter your regular Google password.
2. Open the signed APK on Android. If you downloaded the ZIP, extract the APK first. The source ZIP contains code for developers.
3. Choose **Backup → More options → Try up to 10 items**. This sends real messages to Gmail. [Check the copies and attachments](docs/SETUP.md#write-a-small-batch-and-verify-it) and scan the same range again. Keep your originals even when the counts match.

## Support SMS Archive

You can [buy me a coffee on Ko-fi](https://ko-fi.com/chewjw) here or in **Settings**. Every feature is free, and tips are optional.

## Build from source

Use the [RC4 source](https://github.com/chewjw1/message-archive/tree/v4.0.0-rc04) with JDK 17 and Android SDK 35. No signing secrets are required for a local debug build.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The repository contains source and synthetic tests. A public stable release still needs [device and mailbox validation](docs/TESTING.md). No production signing material is included.

## Contributing

See [how to contribute](CONTRIBUTING.md) and [how to report a security issue privately](SECURITY.md). Keep personal messages, addresses, exports, tokens and logs out of issues and pull requests.

Based on [SMS Backup+ 1.6.0-BETA9](https://github.com/jberkel/sms-backup-plus/tree/fd33c3209c80598632d0323237fc86fa4ffea710) by Jan Berkel and contributors. This project is maintained separately. See the [Apache 2.0 license](LICENSE) and [notices](NOTICE).
