# Data in pinyin.bin

`tools/pinyin/build_pinyin.py` combines and repacks these sources:

- **CC-CEDICT**, words and readings. Published by MDBG, https://www.mdbg.net/chinese/dictionary?page=cc-cedict. Licensed under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Changes: definitions removed, one reading chosen for each word, some readings corrected by hand in `tools/pinyin/overrides.py`. **`pinyin.bin` is an adaptation of CC-CEDICT and is shared under the same licence.**
- **jieba** 0.42.1, word frequencies and parts of speech. Copyright (c) 2013 Sun Junyi. MIT licence.
- **pypinyin** 0.56.0, readings of single characters and of phrases that CC-CEDICT lacks. Copyright (c) 2016 mozillazg, 闲耘. MIT licence.

## MIT licence (jieba and pypinyin)

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
