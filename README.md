# Live Interpreter

[Download the latest APK](https://github.com/Dargeron/mandarin-translator/releases/latest/download/Live-Interpreter.apk) • [Worker code](interpreter.mjs) • [Android source](android)

Live Mandarin–English captions with pinyin for Android 8+. The APK can play a sample without a server. For live speech, deploy a small server called a Worker in your own Cloudflare account. You control access and usage. This repository contains the server template and, in [`android`](android), the source of the app. Signed APKs are under Releases.

## Version 2

- **Pinyin** above every Chinese word, in what is said and in what is translated. It is worked out on the device, without a network request. One tap turns it on or off, also for lines that are already there.
- The conversation is stored as it happens. Rotating the tablet, locking it or closing the app loses nothing.
- Words appear sooner: a phrase of 2.5 seconds or more is on its way after 0.6 seconds of silence instead of 1.1, and connections stay open between requests. A pause of up to a second still doesn’t break the line.
- Phrases wait for up to 90 seconds when the connection drops, instead of being lost.
- Side by side, **Chinese is always on the left and English on the right**. What was said is in ink, and the interpreter's words are in green. Tap a line to hear it, show it large, copy it or translate it again.

**Moving from v1.5.** The new app has a new signing key, so Android can't install it over the old one. It installs next to it as "Interpreter 2". To bring conversations along, export them in the old app as .txt or .md, then choose **More → History → Import** in the new one; several files can be picked at once. The old app can't show its access code. Copy a new code in the new app and add it to your Worker as a second secret named `APP_ACCESS_TOKEN_2`. This needs the updated Worker below, and both apps then work.

The old Worker still works with the new app, and the new Worker with older apps.

## Set up your own account

1. Install the latest APK and open **Connect a Worker → Set up a new one → Copy code and open Cloudflare**. This creates a private app code on your device and opens Cloudflare. You can also use the button below.
2. Sign in to Cloudflare and follow the prompts to deploy a copy. Cloudflare may ask you to connect a Git provider. Paste the generated code into the secret named `APP_ACCESS_TOKEN`. If you don't see a prompt, open the deployed Worker → **Settings → Variables and Secrets** and add it as a **Secret**, then deploy.
3. Copy the Worker's HTTPS address from Cloudflare. Return to the app, paste the address, then tap **Connect**. The app already filled in your code and selected Whisper and Gemma 4, also if Android closed it in the meantime.

[![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/Dargeron/mandarin-translator)

If setting up manually, use a unique random app code such as 32 random bytes encoded in hex. Use the same code in Cloudflare and the app. Anyone with your address and code can use your allowance and any paid services you enable. Never commit secrets, paste them into issues or share them with others. If you lose the code, replace the secret and update your device.

## Update an existing Worker

Keep your current address and secrets. In **Workers & Pages**, open your existing Worker. For a dashboard-managed Worker, choose **Edit code**, replace its JavaScript with the complete [Worker source](https://raw.githubusercontent.com/Dargeron/mandarin-translator/main/interpreter.mjs) and **Deploy**. For a Git-managed Worker, update the source in your own repository and redeploy. Verify **Bindings** has a **Workers AI** binding named `AI`. Older app versions can still use the same Worker.

In the app, choose the transcriber and the translator under **Settings**, then tap **Check and save**. You can switch back at any time.

## What runs where

- **Whisper** transcribes short audio clips on Workers AI. **Gemma 4** translates the resulting text with up to four previous lines of context. These share your [daily Cloudflare allowance](https://developers.cloudflare.com/workers-ai/platform/pricing/). Workers Free stops serving AI requests when the allowance runs out. Workers Paid can incur charges.
- **Settings → Usage** estimates usage on this installation. At about 8,000 estimated Neurons the app uses on-device translation to leave room for transcription. Other devices and Workers can exhaust the allowance sooner. Device translation also serves as a backup if Gemma is unavailable. It may need a language pack. Transcription still requires internet.
- **Speak** uses an installed Mandarin voice unless you choose the paid one. The automatic microphone setting becomes more sensitive after a quiet moment. Choose **Far** for quiet voices or **Near** to ignore more of the background. **Keep listening when locked** goes on sending clips until you stop it. Make sure everyone agrees to recording.
- **Optional OpenAI features** use separately metered API access. To enable GPT‑Transcribe, Luna translation and paid speech, add your own project API key as the Worker secret `OPENAI_API_KEY` and deploy. Model access depends on your project. Then tap **Check and save** in the app. The APK has no ChatGPT sign-in and never needs an API key. Nothing paid is selected unless you choose it. **Improve with Luna** on a single line uses OpenAI and says so.
- The Worker code does not save conversations. Audio and text go to the selected providers for processing. Saved transcripts stay on the device until you export or delete them. Uninstalling removes local history.

## Test the template

Run `npm test` with Node.js 22 or newer. Tests use synthetic audio and simulated provider responses. Both Workers AI models were listed as current in Cloudflare's documentation in December 2026. For a packaging check, install the development dependencies and run `npx wrangler deploy --dry-run`. The Wrangler configuration declares the Workers AI binding.
