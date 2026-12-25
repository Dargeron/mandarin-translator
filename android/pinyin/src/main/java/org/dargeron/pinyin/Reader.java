package org.dargeron.pinyin;

import static org.dargeron.pinyin.Lexicon.ADJECTIVE;
import static org.dargeron.pinyin.Lexicon.ADVERB;
import static org.dargeron.pinyin.Lexicon.CONJUNCTION;
import static org.dargeron.pinyin.Lexicon.IDIOM;
import static org.dargeron.pinyin.Lexicon.MEASURE;
import static org.dargeron.pinyin.Lexicon.NONE;
import static org.dargeron.pinyin.Lexicon.NOUN;
import static org.dargeron.pinyin.Lexicon.NUMBER;
import static org.dargeron.pinyin.Lexicon.PARTICLE;
import static org.dargeron.pinyin.Lexicon.PREPOSITION;
import static org.dargeron.pinyin.Lexicon.PRONOUN;
import static org.dargeron.pinyin.Lexicon.TIME;
import static org.dargeron.pinyin.Lexicon.VERB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads one text: cut into words, settle the characters that stand alone, apply tone sandhi. */
final class Reader {
    /** Kind of the single "word" that stands for punctuation or a line break. */
    private static final int BREAK = 100;
    /** Kind of a run of digits. */
    private static final int DIGITS = 101;
    /** Kind of a run of Latin letters. */
    private static final int LATIN = 102;
    private static final int UNKNOWN_COST = 230;

    private static final String NUMERALS = "零〇一二两三四五六七八九十百千万亿几半";
    private static final String POINTERS = "这那哪每各某整";
    private static final Set<String> MODALS = words("会 能 要 想 可 得 应该 肯 敢 可以 必须 愿意 需要 能够 应 该 是 有 没 没有 在 让 叫 使 去 来");
    private static final Set<String> MUST = words(
            "还 都 就 也 又 总 只 真 非 必须 可 肯定 一定 恐怕 大概 可能 怎么 至少 起码 先 再 你们 咱们 今天 明天 最 每次 每天 "
            + "所以 但是 可是 不过 因为 如果 那么 以后 然后 现在 待会儿 一会儿 等会儿 晚上 早上 下午 上午 到底 毕竟 反正 当然 其实 本来 有时候 看来 看样子");
    private static final Set<String> DEGREE = words(
            "很 太 最 更 真 好 挺 特别 非常 比较 这么 那么 多么 多 不 有点 有点儿 越来越 越 够 稍 稍微 过于 超 超级 十分 相当 极 更加 最好 没那么 不太 还是");
    private static final Set<String> PARTICLES = words("了 吗 呢 啊 吧 的 呀 嘛 啦 哦 哈 么");
    /** After 不 or 得 these finish a verb: 听不懂, 看得见. */
    private static final Set<String> COMPLEMENTS = words(
            "懂 见 到 着 完 动 清 起 开 下 上 出 进 住 掉 成 走 够 明白 清楚 起来 下去 下来 出来 出去 进去 进来 过来 过去 上去 上来 回来 回去 惯 起 及 准 透 停 太 过");
    private static final Set<String> TITLES = words(
            "先生 小姐 女士 老师 医生 大夫 经理 总 教授 太太 阿姨 叔叔 师傅 哥 姐 同学 主任 老板 局长 校长 律师 护士 警官 总经理 院长 奶奶 爷爷 大哥 大姐 伯伯 工");
    /** Surnames that rarely mean something else before a title or after 小 or 老. */
    private static final String SURNAMES =
            "王李张刘陈杨赵黄周吴徐孙胡朱高林何郭马罗梁宋郑谢韩唐冯于董萧程曹袁邓许傅沈曾彭吕苏卢蒋蔡贾丁魏薛叶阎余潘杜戴夏钟汪田任姜范方石姚谭廖邹熊金陆郝孔白崔康毛邱秦江史顾侯邵孟龙万段雷钱汤尹黎易常武乔贺赖龚文庞樊兰殷施陶洪翟安颜倪严牛温芦季俞章鲁葛伍韦申尤毕聂丛焦向柳邢路岳齐沿梅莫庄辛管祝左涂谷祁时舒耿牟卜詹关苗凌费纪靳盛童欧甄项曲成游阳裴席卫查屈鲍位覃霍翁隋植甘景薄单包司柏宁柯阮桂闵解强柴华车冉房边辜吉饶刁瞿戚丘古米池滕晋苑邬臧畅宫来嵺苟全褚廉简娄盖符奚木穆党燕郎邸冀谈姬屠连郜晏栾郁商蒙计喻揭窦迟宇敖糜鄢冷卓花仇艾蓝都巩稽井练仲乐虞卞封竺冼原官衣楚佟栗匡宗应台巫鞠僧桑荆谌银扬明沙薄伏岑习胥保和蔺";
    private static final String NICKNAMES = "王李张刘陈赵吴周徐孙胡朱郭何林罗郑梁谢宋唐许韩冯邓曹彭曾萧蔡潘袁董杨吕苏卢蒋沈";
    private static final Map<String, String> SURNAME_READINGS = Map.of("单", "shàn", "解", "xiè", "任", "rén",
            "曾", "zēng", "查", "zhā", "仇", "qiú", "区", "ōu", "盖", "gě", "华", "huà", "乐", "yuè");

