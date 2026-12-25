#!/usr/bin/env python3
"""Builds pinyin/src/main/resources/org/dargeron/pinyin/pinyin.bin.

Sources (none are committed; pass their paths):
  --cedict   CC-CEDICT, cedict_1_0_ts_utf-8_mdbg.txt.gz      CC BY-SA 4.0
  --jieba    dict.txt from the PyPI package jieba 0.42.1      MIT
  --pypinyin directory holding the unpacked pypinyin 0.56.0   MIT

  pip download --no-deps jieba==0.42.1 pypinyin==0.56.0
  python3 build_pinyin.py --cedict cedict.gz --jieba jieba/dict.txt --pypinyin site/ --out pinyin.bin

Format (big-endian). Columns are stored one after another because they compress better that way:
  "PY02"
  u16 count, then per syllable: u8 tone, u8 length, UTF-8 text with its tone mark
  u16 count of characters; code points as u16[]; syllable ids as u16[]
  u16 count of traditional forms; code points as u16[]; simplified code points as u16[];
      syllable id as u16[] (0xffff unless the traditional form settles the reading)
  u32 word count; u8 shared-prefix lengths; u8 suffix lengths;
      u32 suffix character count; their high bytes; their low bytes;
      u8 cost (-ln p, times 12); u8 part of speech, with bit 7 for "capitalised"
  u32 count of words that don't read as the sum of their characters; word index deltas as u16[];
      then the syllable ids of every character in those words as u16[]
"""
import argparse, collections, gzip, math, os, re, struct, sys

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from overrides import BLOCK, CHARS, EXTRA, WORDS

HAN = re.compile(r"^[\u3007\u3400-\u4dbf\u4e00-\u9fff]+$")
POS = {"x": 0, "n": 1, "v": 2, "a": 3, "d": 4, "r": 5, "m": 6, "q": 7, "p": 8, "u": 9, "c": 10, "t": 11, "i": 12}
MARKS = {"a": "āáǎà", "e": "ēéěè", "i": "īíǐì", "o": "ōóǒò", "u": "ūúǔù", "ü": "ǖǘǚǜ", "n": "nńňǹ", "m": "mḿmm"}


def coarse(tag):
    if tag.startswith(("vn", "vd", "v")): return POS["v"]
    if tag.startswith(("a", "b")): return POS["a"]
    if tag.startswith(("z", "i", "l")): return POS["i"]
    if tag[0] in "ntdrmqpuc": return POS[tag[0]]
    if tag[0] in "sfgj": return POS["n"]
    return POS["x"]


def parse_syllable(raw):
    """'nu:3' -> ('nü', 3); None when it isn't a syllable."""
    raw = raw.lower().replace("u:", "ü").replace("v", "ü")
    m = re.match(r"^([a-zü]+)([1-5])$", raw)
    if not m or m[1] == "xx": return None
    return m[1], int(m[2])


def marked(syllable):
    base, tone = syllable
    if tone == 5: return base
    for vowel in "aoe":
        if vowel in base:
            at = base.index(vowel); break
    else:
        at = max((base.rfind(c) for c in "iuü"), default=-1)
        if at < 0: at = max(base.find("n"), base.find("m") if "n" not in base else -1)
    return base[:at] + MARKS[base[at]][tone - 1] + base[at + 1:]


def from_marks(text):
    """'háng' -> ('hang', 2)."""
    tone, out = 5, ""
    for c in text:
        for plain, forms in MARKS.items():
            if c in forms and not (plain in "nm" and c == plain):
                out += plain; tone = forms.index(c) + 1; break
        else:
            out += c
    return out, tone


