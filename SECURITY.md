# Security policy

Claude Glasses handles API keys, the glasses' camera and microphone, notifications and personal
memory, so security reports are very welcome.

## Reporting a vulnerability

Please **don't open a public issue**. Use GitHub's private reporting instead:
[Report a vulnerability](https://github.com/martucc/rayban-claude/security/advisories/new).

Include what you found, how to reproduce it and the app build number. You'll get an answer as
soon as possible; this is a hobby project, so please allow a few days.

## Scope

- The Android app in this repository and its CI workflows.
- Not in scope: Meta's apps and toolkit, the Anthropic API, Cartesia, or third-party apps.

## How the app protects your data

- API keys are encrypted with AES-256-GCM using a key in the Android Keystore; backups are off.
- Memory, notes and settings stay on the phone. Conversations go only to the Anthropic API
  (and speech to the voice provider you pick).
- Pull request builds run without any secrets; release signing keys live in GitHub Secrets.