    private final Lexicon lexicon;
    private final CharSequence original;
    /** Simplified, character by character, so offsets match the original. */
    private final char[] text;
    private final short[] syllables;

    private int count;
    private int[] starts;
    private int[] ends;
    private int[] kinds;
    private String[] forms;
    private boolean[] capital;
    private boolean[] attached;

    Reader(Lexicon lexicon, CharSequence original) {
        this.lexicon = lexicon;
        this.original = original;
        text = new char[original.length()];
        syllables = new short[text.length];
        for (int i = 0; i < text.length; i++) text[i] = lexicon.simplify(original.charAt(i));
        for (int i = 0; i < text.length; i++) {
            // Traditional 著 is zhù in a few words such as 著名, and otherwise the particle 着.
            boolean famous = i + 1 < text.length && in(text[i + 1], "名作称书者述")
                    || i > 0 && in(text[i - 1], "显名原巨论编专土卓拙合译");
            if (text[i] == '著' && !famous) text[i] = '着';
        }
        Arrays.fill(syllables, NONE);
    }

    /** One syllable per character of the text; null for anything that isn't Chinese. For tests. */
    String[] syllables() {
        tokens();
        String[] out = new String[text.length];
        for (int i = 0; i < out.length; i++) out[i] = syllables[i] == NONE ? null : lexicon.syllables[syllables[i]];
        return out;
    }

    private static Set<String> words(String list) {
        return new HashSet<>(Arrays.asList(list.split(" ")));
    }

    List<Token> tokens() {
        cut();
        capital = new boolean[count];
        attached = new boolean[count];
        for (int w = 0; w < count; w++) settle(w);
        for (int w = 0; w < count; w++) polish(w);
        sandhi();
        return build();
    }

    // Cutting

