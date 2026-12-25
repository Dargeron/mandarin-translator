package org.dargeron.pinyin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Random;
import org.junit.BeforeClass;
import org.junit.Test;

public final class PinyinTest {
    private static Pinyin pinyin;

    @BeforeClass
    public static void load() throws IOException {
        pinyin = Pinyin.load();
    }

    private static void reads(String text, String expected) {
        assertEquals(expected, pinyin.line(text));
    }

    @Test
    public void wordsSettleTheirCharacters() {
        reads("银行", "yínháng");
        reads("行走", "xíngzǒu");
        reads("长大", "zhǎngdà");
        reads("很长", "hěn cháng");
        reads("重新", "chóngxīn");
        reads("觉得", "juéde");
        reads("睡觉", "shuìjiào");
        reads("了解", "liǎojiě");
        reads("还是", "háishi");
        reads("还书", "huán shū");
    }

    @Test
    public void sandhiOfBuAndYi() {
        reads("不是", "búshì");
        reads("不好", "bùhǎo");
        reads("一起", "yìqǐ");
        reads("一样", "yíyàng");
        reads("一个人", "yí ge rén");
        reads("第一次", "dìyīcì");
        reads("十一月一号", "shíyīyuè yī hào");
        reads("不一样", "bù yíyàng");
    }

    @Test
    public void punctuationLatinAndDigits() {
        reads("我用iPhone 15打电话。", "wǒ yòng iPhone 15 dǎ diànhuà.");
        reads("他说：“好！”", "tā shuō: “hǎo!”");
        reads("3点30分，在A座见", "3 diǎn 30 fēn, zài A zuò jiàn");
        reads("OK，没问题", "OK, méi wèntí");
        reads("", "");
        reads("Hello, world", "Hello, world");
        reads("价格是3.5元", "jiàgé shì 3.5 yuán");
    }

    @Test
    public void erhuaApostrophesAndNames() {
        reads("花儿", "huār");
        reads("女儿", "nǚ’ér");
        reads("西安", "Xī’ān");
        reads("我在北京学中文", "wǒ zài Běijīng xué Zhōngwén");
        reads("任老师和单先生", "Rén lǎoshī hé Shàn xiānsheng");
    }

    @Test
    public void traditionalCharacters() {
        assertEquals(pinyin.line("我们还没决定，你觉得呢？"), pinyin.line("我們還沒決定，你覺得呢？"));
        reads("著名", "zhùmíng");
        reads("看著他", "kànzhe tā");
        reads("乾杯", "gānbēi");
        reads("頭髮", "tóufa");
    }

    @Test
    public void tokensCoverEveryChineseCharacterOnce() {
        String text = "昨天3点，我跟Tom一块儿去了那儿的银行。\n还没还钱呢！";
        List<Token> tokens = pinyin.annotate(text);
        int at = 0;
        for (Token token : tokens) {
            for (; at < token.start; at++) assertFalse(pinyin.hasChinese(text.substring(at, at + 1)));
            assertTrue(token.end > token.start);
            assertFalse(token.pinyin.isEmpty());
            at = token.end;
        }
    }

    @Test
    public void anyTextIsSafe() {
        Random random = new Random(7);
        String common = "的一是不了在人有我他这个们中来上大为和国地到以说时要就出会可也你对生能而子那得于着下自之年过发后作里用道行所然家种事成方多经么去法学如都同现当没动面起看定天分还进好小部其些主样理心她本前开但因只从想实日军者意无力它与长把机十民第公此已工使情明性知全三又关点正业外将两高间由问很最重并物手应战向头文体政美相见被利什二等产或新己制身果加西斯月话合回特代内信表化老给世位次度门任常先海通教儿原东声提立及比员解水名真论处走义各入几口认条平系气题活尔更别打女变四神总何电数安少报才结反受目太量再感建务做接必场件计管期市直德资命山金指克许统区保至队形社便空决治展马科司五基眼书非则听白却界达光放强即像难且权思王象完设式色路记南品住告类求据程北边死张该交规万取拉格望觉术领共确传师观清今切院让识候带导争运，。？！a1 \uD840\uDC0B\n";
        for (int i = 0; i < 20_000; i++) {
            StringBuilder text = new StringBuilder();
            for (int n = random.nextInt(24); n > 0; n--) text.append(common.charAt(random.nextInt(common.length())));
            pinyin.line(text);
        }
    }

    @Test
    public void speed() throws IOException {
        long start = System.nanoTime();
        Pinyin fresh = Pinyin.load();
        double load = (System.nanoTime() - start) / 1e6;
        String line = "我本来想约大家明天下午三点在地铁站见，但听说那边在修路，从出口到图书馆得绕一大圈。";
        start = System.nanoTime();
        fresh.annotate(line);
        double first = (System.nanoTime() - start) / 1e6;
        int tokens = 0;
        for (int i = 0; i < 20_000; i++) tokens += pinyin.annotate(line).size();
        start = System.nanoTime();
        for (int i = 0; i < 20_000; i++) tokens += pinyin.annotate(line).size();
        double warm = (System.nanoTime() - start) / 1e6 / 20_000;
        System.out.printf("load %.0f ms, first line %.2f ms, warm line of %d characters %.4f ms (%d)%n",
                load, first, line.length(), warm, tokens);
        assertTrue(warm < 2);
    }
}