def main():
    args = argparse.ArgumentParser()
    for name in ("cedict", "jieba", "pypinyin", "out"): args.add_argument("--" + name, required=True)
    args = args.parse_args()
    sys.path.append(args.pypinyin)
    from pypinyin.pinyin_dict import pinyin_dict
    from pypinyin.phrases_dict import phrases_dict

    freq, tags = {}, {}
    for line in open(args.jieba, encoding="utf8"):
        word, count, tag = line.split()
        freq[word], tags[word] = int(count), tag
    total = sum(freq.values())

    entries = collections.defaultdict(list)      # simplified -> [(syllables, capitals, gloss)]
    pairs = collections.defaultdict(collections.Counter)
    current = collections.Counter()              # how often a form is itself simplified Chinese
    raw = []
    for line in gzip.open(args.cedict, "rt", encoding="utf8"):
        m = re.match(r"^(\S+) (\S+) \[([^\]]*)\] /(.*)/", line)
        if not m or not HAN.match(m[1]) or not HAN.match(m[2]): continue
        parts = m[3].split()
        syllables = [parse_syllable(p) for p in parts]
        if len(parts) != len(m[2]) or None in syllables: continue
        raw.append((m[1], m[2], syllables, parts[0][0].isupper(), m[4]))
        for t, s in zip(m[1], m[2]):
            pairs[t][s] += 1
            current[s] += 1

    # Character by character, so 著 stays as it is and 看著 becomes a word of its own below.
    simplify = {}
    for t, forms in pairs.items():
        s, count = forms.most_common(1)[0]
        if s != t and count > max(forms[t], current[t]): simplify[t] = s
    simplify["乾"] = "干"
    simplify.pop("著", None)                     # 著名 but 看著; the engine tells them apart
    fold = lambda text: "".join(simplify.get(c, c) for c in text)
    for trad, simp, syllables, capital, gloss in raw:
        entries[simp].append((syllables, capital, gloss))
        folded = fold(trad)
        if folded != simp and len(simp) > 1: entries[folded].append((syllables, capital, gloss))

    # One reading per character.
    chars = {}
    for cp, readings in pinyin_dict.items():
        if cp <= 0xffff and HAN.match(chr(cp)): chars[chr(cp)] = from_marks(readings.split(",")[0])
    for c, es in entries.items():
        if len(c) == 1 and c not in chars: chars[c] = es[0][0][0]
    for c, r in CHARS.items(): chars[c] = parse_syllable(r)
    chars["〇"] = ("ling", 2)
    # Some traditional characters leave no doubt where the simplified one does: 隻 is always zhī.
    settled = {}
    by_form, by_simple = collections.defaultdict(set), collections.defaultdict(set)
    for trad, simp, syllables, _, _ in raw:
        if len(simp) == 1:
            by_form[trad, simp].add(tuple(syllables))
            by_simple[simp].add(tuple(syllables))
    for t, s in simplify.items():
        own, others = by_form[t, s], by_simple[s]
        if len(own) == 1 and len(others) > 1: settled[t] = next(iter(own))[0]
    settled.update({"乾": ("gan", 1), "幹": ("gan", 4), "髮": ("fa", 4), "發": ("fa", 1), "隻": ("zhi", 1), "祇": ("zhi", 3)})
    for t in ("還", "長", "種", "幾", "著", "為", "爲", "當", "調", "彈", "處", "盡"): settled.pop(t, None)

    words = {}                                   # word -> (syllables, capital)
    rare = re.compile(r"^(\((old|archaic|literary|Tw|dialect|coll\.\) \(old)|variant of|old variant|see |erroneous)")
    for word, es in entries.items():
        if len(word) < 2 or len(word) > 12 or word in BLOCK: continue
        if word in WORDS: continue
        def rank(e):
            neutral = sum(s[1] == 5 for s in e[0])
            return (bool(rare.match(e[2])), e[1], e[0][0][1] == 5, -neutral)
        best = min(es, key=rank)
        # CC-CEDICT capitalises months and weekdays because English does.
        calendar = word.endswith("月") or word.startswith(("星期", "礼拜", "周"))
        words[word] = (best[0], best[1] and all(e[1] for e in es) and not calendar)
    for word, reading in WORDS.items():
        if len(word) == 1: continue
        words[word] = ([parse_syllable(p) for p in reading.split()], reading[0].isupper())
    extra_freq, extra_tag = {}, {}
    for word, count, tag, reading in EXTRA:
        words[word] = ([parse_syllable(p) for p in reading.split()], reading[0].isupper())
        extra_freq[word], extra_tag[word] = count, tag

    # Common words that CC-CEDICT lacks. They improve the cuts. Skip any whose reading is in doubt.
    several = {c for c, es in entries.items() if len(c) == 1 and len({tuple(e[0]) for e in es}) > 1}
    added = 0
    for word, count in freq.items():
        if count < 40 or not 2 <= len(word) <= 5 or word in words or word in BLOCK or not HAN.match(word): continue
        if word != fold(word): continue
        if word in phrases_dict:
            # pypinyin writes the sandhi of 一 and 不; the engine wants the plain reading.
            syllables = [{"一": ("yi", 1), "不": ("bu", 4)}.get(c, from_marks(r[0]))
                         for c, r in zip(word, phrases_dict[word])]
        elif any(c in several or c not in chars for c in word):
            continue
        else:
            syllables = [chars[c] for c in word]
        # 李先生 must not lose the light tone that 先生 has.
        if any(words[word[i:j]][0] != syllables[i:j] for i in range(len(word)) for j in range(i + 2, len(word) + 1)
               if word[i:j] in words): continue
        words[word] = (syllables, False)         # jieba's name tags are too noisy to capitalise by
        added += 1

    # Single characters carry a frequency and a part of speech too.
    for c in chars:
        words.setdefault(c, ([chars[c]], False))

    def cost(word):
        count = extra_freq.get(word) or freq.get(word) or (1 if len(word) == 1 else 2)
        return min(255, round(-math.log(count / total) * 12))

    def tag(word):
        t = extra_tag.get(word) or tags.get(word)
        if t: return coarse(t)
        gloss = entries[word][0][2] if entries.get(word) else ""
        return POS["v"] if gloss.startswith("to ") else POS["n"] if len(word) > 1 else POS["x"]

    order = sorted(words, key=lambda w: [ord(c) for c in w])
    ids, table = {}, []
    def syllable_id(s):
        if s not in ids:
            ids[s] = len(table); table.append(s)
        return ids[s]
    for s in sorted({s for w in words.values() for s in w[0]} | set(chars.values()) | set(settled.values())): syllable_id(s)

    out = bytearray(b"PY02")
    out += struct.pack(">H", len(table))
    for s in table:
        text = ("r" if s == ("r", 5) else marked(s)).encode()
        out += struct.pack("BB", s[1], len(text)) + text
    u16 = lambda values: struct.pack(">%dH" % len(values), *values)
    listed = sorted(chars)
    out += u16([len(listed)]) + u16([ord(c) for c in listed]) + u16([ids[chars[c]] for c in listed])
    trads = sorted(simplify)
    out += u16([len(trads)]) + u16([ord(t) for t in trads]) + u16([ord(simplify[t]) for t in trads])
    out += u16([ids[settled[t]] if t in settled else 0xffff for t in trads])

    prefixes, suffixes, letters = bytearray(), bytearray(), []
    previous = ""
    exceptions, last = [], 0
    readings = []
    for index, word in enumerate(order):
        shared = len(os.path.commonprefix([previous, word]))
        prefixes.append(shared); suffixes.append(len(word) - shared); letters += [ord(c) for c in word[shared:]]
        previous = word
        syllables = words[word][0]
        if any(chars.get(c) != s for c, s in zip(word, syllables)):
            exceptions.append(index - last); last = index
            readings += [ids[s] for s in syllables]
    out += struct.pack(">I", len(order)) + prefixes + suffixes
    out += struct.pack(">I", len(letters)) + bytes(c >> 8 for c in letters) + bytes(c & 255 for c in letters)
    out += bytes(cost(w) for w in order)
    out += bytes(tag(w) | (0x80 if words[w][1] else 0) for w in order)
    out += struct.pack(">I", len(exceptions)) + u16(exceptions) + u16(readings)
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    open(args.out, "wb").write(out)
    import zlib
    print(f"{len(order)} words ({added} from jieba only), {len(listed)} characters, {len(trads)} traditional forms, "
          f"{len(exceptions)} irregular readings, {len(out)} bytes, {len(zlib.compress(bytes(out), 9))} deflated")


main()