    private void cut() {
        int n = text.length;
        starts = new int[n];
        ends = new int[n];
        kinds = new int[n];
        forms = new String[n];
        int[] best = new int[n + 1];
        int[] length = new int[n];
        int[] word = new int[n];
        for (int from = 0; from < n; ) {
            if (!lexicon.known(text[from])) {
                from = cutOther(from);
                continue;
            }
            int to = from + 1;
            while (to < n && lexicon.known(text[to])) to++;
            best[to] = 0;
            for (int i = to - 1; i >= from; i--) {
                best[i] = Integer.MAX_VALUE;
                int limit = Math.min(Math.max(1, lexicon.longest(text[i])), to - i);
                for (int len = 1, hash = 0; len <= limit; len++) {
                    hash = hash * 31 + text[i + len - 1];
                    int found = lexicon.find(text, i, len, hash);
                    if (found < 0 && len > 1) continue;
                    int cost = best[i + len] + (found < 0 ? UNKNOWN_COST : lexicon.cost(found));
                    if (cost <= best[i]) {
                        best[i] = cost;
                        length[i] = len;
                        word[i] = found;
                    }
                }
            }
            for (int i = from; i < to; i += length[i]) {
                int w = addWord(i, i + length[i], word[i] < 0 ? Lexicon.OTHER : lexicon.kind(word[i]));
                if (length[i] == 1) {
                    syllables[i] = lexicon.reading(original.charAt(i), text[i]);
                } else {
                    lexicon.readings(word[i], text, i, syllables);
                    forms[w] = new String(text, i, length[i]);
                }
            }
            from = to;
        }
    }

    private int cutOther(int from) {
        int to = from + 1;
        char c = text[from];
        if (Character.isDigit(c)) {
            while (to < text.length && (Character.isDigit(text[to]) || ".,:/".indexOf(text[to]) >= 0)) to++;
            addWord(from, to, DIGITS);
        } else if (Character.isLetter(c)) {
            while (to < text.length && Character.isLetter(text[to]) && !lexicon.known(text[to])) to++;
            addWord(from, to, LATIN);
        } else if (c != ' ') {
            addWord(from, to, BREAK);
        }
        return to;
    }

    private int addWord(int from, int to, int kind) {
        starts[count] = from;
        ends[count] = to;
        kinds[count] = kind;
        return count++;
    }

    // Looking around

    private String form(int w) {
        if (w < 0 || w >= count || kinds[w] >= BREAK) return "";
        if (forms[w] == null) forms[w] = String.valueOf(text, starts[w], ends[w] - starts[w]);
        return forms[w];
    }

    private int kind(int w) {
        return w < 0 || w >= count ? BREAK : kinds[w];
    }

    private boolean is(int w, String words) {
        String form = form(w);
        if (form.isEmpty()) return false;
        for (int at = words.indexOf(form); at >= 0; at = words.indexOf(form, at + 1)) {
            int end = at + form.length();
            if ((at == 0 || words.charAt(at - 1) == ' ') && (end == words.length() || words.charAt(end) == ' ')) return true;
        }
        return false;
    }

    private char last(int w) {
        return kind(w) >= BREAK ? 0 : text[ends[w] - 1];
    }

    private char first(int w) {
        return kind(w) >= BREAK ? 0 : text[starts[w]];
    }

    private static boolean in(char c, String set) {
        return c != 0 && set.indexOf(c) >= 0;
    }

    /** End of the clause, or a particle that ends it. */
    private boolean closes(int w) {
        return kind(w) == BREAK || PARTICLES.contains(form(w));
    }

    private boolean verb(int w) {
        return kind(w) == VERB && !MODALS.contains(form(w));
    }

    private boolean counts(int w) {
        return kind(w) == NUMBER || kind(w) == DIGITS || in(last(w), NUMERALS);
    }

    /** One of the words appears earlier in the same clause. */
    private boolean before(int w, String words) {
        for (int i = w - 1; i >= 0 && kind(i) != BREAK; i--) {
            if (is(i, words)) return true;
        }
        return false;
    }

    private boolean after(int w, String characters) {
        for (int i = w + 1; i < count && kind(i) != BREAK; i++) {
            for (int c = starts[i]; c < ends[i]; c++) {
                if (characters.indexOf(text[c]) >= 0) return true;
            }
        }
        return false;
    }

    private void read(int w, String marked) {
        syllables[starts[w]] = lexicon.syllable(marked);
    }

    // Characters with several readings

