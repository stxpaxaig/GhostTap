# Ghost Tap Build, Install, and Handoff Protocol

**Status:** Mandatory project operating procedure  
**Canonical repository:** https://github.com/stxpaxaig/GhostTap  
**Canonical branch:** `main`  
**Canonical package:** Ghost Tap Android debug APK artifact named `ghosttap-debug`

This document exists so the build and delivery process is repeatable across conversations and handoffs. Follow it every time Ghost Tap is built, shared, or handed to the user. Do not rely on conversational memory or an old APK link.

## 1. Source-of-truth rules

1. The canonical source is `stxpaxaig/GhostTap`, branch `main`. Do not build from an old local ZIP, an abandoned branch, a pull-request head, or AndroidForge unless the user explicitly changes the source-of-truth.
2. Before changing code, fetch the current `main` head and inspect the relevant source and governing documents, especially `ENGINEERING-PROTOCOL.md` and this file.
3. Commit the implementation and required tests to `main`. Do not tell the user work is pushed until the GitHub branch head confirms the new commit.
4. Never overwrite or force-move `main` to an older SHA. If a compare-and-swap/expected-SHA update fails, fetch the new head and reconcile; do not blindly retry.
5. Update `ENGINEERING-STATE.md` after meaningful implementation/build milestones with the real commit, run, artifact, and validation state.

## 2. Standard Android build route

Use the repository's GitHub Actions workflow that produces the Android debug APK and JVM test reports. The known-good workflow job names from the verified build are:

- `Compile and run JVM unit tests`
- `Build and package Ghost Tap APK`

The APK job also builds/stages the embedded ESP32-C6 runtime, verifies embedded C6 classes/native linkage, and uploads the APK artifact.

For each delivery:

1. Push the intended source commit to `main`.
2. Open the repository Actions page: https://github.com/stxpaxaig/GhostTap/actions
3. Locate the workflow run for that exact `main` commit. Prefer the run triggered by the push of that commit.
4. Verify the run's head branch is exactly `main` and its head SHA exactly matches the intended current `main` SHA. A successful run for a different commit is not evidence for the current source.
5. Wait until the run is completed. Inspect both required jobs above; both must have conclusion `success`. A queued, in-progress, cancelled, skipped, or failed job is not a successful build.
6. Inspect the run's artifacts. Confirm an unexpired artifact named exactly `ghosttap-debug` exists. The companion JVM report artifact is normally named `ghosttap-jvm-test-reports`.
7. Record the run ID, run URL, head SHA, artifact ID/name, artifact size, expiry, and SHA-256 digest when the Actions API exposes them.
8. Only then tell the user the build is ready. State clearly that CI proves compilation, packaging, and the tests actually run; it does not prove physical phone/radio/device behavior.

## 3. How to give the user the APK

Give the user the Actions run URL, not an invented direct APK URL:

`https://github.com/stxpaxaig/GhostTap/actions/runs/<RUN_ID>`

User steps:

1. Open the Actions run link while signed into GitHub with access to the repository.
2. Scroll to **Artifacts**.
3. Tap **ghosttap-debug** to download the ZIP.
4. Extract the ZIP and install the included APK on the Android phone. If Android blocks installation, allow the browser/file manager to install unknown apps for this one install, then retry. Do not disable device security globally.
5. Install over the existing Ghost Tap app when Android permits an in-place update. If Android reports a signature conflict or downgrade, stop and report the exact message; do not instruct the user to uninstall and lose app data as the first workaround.
6. After install, confirm the app opens. Physical feature validation is a separate step and must be limited to the specific changes in that build.

Do not call the artifact a Play Store release. It is the CI-produced debug APK unless a separately verified signed release process says otherwise. Do not claim the user installed a build unless the user confirms it.

## 4. Verified reference build — 2026-12-09

This is the current reference procedure/result, not a permanent link to reuse for future builds:

- Branch: `main`
- Commit: `51a7ff910b77afbfff5c3376e37f3aa91dccd593`
- Commit message: `Bound and serialize pending BLE characteristic writes`
- Actions run: #968, ID `48394218728`
- Run URL: https://github.com/stxpaxaig/GhostTap/actions/runs/48394218728
- JVM tests: success
- Android APK build/package: success
- Embedded ESP32-C6 runtime build and native-linkage verification: success
- APK artifact: `ghosttap-debug`
- Artifact ID: `16331170380`
- Size: 43,183,561 bytes
- SHA-256: `8e8a79e9351c4ea0a6f17c24a1c10b51f10483b97ffad955d30f5a3286295f5e`
- Artifact expiry reported by GitHub: 2027-03-09
- JVM test report artifact: `ghosttap-jvm-test-reports`, ID `16330582037`

The user confirmed on 2026-12-09 that they installed this build. This is a user-reported installation confirmation; it is not remote telemetry or proof that every feature works on the phone.

## 5. Mandatory response format for every build handoff

Every build handoff must include:

- **Build:** run number and clickable Actions run URL.
- **Source:** branch and exact commit SHA.
- **Validation:** explicit result for JVM tests and Android APK build/package.
- **Artifact:** exact artifact name and expiry; include digest when available.
- **Install:** concise steps: Actions link → Artifacts → `ghosttap-debug` → extract → install.
- **Limits:** clearly distinguish CI validation from physical-device testing.

If a run is still running, say it is still running and do not present it as ready. If an artifact is missing/expired, do not fabricate a download link; rerun the build from the verified `main` head.

## 6. No-memory-loss handoff rule

At the start of any future Ghost Tap build task, read this file and `ENGINEERING-STATE.md`. Treat this file as the persistent build procedure even if conversational context is absent. The canonical build is always made from current `main`, and the APK is always handed off from the matching successful Actions run's `ghosttap-debug` artifact.
