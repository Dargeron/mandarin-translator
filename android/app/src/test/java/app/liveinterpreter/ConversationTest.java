package app.liveinterpreter;

import static app.liveinterpreter.Shots.await;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Handler;
import android.os.Looper;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Runs the whole path from a recorded clip to a stored, translated line against a local server. */
@RunWith(RobolectricTestRunner.class)
@Config(application = TestApp.class, sdk = 35)
public final class ConversationTest {
    private LiveApp app;
    private FakeWorker worker;
    private BackendClient client;

    @Before
    public void start() throws Exception {
        TestApp.packAvailable = true;
        app = (LiveApp) RuntimeEnvironment.getApplication();
        await(() -> app.conversation.restored());
        worker = new FakeWorker();
        // The body of a test clip is its transcript.
        worker.answers.put("/transcribe-whisper", (query, body) ->
                new JSONObject().put("transcript", new String(body, "UTF-8")).put("hint", "").toString());
        worker.answers.put("/translate-gemma", (query, body) -> {
            JSONObject input = new JSONObject(new String(body, "UTF-8"));
            return new JSONObject().put("sourceLanguage", input.getString("sourceLanguage"))
                    .put("translation", "<" + input.getString("transcript") + ">").toString();
        });
        client = worker.client();
        app.connect(client, "http://127.0.0.1:" + worker.port(), FakeWorker.CODE, Prefs.GEMMA);
    }

    @After
    public void stop() {
        worker.close();
    }

    private void say(String text, boolean more) {
        app.conversation.clip(client, text.getBytes(java.nio.charset.StandardCharsets.UTF_8), more);
    }

    private void settle() {
        await(() -> app.conversation.unfinished() == 0);
    }

    private List<String> texts() {
        return app.conversation.lines.stream().map(line -> line.text + "|" + line.translated).collect(Collectors.toList());
    }

    private TranscriptStore.Current stored() throws Exception {
        app.conversation.storeChanges();
        return app.disk.submit(() -> app.store.current()).get();
    }

    @Test
    public void linesAreWrittenDownTranslatedAndStored() throws Exception {
        say("你好", false);
        say("How are you?", false);
        settle();
        assertEquals(List.of("你好|<你好>", "How are you?|<How are you?>"), texts());
        assertEquals("你好", app.conversation.lines.get(0).chinese());
        assertEquals("<How are you?>", app.conversation.lines.get(1).chinese());
        TranscriptStore.Current current = stored();
        assertEquals(2, current.rows.size());
        assertEquals("<你好>", current.rows.get(0).translated);
        assertFalse(current.saved);
        assertEquals("a draft stays out of History", 0, app.store.history().size());
    }

    @Test
    public void slowAnswersDontChangeTheOrder() throws Exception {
        CountDownLatch first = new CountDownLatch(1);
        worker.answers.put("/transcribe-whisper", (query, body) -> {
            String text = new String(body, "UTF-8");
            if (text.equals("一")) first.await();
            else first.countDown();
            return new JSONObject().put("transcript", text).toString();
        });
        for (String text : new String[] {"一", "二", "三", "四"}) say(text, false);
        settle();
        assertEquals(List.of("一|<一>", "二|<二>", "三|<三>", "四|<四>"), texts());
    }

    @Test
    public void clipsOfOnePhraseBecomeOneLine() throws Exception {
        app.microphone.start(false);
        say("我本来想", true);
        await(() -> app.conversation.lines.size() == 1);
        assertEquals("the words are there before the line is over", Line.State.OPEN, app.conversation.lines.get(0).state);
        assertEquals("我本来想", app.conversation.lines.get(0).chinese());
        say("约大家。", true);
        app.conversation.lineEnded();
        say("OK.", false);
        settle();
        assertEquals(List.of("我本来想约大家。|<我本来想约大家。>", "OK.|<OK.>"), texts());
        app.microphone.stop();
    }

    @Test
    public void aPauseIsNotAFullStop() {
        assertEquals("我本来想，", Conversation.unfinished("我本来想。"));
        assertEquals("你好吗？", Conversation.unfinished("你好吗？"));
        assertEquals("I was going to", Conversation.unfinished("I was going to..."));
        assertEquals("I agree.", Conversation.unfinished("I agree."));
        app.microphone.start(false);
        say("我本来想。", true);
        say("明天去。", true);
        app.conversation.lineEnded();
        settle();
        assertEquals(List.of("我本来想，明天去。|<我本来想，明天去。>"), texts());
        app.microphone.stop();
    }

    @Test
    public void aChangeOfLanguageStartsANewLine() {
        app.microphone.start(false);
        say("我们走吧", true);
        say("Wait for me", true);
        app.conversation.lineEnded();
        settle();
        assertEquals(List.of("我们走吧|<我们走吧>", "Wait for me|<Wait for me>"), texts());
        app.microphone.stop();
    }

    @Test
    public void aBusyServerIsAskedAgain() {
        AtomicInteger tries = new AtomicInteger();
        worker.answers.put("/transcribe-whisper", (query, body) ->
                tries.incrementAndGet() < 3 ? "503" : "{\"transcript\":\"终于\"}");
        say("x", false);
        settle();
        assertEquals(List.of("终于|<终于>"), texts());
        assertEquals(3, tries.get());
    }

    @Test
    public void wordsWaitForTheConnectionToComeBack() throws Exception {
        int port = worker.port();
        worker.close();
        say("还在吗", false);
        await(() -> app.conversation.offline());
        worker = new FakeWorker(port, Map.of(
                "/transcribe-whisper", (query, body) -> "{\"transcript\":\"还在吗\"}",
                "/translate-gemma", (query, body) -> "{\"sourceLanguage\":\"zh\",\"translation\":\"Still there?\"}"));
        settle();
        assertEquals(List.of("还在吗|Still there?"), texts());
        assertFalse(app.conversation.offline());
    }