    private void settle(int w) {
        if (kind(w) >= BREAK) return;
        if (is(w, "还给") && is(w - 1, "他 她 你 我 妈妈 爸爸 老板 老师") && kind(w + 1) == PRONOUN && kind(w + 2) == VERB) {
            read(w, "hái"); // 他还给我打电话
            return;
        }
        if (is(w, "这只 那只") && is(w + 1, "是 有 能 会 要 想 好 不 不过 是个 可以")) {
            syllables[starts[w] + 1] = lexicon.syllable("zhǐ");
        }
        if (is(w, "教会") && kind(w + 1) == PRONOUN) read(w, "jiāo");
        if (ends[w] - starts[w] > 1) return;
        int p = w - 1;
        int n = w + 1;
        char c = text[starts[w]];
        if (lexicon.settled(original.charAt(starts[w]))) return;
        switch (c) {
            case '得': read(w, possibleOrMust(w)); break;
            case '地': if (adverbial(w)) read(w, "de"); break;
            case '着':
                if (is(p, "不 得 没") && verb(p - 1) || is(n, "火 凉 急")
                        || kind(p) != VERB && is(n + 1, "急")) read(w, "zháo");
                break;
            case '了':
                if (is(p, "不 得") && kind(p - 1) == VERB && !is(p - 1, "是 有 要 可以")) read(w, "liǎo");
                break;
            case '为':
                if (in(last(p), "称作视变分改评命名选化列认译成被所颇极最更较") || before(w, "以 选 当选 称 叫 视 认 封 拜")
                        || is(n, "人") && !is(n + 1, "民 们 家") && kind(p) != VERB) read(w, "wéi");
                break;
            case '只':
                if (kind(n) == VERB && in(last(p), "这那")) break;
                if (kind(p) == DIGITS || in(last(p), NUMERALS) || in(last(p), "这那哪每整")) read(w, "zhī");
                break;
            case '落':
                if (before(w, "把 忘 忘了") && is(n, "在 家里 下 车上")) read(w, "là");
                break;
            case '种':
                if (in(last(p), NUMERALS) || kind(p) == DIGITS || in(last(p), POINTERS) || is(p, "多 种")) break;
                if (is(n, "了 着 过 的 满 上 下 在 点 点儿 些") 
                        || (kind(n) == NOUN || is(n, "地")) && kind(p) != ADJECTIVE) read(w, "zhòng");
                break;
            case '还': if (givesBack(w)) read(w, "huán"); break;
            case '长': if (grows(w)) read(w, "zhǎng"); break;
            case '调':
                if (before(w, "被") || is(n, "走 动 到 离")  && kind(n + 1) != ADJECTIVE && kind(n + 1) != ADVERB && !after(w, "度音声")) read(w, "diào");
                break;
            case '重':
                if (!closes(n) && kind(n) == VERB && !is(n, "是 有 要") && !is(p, "多") && !DEGREE.contains(form(p))) read(w, "chóng");
                break;
            case '行':
                if (in(last(p), "这那哪各") && !closes(n) && !is(n, "不") || counts(p) && !closes(p)) read(w, "háng");
                break;
            case '倒':
                if (in(last(p), "摔跌推晕撞病绊滑醉吓累打卧拉压") || is(n, "下 闭 塌 地")
                        || is(n, "了") && closes(n + 1) || closes(n) && is(p, "没 会 要 快 别")) read(w, "dǎo");
                break;
            case '空':
                if (is(p, "有 没 没有 抽 得 填 留") || is(n, "着 出")) read(w, "kòng");
                break;
            case '背':
                if (is(n, "着 起 上") && kind(n + 1) != PRONOUN) read(w, "bēi");
                break;
            case '干':
                if (after(w, "杯") || is(n, "坐 坐着 站 站着 等 等着 看着 瞪眼 笑") || DEGREE.contains(form(p)) && !is(p, "不 好 还是") || in(last(p), "晾晒擦吹烘烤风口嘴")
                        || (is(n, "了") && closes(n + 1) || closes(n)) && before(w, "衣服 裤子 袜子 头发 毛巾 地 墙 油漆 被子 鞋 鞋子 皮肤 眼睛 喉咙 嗓子")) {
                    read(w, "gān");
                }
                break;
            case '假':
                if (before(w, "请 放 休 度 请了 放了 休了 病 产 年")) read(w, "jià");
                break;
            case '觉':
                if (before(w, "睡 睡了 睡个 睡过 睡好") || is(p, "午")) read(w, "jiào");
                break;
            case '量':
                if (is(n, "一下 了 体温 血压 身高 尺寸 一 量 过")) read(w, "liáng");
                break;
            case '数':
                if (is(n, "到 一下 完 错 清 清楚 着 了 数")) break;
                if (counts(p) || kind(p) == MEASURE || in(last(p), POINTERS) || in(last(p), "的个")) read(w, "shù");
                break;
            case '弹': if (kind(p) == MEASURE || is(p, "颗 枚")) read(w, "dàn"); break;
            case '吐': if (is(n, "出 舌头 痰 槽 字")) read(w, "tǔ"); break;
            case '转': if (after(w, "圈") || is(n, "来 晕") || before(w, "绕 绕着 围 围着")) read(w, "zhuàn"); break;
            case '中':
                if (in(last(p), "打猜看说射命没") || is(n, "了 奖 毒 计")) read(w, "zhòng");
                break;
            case '喂': if (kind(p) == BREAK && kind(n) == BREAK) read(w, "wéi"); break;
            case '系':
                if (is(n, "鞋带 领带 安全带 着 紧 了 围巾")) read(w, "jì");
                break;
            case '炸': if (is(n, "鸡 鱼 虾 酱 薯条 油条 东西 鸡翅 着")) read(w, "zhá"); break;
            case '扇': if (is(n, "扇子 风 了 着")) read(w, "shān"); break;
            case '处': if (is(n, "得 不")) read(w, "chǔ"); break;
            case '盛': if (is(n, "饭 汤 菜 了 一 点 点儿 满 碗")) read(w, "chéng"); break;
            case '钉': if (kind(p) == MEASURE || is(n, "子")) read(w, "dīng"); break;
            case '卷': if (kind(p) == MEASURE || is(p, "试")) read(w, "juàn"); break;
            case '圈': if (is(p, "羊 猪")) read(w, "juàn"); break;
            case '挑': if (is(n, "战 起 拨")) read(w, "tiǎo"); break;
            case '降': if (is(p, "投")) read(w, "xiáng"); break;
            case '应': if (is(n, "对 付 用 邀 聘")) read(w, "yìng"); break;
            case '冲': if (is(n, "着 我 他 你")) read(w, "chòng"); break;
            case '朝': if (kind(n) == NOUN && is(n, "夕")) read(w, "zhāo"); break;
            case '子': if (kind(p) == NOUN) neutral(w, "zi"); else read(w, "zǐ"); break;
            case '儿':
                if (p >= 0 && kinds[p] < BREAK && !is(n, "子 媳 女") && !closes(p) && !is(p, "一 二 三 个 的 小")) {
                    neutral(w, "r");
                }
                break;
            case '个':
                if (counts(p) || in(last(p), "这那哪几每半多整") || is(p, "有 是 吃 买 找 打 换 说 睡 洗 喝 帮 开 做")) read(w, "ge");
                break;
            case '过':
                if (kind(p) == VERB && !is(p, "要 会 能 可以 再 没 没有 不 得 让 在") && !in(last(p), "走路经穿飞跑越超通渡度熬难跨翻错放绕转跳闯")
                        && !is(n, "马路 河 桥 生日 年 春节 日子 街 夜 来 去 得 不 路口")) {
                    neutral(w, "guo");
                }
                break;
            default: break;
        }
    }

