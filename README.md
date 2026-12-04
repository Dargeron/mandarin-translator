# Live Interpreter

An Android interpreter for Mandarin and English. It keeps the microphone open and shows a caption after each spoken phrase. It works on Android 8 or newer.

## Try it

1. Download **Live-Interpreter.apk** from [GitHub Releases](https://github.com/Dargeron/mandarin-translator/releases/latest), then install and open it. If Android rejects an update over the original privately distributed APK, save your backend address and app access code, then uninstall that build and install the release.
2. Tap **Set up → Try demo → Play sample** to see a sample conversation.
3. In live mode, tap **Listen** once. A Mandarin phrase produces English text and an English phrase produces simplified Chinese text. Tap **Original** to check what was heard. For Chinese captions, **Show** enlarges the text and **Speak** plays it in Mandarin. In **Settings**, choose a transcriber, choose a Mandarin voice, or enable automatic read-aloud.
4. Tap **Stop** to end capture. Pending captions can finish after you stop. Bringing the app into the background stops the microphone as well.

The demo has a built-in transcript and uses the device's Mandarin voice if one is available. Live mode requires the backend below.

## Connect live translation

Create an API project key on the [OpenAI API keys page](https://platform.openai.com/api-keys). If you qualify for subscription API credits, link them to that API organization first. See [API credits for ChatGPT subscribers](https://developers.openai.com/api/docs/guides/chatgpt-api-credits).

The backend uses two secrets. Keep them separate.

| Secret | Where to enter it |
| --- | --- |
| `OPENAI_API_KEY` | Backend only |
| `APP_ACCESS_TOKEN` | Backend and the Android app's **App access code** field |

Use a random app access code. For example, run `openssl rand -hex 24` and save its output in your password manager. The phone uses that code to authenticate to your backend.

### Host it on Cloudflare Workers

The Worker is a single file with no runtime dependencies.

1. In the Cloudflare dashboard, create a Worker using the Hello World starter.
2. Open its code editor, replace the starter code with the contents of `backend/interpreter.mjs`, then deploy.
3. In the Worker's settings, add `OPENAI_API_KEY` and `APP_ACCESS_TOKEN` as **secrets**. Use the published HTTPS URL as your backend address. See [Cloudflare Worker secrets](https://developers.cloudflare.com/workers/configuration/secrets/).
4. To offer **Cloudflare Whisper**, also add a Workers AI binding called `AI` in the Worker's settings.
5. In the Android app, open **Settings**, enter the HTTPS URL and your app access code, then tap **Connect**.

For a command-line deployment, the `backend` directory also includes a Wrangler configuration. Run these commands from that directory.

```sh
npx wrangler login
npx wrangler deploy
npx wrangler secret put OPENAI_API_KEY
npx wrangler secret put APP_ACCESS_TOKEN
```

### Run it on your computer

With Node.js 22 or newer, set both secrets in the environment and run `node backend/server.mjs` from the project root. It listens on `127.0.0.1:8080` by default. You can put it behind your own HTTPS proxy, or connect Android with a USB debugging cable and run:

```sh
adb reverse tcp:8080 tcp:8080
```

For USB debugging, enter `http://127.0.0.1:8080` in the app. The app requires HTTPS for remote backends.

## Audio and translation

- Audio is captured in 20 ms frames. A short rolling buffer preserves the start of speech. The app sends phrases after a pause, or splits longer speech after about eight seconds. It can transcribe multiple phrases while translating captions in order.
- The backend sends WAV clips either to `gpt-transcribe` or to Cloudflare Workers AI's `@cf/openai/whisper-large-v3-turbo`, depending on the app's settings. It sends each recognized phrase and up to four earlier phrases to `gpt-6-luna`. Luna chooses the direction based on the main language of the current phrase.
- To use Terra, set the backend's `TRANSLATION_MODEL` variable to `gpt-6.1-terra`.
- **Speak** uses the voice selected in Settings. The cloud voice sends the Chinese caption to OpenAI. The offline voice needs an installed Android Mandarin voice and plays it on the device. Automatic read-aloud speaks English-to-Mandarin captions as they arrive. The recorder ignores microphone input during playback.
- Captions and recording buffers stay in memory on the phone. **Clear** removes the current conversation and translation context. The backend processes audio and transcripts in memory. Transcription uses the selected provider. Text translation and cloud playback use the connected OpenAI project.

## Build and check

Install JDK 17 or newer, Android SDK Platform 35, Android Build-Tools 35.0.0, and the `zip` utility. Set `ANDROID_HOME` or `ANDROID_SDK_ROOT` to the SDK location.

```sh
./build.sh
node --test backend/interpreter.test.mjs
```

The build writes a signed sideload APK to `build/Live-Interpreter.apk`. Keep the generated `build/interpreter-debug.p12` for consecutive builds you intend to install over each other.

To test the speech segmentation without an Android device:

```sh
mkdir -p build/test
javac -encoding UTF-8 -d build/test app/src/main/java/app/liveinterpreter/SpeechGate.java tests/SpeechGateTest.java
java -cp build/test app.liveinterpreter.SpeechGateTest
```

The backend tests use simulated OpenAI responses. For a live check, listen to a Mandarin phrase, let it finish, then reply in English. Verify the caption changes direction, **Original** shows the transcript, and **Speak** reads the Chinese reply.
