# Contributing

Start with the [backup lifecycle](docs/ARCHITECTURE.md) and [build instructions](docs/TESTING.md). Make a small branch for one change. Explain the user-visible problem, the behavior after the change and how to reproduce it with fictional data.

## Before submitting a pull request

1. Add a focused test. Preserve compatibility with existing Gmail headers, account boundaries and in-progress queues. Schema migrations need a populated older database and an interrupted run in the test.
2. Run `./tools/test-android.sh`. For backup changes also exercise missing receipts, a repeated scan, a permission failure and a conflicting timestamp. For UI changes include representative small-screen and large-text checks.
3. Stage only intended source files. Review `git diff --cached`, then run `python3 tools/check-release.py --staged`. It catches common mistakes but cannot detect all personal information.
4. Update user documentation and the [privacy notice](PRIVACY.md) for any new permissions, network activity or retained records. Keep upstream attribution and license notices intact.

Never commit keystores, signing configuration, APKs, device databases, mailbox exports, recovery files, credentials or genuine message screenshots. Do not put private data into issues or pull requests. Report vulnerabilities through [the security process](SECURITY.md).