    private void neutral(int w, String marked) {
        read(w, marked);
        attached[w] = true;
    }

    /** 得 after a verb is de, before one it is děi, and before a prize or an illness it is dé. */
    private String possibleOrMust(int w) {
        int p = w - 1;
        int n = w + 1;
        boolean gains = is(n, "了 过") || in(first(n), "奖第病癌胜") || is(n, "冠军 亚军 感冒 流感 重病 金牌 高分 满分") || kind(n) == DIGITS;
        if (kind(p) == BREAK) return gains ? "dé" : "děi";
        if (kind(n) == BREAK) return "de";
        boolean must = kind(p) == PRONOUN && !is(p, "怎么") || kind(p) == TIME || MUST.contains(form(p))
                || kind(p) == CONJUNCTION;
        if (must) return gains ? "dé" : "děi";
        if (kind(p) == NOUN || kind(p) == LATIN) {
            boolean result = kind(n) == ADJECTIVE || kind(n) == ADVERB || DEGREE.contains(form(n));
            return result && ends[p] - starts[p] == 1 ? "de" : kind(n) == VERB || counts(n) || kind(n) == PREPOSITION || is(n, "把 给 先 再 多 早点 赶紧 赶快 快点") ? "děi" : "de";
        }
        return "de";
    }

    /** 地 after a description and before what is done: 慢慢地走. */
    private boolean adverbial(int w) {
        int p = w - 1;
        int n = w + 1;
        if (kind(p) >= BREAK || closes(n)) return false;
        boolean doubled = ends[p] - starts[p] == 1 && p > 0 && ends[p - 1] == starts[p] && last(p - 1) == last(p);
        if (ends[p] - starts[p] < 2 && !doubled) return false;
        if (kind(p) == PRONOUN || kind(p) == MEASURE || kind(p) == PARTICLE || kind(p) == TIME) return false;
        if (kind(p) == IDIOM || kind(p) == ADVERB || kind(p) == ADJECTIVE || doubled) return true;
        return kind(n) == VERB || kind(n) == ADVERB || kind(n) == PREPOSITION || is(n, "把 被 向 对 跟 往");
    }

