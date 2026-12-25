# Live Interpreter for Android

Live Mandarin and English captions with pinyin, for Android 8 and later. Speech is cut into clips on the device and sent to the user's own Cloudflare Worker, whose code is in the parent folder.

The source of v1.5.1 was never committed. The first commit here rebuilds it from the released APK; everything after that is version 2.

## Build

    ./gradlew assembleRelease -PsideBySide=true
    ./gradlew test

JDK 17 or later and Android SDK 35.

**`sideBySide`** (in `gradle.properties`, or `-P` on the command line) is the switch between two identities:

| | `false` | `true` |
|---|---|---|
| Application id | `app.liveinterpreter.conversation` | `app.liveinterpreter.conversation.v2` |
| Name | Interpreter · Conversations | Interpreter 2 |
| Installs | only where v1.5 isn't installed, because its signing key is lost | next to v1.5, whose history stays untouched |

The two ids are two apps to Android. Changing the switch later leaves the settings and the history behind, so pick one for good.

Builds are signed with one key when `APPS_KEYSTORE` (a PKCS12 file), `APPS_KEYSTORE_PASSWORD` and `APPS_KEY_ALIAS` are set, and with the debug key otherwise. GitHub signs releases with the secret `APPS_SIGNING` if it is set, and with a throwaway key otherwise; see [AGENTS.md](../AGENTS.md).

Phones and tablets with ARM processors only. For an emulator, add `x86_64` to `abiFilters`.

## How it fits together

- `LiveApp` owns everything that outlives a screen. Activities only show it, and are rebuilt on every rotation.
- `AudioCapture` reads the microphone, and `SpeechGate` cuts clips. A clip of 2.5 seconds or more is sent after 0.6 seconds of silence, while the 1.1 seconds that end the line are still being waited for.
- `Conversation` uploads clips, orders the results, joins clips into lines, translates them and stores every change.
- `BackendClient` keeps connections open and repeats what failed for a passing reason.
- `Microphone` and `ListeningService` run a session. Only a tap starts one.
- `TranscriptStore` holds conversations in SQLite. The one on screen is a draft until it is saved.
- `TranscriptFile` writes .txt and .md, and reads both back, including the files of v1.3 to v1.5.
- `RubySpan` draws pinyin above a word. The text underneath stays plain Chinese.

## Pinyin

`pinyin/` is plain Java without Android, ready to be used elsewhere. `tools/pinyin/build_pinyin.py` makes its dictionary. The test sets are in `pinyin/src/test/resources`. `heldout.tsv` was never used for tuning: 412 of 415 syllables are right (99.3%), and 37 of 40 sentences. What still goes wrong is mostly a character that stands alone and needs the meaning of the sentence, such as 长了点儿 (cháng) or 空着肚子 (kōng). Personal names are not recognised, except a surname before a title.

## Pictures

    SHOTS=/some/directory ./gradlew :app:testDebugUnitTest --tests '*Shots*'

draws the real screens in every size, light and dark, without a device.

## Licences

`pinyin/NOTICE.md` covers the dictionary, which is an adaptation of CC-CEDICT under CC BY-SA 4.0. The fonts Literata and Andika (renamed, as its licence asks) are under the SIL Open Font License; the texts are in `app/src/main/res/raw/licences.txt` and in the app under Settings → Licences.
