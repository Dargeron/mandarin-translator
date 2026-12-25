# Live Interpreter: notes for AI agents

Live Mandarin and English captions. The Cloudflare Worker is at the top level, the Android app in `android/`. It belongs to Dargeron, who uses it on an Android tablet and is not a programmer. Explain things to him plainly, and give him direct links.

## Publish a new version

GitHub builds, signs and publishes the app. You do not need the signing key, a token or permission to create releases.

1. Work on a branch, never directly on `main`.
2. In `android/app/build.gradle`, raise `versionName` (such as `2.0` to `2.1`) and add 1 to `versionCode`.
3. Write `release-notes/<versionName>.md` for the user: what is new, what was fixed, what he has to do.
4. Push the branch and open a pull request. **Test and build** (`build.yml`) must pass.
5. Merge only when Dargeron says so. Merging publishes: these repositories are public.
6. **Publish release** (`release.yml`) then tests, signs and publishes. It takes some minutes. Check that it passed.
7. Give him this link, which always leads to the newest version:
   https://github.com/Dargeron/mandarin-translator/releases/latest/download/Live-Interpreter.apk

A merge that does not raise `versionName` publishes nothing, which is fine for documentation.

### If it does not publish

- *APPS_SIGNING is missing* (the job **signing-key** in **Test and build** shows this before a merge): only Dargeron can add it, under Settings → Secrets and variables → Actions. He has the value. Then run **Publish release** again from the Actions tab. Never ask him to paste it into a chat.
- *Signed with the wrong key* or *versionCode must be higher*: the workflow protects the installed app. Fix the cause; do not remove the check.
- Creating releases, pushing tags or reading secrets directly may be refused in your session. That is expected. Use the steps above. The earlier releases, made with ChatGPT, were also published by a workflow and not by the assistant itself.

### Never

- Change the application id (`app.liveinterpreter.conversation.v2`), the signing key or the certificate in `release.yml`. Android would refuse the update, and he would have to uninstall and lose his data.
- Commit a keystore or a password.

## Build and test

JDK 21, Node 22, Android SDK 35. The Gradle wrapper is included.

```
npm test                                              # the Worker
cd android && ./gradlew test lint                     # the app
cd android && ./gradlew assembleRelease -PsideBySide=true
```

The APK of a pull request has a throwaway signature. It is for trying a change on a clean device and cannot update the installed app.

## Where things are

- `interpreter.mjs`: the Worker. Merging does not deploy it; the user updates it in Cloudflare.
- `android/app/`: the app. `android/README.md` explains how it fits together.
- `android/pinyin/`: the pinyin engine, plain Java, with its test sentences.

## Take care

- Releases are built with `-PsideBySide=true`. Without it the app has another id, and Android treats it as a different app: the user's history would seem to be gone.
- The app must keep working with older Workers, and the Worker with older apps.
- Only a tap may start the microphone.
- Never put an access code or a Worker address in the repository.
- Rotation, screen off and Android closing the app must not lose anything. Long work belongs in the service, with its progress saved.
- Say what was tested and what was not. Version 2.0 was built without a device.