    /** 还 as "to give back" (huán) rather than "still" (hái). */
    private boolean givesBack(int w) {
        int n = w + 1;
        if (closes(n)) return true;
        if (is(n, "钱 书 债 款 贷 清 完 回 人情 贷款 车 房贷 钥匙")) return true;
        if (kind(n) == PRONOUN && in(first(n), "我你您他她它")) {
            // 还你钱 and 还他, but 还我来吧
            return kind(n + 1) != VERB && kind(n + 1) != ADVERB;
        }
        if (kind(n) == NUMBER || kind(n) == DIGITS) {
            for (int i = n + 1; i <= n + 2; i++) if (is(i, "块 元 万 钱 块钱")) return true;
        }
        return false;
    }

    /** 长 as "to grow" (zhǎng) rather than "long" (cháng). */
    private boolean grows(int w) {
        int p = w - 1;
        int n = w + 1;
        if (DEGREE.contains(form(p)) && !is(p, "不 还是")) return false;
        if (is(n, "得 出 大 高 在 胖 满 成 着 过 个 什么 不 痘痘 虫 肉 草 牙 毛")) return true;
        if (is(n, "了")) return !closes(n + 1);
        return is(p, "没 会 又 正 在 刚 再 还 继续 慢慢 能 不会 已经") && closes(n);
    }

    // Names and small words

    private void polish(int w) {
        if (kind(w) >= BREAK) return;
        String form = form(w);
        if (form.length() == 1 && ends[w] - starts[w] == 1) {
            char c = form.charAt(0);
            boolean follows = w > 0 && kinds[w - 1] < BREAK && ends[w - 1] == starts[w];
            if (SURNAMES.indexOf(c) >= 0 && TITLES.contains(form(w + 1)) && !in(c, "来都和应全")) {
                capital[w] = true;
                String surname = SURNAME_READINGS.get(form);
                if (surname != null) read(w, surname);
            } else if (NICKNAMES.indexOf(c) >= 0 && follows && is(w - 1, "小 老")) {
                capital[w] = true;
                capital[w - 1] = true;
            }
            if (!follows) return;
            if (in(c, "了着") && kind(w - 1) == VERB && lexicon.tones[syllables[starts[w]]] == 5) attached[w] = true;
            if (c == '们') attached[w] = true;
            // 看看, 试试: the second one is light.
            if (kind(w) == VERB && last(w - 1) == c && ends[w - 1] - starts[w - 1] == 1) lighten(starts[w]);
        }
    }