    @Test
    public void aRefusedCodeIsReportedOnce() {
        worker.answers.put("/transcribe-whisper", (query, body) -> "403 Check the app access code in Settings.");
        say("一", false);
        say("二", false);
        settle();
        assertEquals(1, app.conversation.lines.size());
        assertTrue(app.conversation.lines.get(0).notice);
        assertEquals("Check the app access code in Settings.", app.conversation.lines.get(0).note);
        assertEquals("not repeated", 2, worker.requests.get());
    }

    @Test
    public void theDeviceTranslatesWhenTheAllowanceIsGone() {
        worker.answers.put("/translate-gemma", (query, body) -> "429 Today’s Workers AI allowance is used up.");
        app.conversation.preparePack();
        await(() -> app.conversation.packReady);
        say("你好", false);
        settle();
        assertEquals(List.of("你好|[en] 你好"), texts());
        assertTrue(app.conversation.lines.get(0).google);
        assertTrue(app.conversation.usesBackup());
    }

    @Test
    public void aLineWithoutTranslationCanBeTranslatedLater() {
        TestApp.packAvailable = false;
        worker.answers.put("/translate-gemma", (query, body) -> "400");
        say("你好", false);
        settle();
        Line line = app.conversation.lines.get(0);
        assertFalse(line.translated());
        assertFalse(line.note.isEmpty());
        worker.answers.put("/translate-gemma", (query, body) -> "{\"sourceLanguage\":\"zh\",\"translation\":\"Hello\"}");
        app.conversation.retryGemma();
        app.conversation.translateAgain(line);
        settle();
        assertEquals("Hello", line.translated);
    }

    @Test
    public void processDeathLosesNothing() throws Exception {
        say("第一句", false);
        say("Second line", false);
        settle();
        TranscriptStore.Current current = stored();
        Conversation reborn = new Conversation(app, new Handler(Looper.getMainLooper()));
        reborn.restore(current);
        assertEquals(2, reborn.lines.size());
        assertEquals("<Second line>", reborn.lines.get(1).translated);
        assertTrue(reborn.lines.get(1).gemma);
        assertNull("nothing is written twice", changesOf(reborn));
        reborn.keep();
        await(() -> app.store.history().size() == 1);
        assertEquals(2, app.store.history().get(0).count);
    }

    /** The first line whose stored copy is out of date. */
    private static Line changesOf(Conversation conversation) {
        for (Line line : conversation.lines) if (!line.row().equals(line.stored)) return line;
        return null;
    }

    @Test
    public void aSavedConversationKeepsGrowingInHistory() throws Exception {
        say("一", false);
        settle();
        app.conversation.keep();
        assertTrue(stored().saved);
        say("二", false);
        settle();
        stored();
        assertEquals(1, app.store.history().size());
        assertEquals(2, app.store.history().get(0).count);
        app.conversation.startOver();
        assertNull(stored());
        assertEquals("kept", 1, app.store.history().size());
        assertEquals(0, app.conversation.lines.size());
    }

    @Test
    public void startingOverDeletesADraftAndIgnoresLateAnswers() throws Exception {
        CountDownLatch late = new CountDownLatch(1);
        say("旧的", false);
        settle();
        worker.answers.put("/transcribe-whisper", (query, body) -> {
            late.await();
            return "{\"transcript\":\"太晚了\"}";
        });
        say("x", false);
        app.conversation.startOver();
        late.countDown();
        Thread.sleep(200);
        settle();
        assertEquals(List.of(), texts());
        assertNull(stored());
        assertEquals(0, app.store.history().size());
    }

    @Test
    public void databasesOfTheOldAppAreUpgraded() {
        app.store.close();
        java.io.File file = app.getDatabasePath("transcripts.db");
        android.database.sqlite.SQLiteDatabase.deleteDatabase(file);
        file.getParentFile().mkdirs();
        try (android.database.sqlite.SQLiteDatabase old = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null)) {
            old.execSQL("CREATE TABLE conversations(id INTEGER PRIMARY KEY AUTOINCREMENT, started INTEGER, lines INTEGER, preview TEXT)");
            old.execSQL("CREATE TABLE captions(parent INTEGER REFERENCES conversations(id) ON DELETE CASCADE, pos INTEGER, original TEXT, translated TEXT, google INTEGER, source TEXT, PRIMARY KEY(parent,pos))");
            old.execSQL("INSERT INTO conversations(started,lines,preview) VALUES(5,1,'你好')");
            old.execSQL("INSERT INTO captions VALUES(1,0,'你好','Hello',1,'zh')");
            old.setVersion(1);
        }
        TranscriptStore store = new TranscriptStore(app);
        assertEquals(1, store.history().size());
        TranscriptStore.Row row = store.read(1).get(0);
        assertEquals(new TranscriptStore.Row("你好", "Hello", "zh", TranscriptStore.GOOGLE), row);
        assertNull(store.current());
        assertNotNull(store);
        store.close();
    }

    @Test
    public void connectionsAreReused() throws Exception {
        worker.answers.put("/transcribe-whisper", (query, body) -> "{\"transcript\":\"好\"}");
        for (int i = 0; i < 20; i++) client.transcribe(new byte[100_000]);
        assertEquals(20, worker.requests.get());
        assertEquals("one connection for all", 1, worker.connections.size());
    }
}
