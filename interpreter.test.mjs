import { test } from "node:test";
import assert from "node:assert/strict";
import { base64, createInterpreter } from "./interpreter.mjs";

const token = "test-access-code-abcdef0123456789";
const env = { APP_ACCESS_TOKEN: token, OPENAI_API_KEY: "test-key" };

function request(path, body, authorization = `Bearer ${token}`) {
  return new Request("https://interpreter.test" + path, {
    method: body === undefined ? "GET" : "POST",
    headers: { Authorization: authorization },
    body,
  });
}

function wav() {
  const bytes = Buffer.alloc(44 + 1280);
  bytes.write("RIFF", 0);
  bytes.writeUInt32LE(bytes.length - 8, 4);
  bytes.write("WAVEfmt ", 8);
  bytes.writeUInt32LE(16, 16);
  bytes.writeUInt16LE(1, 20);
  bytes.writeUInt16LE(1, 22);
  bytes.writeUInt32LE(16000, 24);
  bytes.writeUInt32LE(32000, 28);
  bytes.writeUInt16LE(2, 32);
  bytes.writeUInt16LE(16, 34);
  bytes.write("data", 36);
  bytes.writeUInt32LE(bytes.length - 44, 40);
  return bytes;
}

function fixture() {
  const transcript = {
    zh: "我们在 Starbucks 门口见吧。",
    en: "Could we make it four instead?",
  };
  let activeLanguage = "zh";
  let context = [];
  const mock = async (url, req) => {
    assert.equal(req.headers.Authorization, "Bearer test-key");
    if (url.endsWith("/audio/transcriptions")) {
      assert.equal(req.body.get("model"), "gpt-transcribe");
      assert.deepEqual(req.body.getAll("languages[]"), ["zh", "en"]);
      assert.deepEqual(Buffer.from(await req.body.get("file").arrayBuffer()), wav());
      return Response.json({ text: transcript[activeLanguage], languages: [{ code: activeLanguage }] });
    }
    const payload = JSON.parse(req.body);
    if (url.endsWith("/responses")) {
      assert.equal(payload.model, "gpt-6-luna");
      assert.equal(payload.store, false);
      assert.equal(payload.text.format.type, "json_schema");
      const input = JSON.parse(payload.input);
      assert.equal(input.new_utterance, transcript[activeLanguage]);
      assert.equal(input.audio_language_hint, activeLanguage);
      context = input.earlier_utterances;
      const output = {
        sourceLanguage: activeLanguage,
        translation: activeLanguage === "zh" ? "Let’s meet outside Starbucks." : "我们能改到四点吗？",
      };
      return Response.json({ output: [{ content: [{ type: "output_text", text: JSON.stringify(output) }] }] });
    }
    assert.ok(url.endsWith("/audio/speech"));
    assert.equal(payload.response_format, "mp3");
    assert.equal(payload.input, "我们能改到四点吗？");
    return new Response(new Uint8Array([255, 251, 144]));
  };
  return {
    handler: createInterpreter(env, mock),
    setLanguage: (l) => { activeLanguage = l; },
    getContext: () => context,
  };
}

async function successfulJson(response) {
  assert.equal(response.status, 200, await response.clone().text());
  return response.json();
}

test("Mandarin and English switch directions without losing context", async () => {
  const { handler, setLanguage, getContext } = fixture();
  const first = await successfulJson(await handler(request("/transcribe", wav())));
  assert.equal(first.hint, "zh");
  const firstTranslation = await successfulJson(await handler(request("/translate", JSON.stringify(first))));
  assert.equal(firstTranslation.sourceLanguage, "zh");
  assert.match(firstTranslation.translation, /Starbucks/);

  setLanguage("en");
  const second = await successfulJson(await handler(request("/transcribe", wav())));
  assert.equal(second.hint, "en");
  const reply = await successfulJson(await handler(request("/translate", JSON.stringify({
    ...second,
    previous: [first.transcript],
  }))));
  assert.deepEqual(getContext(), [first.transcript]);
  assert.deepEqual(reply, { sourceLanguage: "en", translation: "我们能改到四点吗？" });
  const speech = await handler(request("/speak", JSON.stringify({ text: reply.translation })));
  assert.equal(speech.headers.get("Content-Type"), "audio/mpeg");
  assert.deepEqual(new Uint8Array(await speech.arrayBuffer()), new Uint8Array([255, 251, 144]));
});

test("malformed requests and invalid credentials never reach OpenAI", async () => {
  let calls = 0;
  const handler = createInterpreter(env, () => { calls++; });
  assert.equal((await handler(request("/health", undefined, "Bearer incorrect"))).status, 401);
  assert.deepEqual(await successfulJson(await handler(request("/health"))), { version: 1, openai: true });
  assert.equal((await handler(request("/transcribe", Buffer.alloc(1280)))).status, 400);
  assert.equal((await handler(request("/transcribe", Buffer.alloc(400_000)))).status, 413);
  assert.equal((await handler(request("/translate", "null"))).status, 400);
  assert.equal((await handler(request("/translate", "{}"))).status, 400);
  assert.equal(calls, 0);
});