    private void lighten(int at) {
        String marked = lexicon.syllables[syllables[at]];
        StringBuilder plain = new StringBuilder(marked.length());
        for (int i = 0; i < marked.length(); i++) {
            char c = marked.charAt(i);
            int mark = "āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ".indexOf(c);
            plain.append(mark < 0 ? c : "aeiouü".charAt(mark / 4));
        }
        try {
            syllables[at] = lexicon.syllable(plain.toString());
        } catch (IllegalArgumentException e) {
            // No such light syllable in the dictionary: keep the tone.
        }
    }

    // Tone sandhi of 不 and 一

    private int tone(int at) {
        return at >= text.length || syllables[at] == NONE ? 0 : lexicon.tones[syllables[at]];
    }

    private void sandhi() {
        short bu4 = lexicon.syllable("bù");
        short yi1 = lexicon.syllable("yī");
        for (int w = count - 1; w >= 0; w--) {
            if (kinds[w] >= BREAK) continue;
            for (int i = ends[w] - 1; i >= starts[w]; i--) {
                int next = tone(i + 1);
                if (text[i] == '不' && syllables[i] == bu4) {
                    if (lightNot(w, i)) syllables[i] = lexicon.syllable("bu");
                    else if (next == 4) syllables[i] = lexicon.syllable("bú");
                } else if (text[i] == '一' && syllables[i] == yi1) {
                    boolean closing = i == ends[w] - 1 && ends[w] - starts[w] > 1;
                    if (closing || next == 0 || counting(i, i > starts[w] || ends[w] - starts[w] == 1)) continue;
                    if (i > 0 && i + 1 < text.length && text[i - 1] == text[i + 1] && kinds[w] != BREAK && single(i - 1) && single(i + 1)) {
                        syllables[i] = lexicon.syllable("yi"); // 看一看
                    } else if (next == 4 || text[i + 1] == '个') {
                        syllables[i] = lexicon.syllable("yí");
                    } else if (next != 5) {
                        syllables[i] = lexicon.syllable("yì");
                    }
                }
            }
        }
    }

    /** The character is a word of its own that is a verb. */
    private boolean single(int at) {
        for (int w = 0; w < count; w++) {
            if (starts[w] <= at && at < ends[w]) return kinds[w] == VERB || ends[w] - starts[w] == 3;
        }
        return false;
    }

    /** 不 between two halves of a question (去不去) or before a result (听不懂) is light. */
    private boolean lightNot(int w, int at) {
        int p = w - 1;
        int n = w + 1;
        if (ends[w] - starts[w] == 3 && at == starts[w] + 1) {
            return in(text[at + 1], "懂见到了着完动清起开下上出进住掉成走够"); // 赶不上
        }
        if (ends[w] - starts[w] > 1) {
            // 赶不上车, cut as 赶 + 不上 + 车
            return at == starts[w] && ends[w] - starts[w] == 2 && in(text[at + 1], "懂见到了着完动清起开下上出进住掉成")
                    && verb(p) && ends[p] - starts[p] == 1 && !is(p, "说 怕");
        }
        if (kind(p) >= BREAK || kind(n) >= BREAK) return false;
        if (first(p) == first(n) && ends[p] - starts[p] <= ends[n] - starts[n]) return true;
        if (ends[p] - starts[p] > 2 || !verb(p) || is(p, "说 觉得 知道 怕 喜欢 希望 怎么 感觉")) return false;
        if (COMPLEMENTS.contains(form(n)) || is(n, "了") && tone(at + 1) == 3) return true;
        // 赶不上车, where 上车 is a word
        return ends[p] - starts[p] == 1 && kind(n) == VERB && in(first(n), "懂见到完起上出进住掉成够");
    }

