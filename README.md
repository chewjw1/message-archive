<img src="brand/SMS-Backup-Logo.svg" width="68" alt="">

# SMS Archive

**4.0.0-beta02 · Android 9 and later · Prerelease**

[**Download the signed APK**](https://github.com/chewjw1/message-archive/releases/download/v4.0.0-beta02/SMS-Archive-4.0.0-beta02.apk) · [ZIP with the same APK](https://github.com/chewjw1/message-archive/releases/download/v4.0.0-beta02/SMS-Archive-4.0.0-beta02.zip) · [Release notes and checksums](https://github.com/chewjw1/message-archive/releases/tag/v4.0.0-beta02)

Start a Gmail archive or continue an existing [SMS Backup+](https://github.com/jberkel/sms-backup-plus) archive. Compare the messages on your phone with Gmail, review what’s missing and save the items you approve. Search a conversation across years, including photos and videos from old phones.

[Setup guide](docs/SETUP.md) · [Privacy](PRIVACY.md) · [Build and test](docs/TESTING.md) · [How matching works](docs/ARCHITECTURE.md) · [Changes](CHANGELOG.md)

> [!IMPORTANT]
> **Turn off Gmail’s IMAP folder size limits before you start.** Empty and small archives work. Use `SMS` for texts and media, and `Call log` for calls. If you’re starting fresh, you can [create missing labels](docs/SETUP.md) after connecting. If you have an existing archive, show its labels in IMAP first. A count that could indicate a truncated mailbox stops the check.

<p>
  <img src="docs/images/ready.png" width="31%" alt="Backup screen with a reviewed batch and backup button">
  <img src="docs/images/browse.png" width="31%" alt="Conversation list with search and a year filter">
  <img src="docs/images/settings.png" width="31%" alt="Settings for sources, scheduling and filters">
</p>

*Screens use fictional test data.*

## What you can do

- **Back up** Android-visible SMS, MMS and supported attachments, plus optional call history. Try up to ten items first, pause a larger batch and resume it later. Automatic backups start off.
- **Browse** by person, group, year or media type. Inspect older copies even if the original phone is gone. Coverage depends on recognized Gmail headers.
- **Check the result.** The app separates new Gmail confirmations from existing matches and items that need review. Two distinct texts sent in the same second can require manual checking.

RCS coverage varies by phone and messaging app. A conversation may appear as MMS or be absent. This build does not import WhatsApp, LINE or textPlus. Recovery checks are read-only. The app cannot write messages back to your phone.

## Try the beta

This is an independent fork. It installs separately from SMS Backup+ and earlier private builds. Their local index, filters, coverage and pending work stay with those installations. **Pause other backup apps for the same Gmail account before writing.** Keep an independent copy of anything irreplaceable.

1. Read the [account and permission requirements](docs/SETUP.md). Gmail access uses a Google app password with broad account access. Backups are readable in Gmail.
2. Install the [signed APK](https://github.com/chewjw1/message-archive/releases/download/v4.0.0-beta02/SMS-Archive-4.0.0-beta02.apk). If you downloaded the ZIP, extract it and open the APK. The separate GitHub “Source code” archives are for developers.
3. Start with a spare phone and a dedicated test account. Follow the [first backup and verification guide](docs/SETUP.md). Do not delete originals based on a count or a matching timestamp.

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
