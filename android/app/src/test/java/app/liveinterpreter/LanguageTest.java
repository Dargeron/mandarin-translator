package app.liveinterpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class LanguageTest {
    @Test
    public void directionFollowsTheMainLanguage() {
        assertEquals("zh", Language.source("我们在 Starbucks 门口见吧。", ""));
        assertEquals("en", Language.source("Let's try the 火锅 place on Main Street.", ""));
        assertEquals("en", Language.source("OK", ""));
        assertEquals("", Language.source("123!", "zh"));
        assertEquals("en", Language.source("你好 hello there", "en"));
    }

    @Test
    public void otherScriptsAreMistakes() {
        assertTrue(Language.wrongScript("До завтра."));
        assertTrue(Language.wrongScript("안녕하세요"));
        assertTrue(Language.wrongScript("ありがとうございます"));
        assertTrue(Language.wrongScript("明日は学校に行きます"));
        assertFalse(Language.wrongScript("明天去学校。"));
        assertFalse(Language.wrongScript("It’s 3:00 — café!"));
        assertFalse(Language.wrongScript(""));
    }

    @Test
    public void aWrongGuessIsRetried() {
        assertEquals("zh", Language.retry("До завтра.", ""));
        assertEquals("zh", Language.retry("Xin chào", "vi"));
        assertEquals("", Language.retry("明天见", "yue"));
        assertEquals("en", Language.retry("Goede morgen", "nl"));
        assertEquals("", Language.retry("Good morning", ""));
        assertEquals("", Language.retry("", "ja"));
    }

    @Test
    public void videoCreditsAreNotSpeech() {
        assertTrue(Language.phantom("请不吝点赞 订阅 转发 打赏支持明镜与点点栏目"));
        assertTrue(Language.phantom("字幕由Amara.org社区提供"));
        assertTrue(Language.phantom("Thanks for watching!"));
        assertFalse(Language.phantom("谢谢你来看我。"));
        assertFalse(Language.phantom("Thanks for watching the kids yesterday."));
        assertFalse(Language.phantom("谢谢"));
    }
}