    /** 一 as a number, a date or an ordinal keeps its first tone. */
    private boolean counting(int at, boolean related) {
        // In 下周一起去, the 一 belongs to 一起 and not to 周一.
        char before = at == 0 || !related ? 0 : text[at - 1];
        char next = text[at + 1];
        if (before == '从' && in(next, "数到开")) return true;
        if (in(before, "第初期周拜零〇一二三四五六七八九十")) return true;
        if (in(next, "一二三四五六七八九零〇月号楼班")) return true;
        return next == '年' && at + 2 < text.length && text[at + 2] == '级';
    }

    // Output

    private List<Token> build() {
        ArrayList<Token> tokens = new ArrayList<>(count);
        for (int w = 0; w < count; w++) {
            if (kinds[w] >= BREAK) continue;
            int from = starts[w];
            int to = ends[w];
            int split = split(w);
            if (split > 0) {
                tokens.add(new Token(from, from + split, spell(from, from + split, capital[w]), attached[w]));
                from += split;
            }
            // An r belongs to the syllable before it: 花 + 儿 is huār.
            boolean r = w + 1 < count && kinds[w + 1] < BREAK && ends[w + 1] - starts[w + 1] == 1
                    && starts[w + 1] == to && isR(starts[w + 1]);
            if (r) to++;
            tokens.add(new Token(from, to, spell(from, to, capital[w] || capitalised(from, to)), attached[w] && split == 0));
            if (r) w++;
        }
        return tokens;
    }

    private String spell(int from, int to, boolean capital) {
        StringBuilder out = new StringBuilder((to - from) * 6);
        for (int i = from; i < to; i++) {
            String syllable = lexicon.syllables[syllables[i]];
            if (out.length() > 0 && "aāáǎàoōóǒòeēéěè".indexOf(syllable.charAt(0)) >= 0) out.append('’');
            out.append(syllable);
        }
        if (capital) out.setCharAt(0, Character.toUpperCase(out.charAt(0)));
        return out.toString();
    }

    /**
     * Dictionaries list phrases such as 打电话 and 两个 that are easier to read as two words. Returns
     * how many characters go in the first one, or 0 to keep the word whole.
     */
    private int split(int w) {
        int length = ends[w] - starts[w];
        int at = starts[w];
        if (length >= 2 && text[at] == '还' && length <= 3 && in(text[at + 1], "没在会能想要行钱书债款有给可")) return 1;
        if (length == 2) {
            if (text[at + 1] == '只' && in(text[at], "这那哪")) return 1;
            return in(text[at], NUMERALS) && in(text[at + 1], "个次年天岁块分号度米元位只条张件句本点") && !(text[at] == '一' && text[at + 1] == '点')
                    || in(text[at], NUMERALS) && in(text[at + 1], "月") ? 1 : 0;
        }
        if (length != 3 || kinds[w] == NOUN || kinds[w] == ADVERB) return 0;
        if (in(text[at + 1], "不得一")) return 0;
        if (kinds[w] != VERB && kinds[w] != IDIOM && !in(text[at], "没有不打")) return 0;
        int rest = lexicon.find(text, at + 1, 2, text[at + 1] * 31 + text[at + 2]);
        return rest >= 0 && lexicon.cost(rest) < 165 ? 1 : 0;
    }

    private boolean isR(int at) {
        return text[at] == '儿' && "r".equals(lexicon.syllables[syllables[at]]);
    }

    private boolean capitalised(int from, int to) {
        int hash = 0;
        for (int i = from; i < to; i++) hash = hash * 31 + text[i];
        int word = lexicon.find(text, from, to - from, hash);
        return word >= 0 && lexicon.capitalised(word);
    }
}