test("multiple audio language hints leave the direction to the text model", async () => {
  const handler = createInterpreter(env, async () => Response.json({
    text: "我们在 Starbucks 见吧。", languages: [{ code: "cmn" }, { code: "en" }],
  }));
  const result = await successfulJson(await handler(request("/transcribe", wav())));
  assert.equal(result.hint, "");
  assert.match(result.transcript, /Starbucks/);
});

test("an upstream quota error is returned without leaking credentials", async () => {
  const handler = createInterpreter(env, async () => new Response("test-key", { status: 429 }));
  const error = await handler(request("/transcribe", wav()));
  assert.equal(error.status, 429);
  const body = await error.text();
  assert.match(body, /quota/);
  assert.doesNotMatch(body, /test-key/);
});

test("Cloudflare Whisper is opt-in and receives only authenticated, valid WAV audio", async () => {
  let whisperCalls = 0;
  const handler = createInterpreter({
    ...env,
    AI: {
      async run(model, payload) {
        whisperCalls++;
        assert.equal(model, "@cf/openai/whisper-large-v3-turbo");
        assert.equal(payload.task, "transcribe");
        assert.deepEqual(Buffer.from(payload.audio, "base64"), wav());
        return { text: " 我们在 Starbucks 见吧。 ", transcription_info: { language: "zh" } };
      },
    },
  }, async () => { assert.fail("The explicit Whisper route must not use OpenAI's API."); });
  assert.deepEqual(await successfulJson(await handler(request("/health"))),
    { version: 1, openai: true, cloudflareWhisper: true, gemma: true });
  assert.equal((await handler(request("/transcribe-whisper", wav(), "Bearer incorrect"))).status, 401);
  assert.equal((await handler(request("/transcribe-whisper", Buffer.alloc(1280)))).status, 400);
  assert.equal((await handler(request("/transcribe-whisper", Buffer.alloc(400_000)))).status, 413);
  assert.equal(whisperCalls, 0);
  assert.deepEqual(await successfulJson(await handler(request("/transcribe-whisper", wav()))),
    { transcript: "我们在 Starbucks 见吧。", hint: "zh" });
  assert.equal(whisperCalls, 1);
});

test("backend without Workers AI keeps its original health response", async () => {
  const handler = createInterpreter(env, async () => { assert.fail("No silent fallback."); });
  assert.deepEqual(await successfulJson(await handler(request("/health"))), { version: 1, openai: true });
  assert.equal((await handler(request("/transcribe-whisper", wav()))).status, 503);
});

test("Gemma translates with four context lines, both directions, no paid API", async () => {
  const calls = [];
  const handler = createInterpreter({ ...env, AI: {
    async run(model, payload) {
      calls.push({ model, payload });
      return calls.length === 1
        ? {choices: [{message: {content: " See you at three. "}}], usage:{prompt_tokens:102,completion_tokens:6}}
        : {response:"三点见。"};
    }
  }}, () => { throw Error("Paid API call"); });
  const body = JSON.stringify({sourceLanguage:"zh",transcript:"三点见。",previous:["old","一","二","三","四"]});
  assert.equal((await handler(request("/translate-gemma",body,"Bearer bad"))).status,401);
  assert.equal((await handler(request("/translate-gemma",JSON.stringify({transcript:"abc"})))).status,400);
  assert.equal(calls.length,0);
  assert.deepEqual(await successfulJson(await handler(request("/translate-gemma",body))),{
    sourceLanguage:"zh",translation:"See you at three.",inputTokens:102,outputTokens:6});
  assert.equal(calls[0].model,"@cf/google/gemma-4-26b-a4b-it");
  assert.equal(calls[0].payload.chat_template_kwargs.enable_thinking,false);
  assert.equal(calls[0].payload.messages[1].content,"一\n二\n三\n四\n三点见。");
  assert.match(calls[0].payload.messages[0].content,/natural English/);
  const two = await successfulJson(await handler(request("/translate-gemma",
      JSON.stringify({sourceLanguage:"en",transcript:"See you at three."}))));
  assert.equal(two.translation,"三点见。");
  assert.match(calls[1].payload.messages[0].content,/Simplified Chinese/);
});
test("Cloudflare unavailability or invalid Gemma output cannot fall through to OpenAI", async ()=>{
  let paid=0;
  for (const AI of [undefined, {run(){throw Error("quota");}}, {run(){return {};}}, {run(){return {response:"<think>bad"};}}]) {
    const handler=createInterpreter({...env,AI},()=>{paid++;});
    const result=await handler(request("/translate-gemma",JSON.stringify({sourceLanguage:"en",transcript:"hello"})));
    assert.ok(result.status>=500);
  }
  assert.equal(paid,0);
});
test("personal Workers can use Whisper and Gemma without an OpenAI key",async()=>{
  let paid=0;
  const h=createInterpreter({APP_ACCESS_TOKEN:token,AI:{async run(name){
    return name.includes("whisper") ? {text:"你好。"} : {response:"Hello."};
  }}},()=>{paid++;});
  assert.equal((await h(request("/health",undefined,"Bearer wrong"))).status,401);
  assert.deepEqual(await successfulJson(await h(request("/health"))),
    {version:1,openai:false,cloudflareWhisper:true,gemma:true});
  assert.equal((await successfulJson(await h(request("/transcribe-whisper",wav())))).transcript,"你好。");
  assert.equal((await successfulJson(await h(request("/translate-gemma",JSON.stringify({
    transcript:"你好。", sourceLanguage:"zh"}))))).translation,"Hello.");
  for(const path of ["/translate","/transcribe","/speak"]) assert.equal((await h(request(path,"{}"))).status,403);
  assert.equal(paid,0);
});

