# Live Interpreter

[Download the Android app from Releases](https://github.com/Dargeron/mandarin-translator/releases/latest) • [Read the Worker code](interpreter.mjs)

Live Mandarin–English captions for Android 8+. The APK can run a demo without a server. For live speech, deploy a small server called a Worker in your own Cloudflare account. You control access and usage. This repository contains the server template. The signed Android app is distributed under Releases.

## Updating from v1.5.0

Install v1.5.1 over v1.5.0. Your local settings and history stay in place. Update your existing Worker using the steps below so Whisper can retry a likely wrong-language clip with Mandarin selected. The first pass continues to detect English or Mandarin. A retry consumes one additional Whisper clip from the same Cloudflare account. Persistent Cyrillic results show an error and stay out of translation context.

**Stop** ends recording and finishes previously recorded clips. Tap **Cancel** to discard remaining results and keep visible captions. **Clear** removes the current transcript, including pending results, and leaves saved History alone. If you clear while listening, recording continues on a fresh page. **Luna · paid** sends only the selected original and updates its translation in place.

## Set up your own account

1. Install the latest APK and open **Set up → Set up my Cloudflare → Copy code & deploy**. This creates a private app code on your device and opens Cloudflare. You can also use the button below.
2. Sign in to Cloudflare and follow the prompts to deploy a copy. Cloudflare may ask you to connect a Git provider. Paste the generated code into the secret named `APP_ACCESS_TOKEN`. If you don't see a prompt, open the deployed Worker → **Settings → Variables and Secrets** and add it as a **Secret**, then deploy.
3. Copy the Worker's HTTPS address from Cloudflare. Return to the app, paste the address, then tap **Connect**. The app already filled in your code and selected Cloudflare Whisper, Gemma 4 and Android speech. If Android closed the app, reopen **Set up my Cloudflare → Resume** before pasting the address.

[![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/Dargeron/mandarin-translator)

If setting up manually, use a unique random app code such as 32 random bytes encoded in hex. Use the same code in Cloudflare and the app. Anyone with your address and code can use your allowance and any paid services you enable. Never commit secrets, paste them into issues or share them with others. If you lose the code, replace the secret and update your device.

## Update an existing Worker for Gemma

Keep your current address and secrets. In **Workers & Pages**, open your existing Worker. For a dashboard-managed Worker, choose **Edit code**, replace its JavaScript with the complete [Worker source](https://raw.githubusercontent.com/Dargeron/mandarin-translator/main/interpreter.mjs) and **Deploy**. For a Git-managed Worker, update the source in your own repository and redeploy. Verify **Bindings** has a **Workers AI** binding named `AI`. Older app versions can still use the same Worker.

In the app, choose **Settings → Use Cloudflare only → Connect**, or keep your current transcriber and change only **Text translation** to **Gemma 4**. You can switch back at any time.

## What runs where

- **Whisper** transcribes short audio clips on Workers AI. **Gemma 4** translates the resulting text with up to four previous lines of context. These share your [daily Cloudflare allowance](https://developers.cloudflare.com/workers-ai/platform/pricing/). Workers Free stops serving AI requests when the allowance runs out. Workers Paid can incur charges.
- **Credits** estimates usage on this installation. At about 8,000 estimated Neurons the app uses on-device translation to leave room for transcription. Other devices and Workers can exhaust the allowance sooner. Device translation also serves as a backup if Gemma is unavailable. It may need a language pack. Transcription still requires internet.
- **Speak · device** uses an installed Mandarin voice. **Mic · Auto** becomes more sensitive after a quiet pause. Choose **Far** for quiet voices immediately or **Near** to reduce background triggers. Background listening continues sending clips until stopped. Make sure everyone agrees to recording.
- **Optional OpenAI features** use separately metered API access. To enable GPT‑Transcribe, Luna translation and paid speech, add your own project API key as the Worker secret `OPENAI_API_KEY` and deploy. Model access depends on your project. Reconnect in the app. The APK has no ChatGPT sign-in and never needs an API key. No paid transcription or voice is selected by the Cloudflare preset. A manual Luna request uses OpenAI if configured.
- The Worker code does not save conversations. Audio and text go to the selected providers for processing. Saved transcripts stay on the device until you export or delete them. Uninstalling removes local history.

## Test the template

Run `npm test` with Node.js 22 or newer. Tests use synthetic audio and simulated provider responses. For a packaging check, install the development dependencies and run `npx wrangler deploy --dry-run`. The Wrangler configuration declares the Workers AI binding.
