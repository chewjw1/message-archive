# Security policy

Review applies to the current 4.0 beta on the default branch. This is an experimental source release. No independent certification or guarantee of complete recovery is implied.

## Report privately

Use the repository’s **Security → Report a vulnerability** option when available. If that option is unavailable, open an issue titled **Request a private security contact** without describing the issue. Wait for the maintainer to establish a private channel before supplying details. Do not send reports for this fork to upstream maintainers.

Include the commit, Android version, affected action, expected result and a minimal reproduction using invented data. Never include passwords, signing material, index exports, real messages, phone numbers, account names, provider dumps or raw IMAP logs. Avoid public pull requests for unresolved vulnerabilities.

## If credentials or data may be exposed

Stop backups. Revoke the dedicated app password with Google and review account activity. Disconnect the app. Preserve the local index if possible while reconciling uncertain uploads. Use a new secret only after the cause has been addressed.

## Review priorities

- Keep app passwords, attachments and account identifiers out of logs, notifications, crash reports and the Git history.
- Ensure that a changed account, unavailable phone provider, incomplete scan or uncertain receipt cannot silently turn into a new upload.
- Check account isolation for previews, offline text, temporary files and search results. Confirm background work respects consent changes.
- Keep signing material outside the checkout. Public CI must build without real credentials and without access to a live mailbox.

See the [privacy disclosure](PRIVACY.md) and [release checks](docs/TESTING.md).