test("Whisper defaults to auto and uses Mandarin only for an explicit recovery request",async()=>{
  const calls=[];
  const h=createInterpreter({APP_ACCESS_TOKEN:token, AI:{async run(model,payload){
    calls.push(payload.language);
    return {text:payload.language==="zh"?"明天见。":"До завтра."};
  }}},()=>{throw Error("No paid fallback");});
  await successfulJson(await h(request("/transcribe-whisper",wav())));
  assert.equal((await successfulJson(await h(request("/transcribe-whisper?language=zh",wav())))).transcript,"明天见。");
  assert.equal((await h(request("/transcribe-whisper?language=ru",wav()))).status,400);
  assert.deepEqual(calls,[undefined,"zh"]);
});

test("a second access code works next to the first, and nothing else does", async () => {
  const second = "second-access-code-9876543210";
  const handler = createInterpreter({ ...env, APP_ACCESS_TOKEN_2: second });
  assert.equal((await handler(request("/health"))).status, 200);
  assert.equal((await handler(request("/health", undefined, `Bearer ${second}`))).status, 200);
  assert.equal((await handler(request("/health", undefined, "Bearer undefined"))).status, 401);
  assert.equal((await handler(request("/health", undefined, "Bearer "))).status, 401);
  const unusable = createInterpreter({ ...env, APP_ACCESS_TOKEN_2: "short" });
  assert.equal((await unusable(request("/health", undefined, "Bearer short"))).status, 401);
});

test("a used-up allowance and a withdrawn model are told apart from a passing failure", async () => {
  const cases = [
    ["4006: you have used up your daily free allocation of 10,000 neurons", 429, /allowance/],
    ["5028: This model has been deprecated", 501, /Update your Worker/],
    ["Internal error", 503, /at the moment/],
  ];
  for (const [message, status, text] of cases) {
    const handler = createInterpreter({ ...env, AI: { async run() { throw new Error(message); } } });
    const response = await handler(request("/translate-gemma", JSON.stringify({ sourceLanguage: "zh", transcript: "你好" })));
    assert.equal(response.status, status);
    assert.match((await response.json()).error, text);
  }
});

test("context that Gemma repeats is dropped, a translation on several lines is kept whole", async () => {
  const limits = [];
  let output;
  const handler = createInterpreter({ ...env, AI: { async run(model, payload) {
    limits.push(payload.max_completion_tokens);
    return { response: output };
  } } });
  const ask = async (transcript, previous) => (await successfulJson(await handler(request("/translate-gemma",
    JSON.stringify({ sourceLanguage: "zh", transcript, previous }))))).translation;

  output = "早些时候见过。\n你好，王老师！\n\nSee you tomorrow.";
  assert.equal(await ask("明天见。", ["早些时候见过。", "你好，王老师"]), "See you tomorrow.");

  // Two lines of context and three lines of output, but none of them repeats anything.
  output = "First we take the bus.\nThen we walk for ten minutes.\n\nAfter that, we’re there.";
  assert.equal(await ask("先坐公交车，再走十分钟，就到了。", ["你好", "怎么去？"]),
    "First we take the bus. Then we walk for ten minutes. After that, we’re there.");
  // A line that is said twice is still an answer.
  output = "OK";
  assert.equal(await ask("好", ["OK"]), "OK");

  await ask("长".repeat(900), []);
  assert.ok(limits[0] < 300 && limits.at(-1) > 1000);
});

test("Whisper reports a language that is neither Mandarin nor English, and can be told which to use", async () => {
  const languages = [];
  const handler = createInterpreter({ ...env, AI: { async run(model, payload) {
    languages.push(payload.language);
    return { text: "Xin chào", transcription_info: { language: payload.language ?? "vi" } };
  } } });
  assert.deepEqual(await successfulJson(await handler(request("/transcribe-whisper", wav()))),
    { transcript: "Xin chào", hint: "", detected: "vi" });
  assert.equal((await successfulJson(await handler(request("/transcribe-whisper?language=en", wav())))).hint, "en");
  assert.deepEqual(languages, [undefined, "en"]);
});

test("base64 agrees with Node at every length", () => {
  const bytes = new Uint8Array(1001).map((_, i) => i * 31 + (i >> 3));
  for (const length of [0, 1, 2, 3, 4, 5, 6, 1000, 1001]) {
    assert.equal(base64(bytes.subarray(0, length)), Buffer.from(bytes.subarray(0, length)).toString("base64"));
  }
});
