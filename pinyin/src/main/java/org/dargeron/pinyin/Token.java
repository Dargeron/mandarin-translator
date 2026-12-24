package org.dargeron.pinyin;

/** One word of the text with its reading. */
public final class Token {
    /** Range in the original text. */
    public final int start;
    public final int end;
    /** For example "míngtiān". */
    public final String pinyin;
    /** Written together with the word before it in running pinyin: 吃 + 了 gives "chīle". */
    public final boolean attached;

    Token(int start, int end, String pinyin, boolean attached) {
        this.start = start;
        this.end = end;
        this.pinyin = pinyin;
        this.attached = attached;
    }
}
