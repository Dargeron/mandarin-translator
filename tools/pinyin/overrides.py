"""Hand-made choices where the source dictionaries are ambiguous or list a rare reading first.

Readings use numbered pinyin: tone 5 is neutral, "v" stands for ü.
"""

# What a character says when it stands alone in speech and no rule applies.
CHARS = dict(pair.split(":") for pair in """
得:de5 教:jiao1 尽:jin4 铺:pu1 剥:bao1 脏:zang1 粘:zhan1 吐:tu4 挣:zheng4 晃:huang4 缝:feng2 削:xiao1
嚼:jiao2 切:qie1 钉:ding4 拧:ning3 唉:ai4 嗯:en5 调:tiao2 弹:tan2 长:chang2 茄:qie2 喽:lou5 葛:ge3
哦:o4 哟:yo5 啊:a5 嘛:ma5 呀:ya5 啦:la5 哇:wa5 吧:ba5 吗:ma5 呢:ne5 的:de5 了:le5 着:zhe5 么:me5 们:men5
厦:sha4 露:lou4 翘:qiao4 呗:bei5 耶:ye1 噢:o1 喔:o1 诶:ei1 欸:ei1 拽:zhuai4 似:si4 泡:pao4 地:di4
还:hai2 都:dou1 为:wei4 只:zhi3 种:zhong3 好:hao3 行:xing2 重:zhong4 发:fa1 干:gan4 差:cha4 少:shao3
数:shu3 量:liang4 空:kong1 倒:dao4 转:zhuan3 背:bei4 相:xiang1 传:chuan2 中:zhong1 当:dang1 间:jian1
假:jia3 角:jiao3 觉:jue2 落:luo4 待:dai1 血:xue4 熟:shu2 谁:shei2 这:zhe4 那:na4 哪:na3 给:gei3 和:he2
子:zi5 儿:er2 头:tou2 边:bian1 哈:ha1 嘿:hei1 喂:wei4 哎:ai1 呃:e5 没:mei2 过:guo4 会:hui4 处:chu4
兴:xing1 晕:yun1 涨:zhang3 扎:zha1 混:hun4 闷:men4 散:san4 塞:sai1 挑:tiao1 磨:mo2 撒:sa1 抹:mo3 炸:zha4
哄:hong3 钻:zuan1 担:dan1 扇:shan4 斗:dou4 片:pian4 奔:ben1 冲:chong1 称:cheng1 压:ya1 折:zhe2 薄:bao2
划:hua4 盛:sheng4 载:zai4 率:lv4 恶:e4 乐:le4 便:bian4 更:geng4 几:ji3 看:kan4 降:jiang4 卷:juan3 圈:quan1
曲:qu3 强:qiang2 任:ren4 曾:ceng2 单:dan1 解:jie3 朝:chao2 藏:cang2 将:jiang1 据:ju4 可:ke3 累:lei4
露:lou4 蒙:meng2 模:mo2 宁:ning4 提:ti2 帖:tie1 系:xi4 校:xiao4 应:ying1 正:zheng4 仔:zai3 参:can1
""".split())

# Words with more than one reading in CC-CEDICT, or whose first reading is the literary one.
WORDS = {k: v for k, v in (line.split(" ", 1) for line in """
不是 bu4 shi4
说道 shuo1 dao4
当时 dang1 shi2
过去 guo4 qu4
结果 jie2 guo3
精神 jing1 shen2
重点 zhong4 dian3
土地 tu3 di4
女人 nv3 ren2
当年 dang1 nian2
教授 jiao4 shou4
分子 fen1 zi3
高中 gao1 zhong1
地下 di4 xia4
教学 jiao4 xue2
说法 shuo1 fa3
好吃 hao3 chi1
大夫 dai4 fu5
正当 zheng4 dang4
尽量 jin3 liang4
转向 zhuan3 xiang4
大都 da4 dou1
当日 dang4 ri4
所长 suo3 zhang3
便宜 pian2 yi5
利害 li4 hai4
尽快 jin3 kuai4
当天 dang4 tian1
粒子 li4 zi3
转头 zhuan3 tou2
开通 kai1 tong1
温和 wen1 he2
好事 hao3 shi4
转动 zhuan4 dong4
尽可能 jin3 ke3 neng2
教会 jiao4 hui4
老公 lao3 gong1
重重 chong2 chong2
总长 zong3 chang2
大王 da4 wang2
供养 gong1 yang3
尽数 jin4 shu4
同行 tong2 hang2
较差 jiao4 cha4
跟前 gen1 qian2
朝阳 zhao1 yang2
播种 bo1 zhong3
恶心 e3 xin1
当晚 dang4 wan3
看好 kan4 hao3
小儿 xiao3 er2
冷战 leng3 zhan4
乖乖 guai1 guai1
失调 shi1 tiao2
口音 kou3 yin1
个头 ge4 tou2
下水 xia4 shui3
下调 xia4 tiao2
澄清 cheng2 qing1
清亮 qing1 liang4
空地 kong4 di4
下场 xia4 chang3
仁义 ren2 yi4
杆子 gan1 zi5
烟火 yan1 huo3
当头 dang1 tou2
本色 ben3 se4
中式 zhong1 shi4
当夜 dang4 ye4
散落 san4 luo4
疏散 shu1 san4
外传 wai4 chuan2
咱家 zan2 jia1
调配 diao4 pei4
倾倒 qing1 dao4
好玩 hao3 wan2
片子 pian1 zi5
笼子 long2 zi5
款式 kuan3 shi4
倒数 dao4 shu3
空心 kong1 xin1
卷子 juan4 zi5
饮水 yin3 shui3
憎恶 zeng1 wu4
口角 kou3 jiao3
落空 luo4 kong1
禁用 jin4 yong4
差事 chai1 shi5
调拨 diao4 bo1
行会 hang2 hui4
用钱 yong4 qian2
斗牛 dou4 niu2
长毛 chang2 mao2
省事 sheng3 shi4
粘连 zhan1 lian2
写意 xie3 yi4
盛装 sheng4 zhuang1
哗啦 hua1 la1
中意 zhong4 yi4
天台 tian1 tai2
受累 shou4 lei4
当月 dang4 yue4
发卡 fa4 qia3
电线杆 dian4 xian4 gan1
舍下 she3 xia4
下咽 xia4 yan4
民乐 min2 yue4
呱呱 gua1 gua1
车行 che1 hang2
丧气 sang4 qi4
当事 dang1 shi4
拉手 la1 shou3
好学 hao3 xue2
拜拜 bai2 bai2
散光 san3 guang1
倒车 dao4 che1
中招 zhong4 zhao1
上色 shang4 se4
重名 chong2 ming2
长牙 zhang3 ya2
转车 zhuan3 che1
散钱 san3 qian2
罢了 ba4 le5
大意 da4 yi5
大方 da4 fang5
标识 biao1 zhi4
铁杆 tie3 gan3
干饭 gan1 fan4
反角 fan3 jue2
干儿 gan1 er2
谁 shei2
这 zhe4
那 na4
这会儿 zhe4 hui4 r5
那会儿 na4 hui4 r5
哪一个 na3 yi1 ge5
知道 zhi1 dao4
不知道 bu4 zhi1 dao4
穿着 chuan1 zhe5
起来 qi3 lai5
出来 chu1 lai5
先生 xian1 sheng5
看来 kan4 lai2
记住 ji4 zhu4
""".strip().splitlines())}

# Frequent spoken strings that are missing from the dictionaries or that lose to a wrong cut.
# word, jieba-style frequency, part of speech, reading ("" when the parts read normally).
EXTRA = [
    ("还没", 6000, "d", "hai2 mei2"), ("还没有", 6000, "d", "hai2 mei2 you3"),
    ("还有", 20000, "v", "hai2 you3"), ("还在", 6000, "d", "hai2 zai4"),
    ("还会", 4000, "v", "hai2 hui4"), ("还能", 4000, "v", "hai2 neng2"),
    ("还想", 3000, "v", "hai2 xiang3"), ("还要", 6000, "v", "hai2 yao4"),
    ("还可以", 3000, "a", "hai2 ke3 yi3"), ("还行", 1500, "a", "hai2 xing2"),
    ("还钱", 800, "v", "huan2 qian2"), ("还书", 500, "v", "huan2 shu1"),
    ("还债", 300, "v", "huan2 zhai4"), ("还款", 400, "v", "huan2 kuan3"),
    ("还给", 1500, "v", "huan2 gei3"), ("归还", 600, "v", "gui1 huan2"),
    ("还手", 100, "v", "huan2 shou3"), ("还价", 200, "v", "huan2 jia4"),
    ("这只", 1500, "r", "zhe4 zhi1"), ("那只", 1500, "r", "na4 zhi1"), ("哪只", 200, "r", "na3 zhi1"),
    ("有点", 6000, "d", "you3 dian3"), ("有点儿", 3000, "d", "you3 dian3 r5"),
    ("一点", 12000, "m", "yi1 dian3"), ("一点儿", 5000, "m", "yi1 dian3 r5"),
    ("差点", 1500, "d", "cha4 dian3"), ("差点儿", 1000, "d", "cha4 dian3 r5"),
    ("长得", 1500, "v", "zhang3 de5"), ("长高", 400, "v", "zhang3 gao1"),
    ("长胖", 200, "v", "zhang3 pang4"), ("长出", 600, "v", "zhang3 chu1"),
    ("长满", 300, "v", "zhang3 man3"), ("长成", 400, "v", "zhang3 cheng2"),
    ("多长", 1500, "r", "duo1 chang2"), ("多长时间", 1500, "r", "duo1 chang2 shi2 jian1"),
    ("睡着", 1200, "v", "shui4 zhao2"), ("睡不着", 900, "v", "shui4 bu5 zhao2"),
    ("找不着", 500, "v", "zhao3 bu5 zhao2"), ("找着", 400, "v", "zhao3 zhao2"),
    ("犯不着", 200, "v", "fan4 bu5 zhao2"), ("用不着", 600, "v", "yong4 bu5 zhao2"),
    ("摸不着", 200, "v", "mo1 bu5 zhao2"), ("够不着", 200, "v", "gou4 bu5 zhao2"),
    ("看不懂", 500, "v", "kan4 bu5 dong3"), ("听不懂", 700, "v", "ting1 bu5 dong3"),
    ("看得懂", 300, "v", "kan4 de5 dong3"), ("听得懂", 300, "v", "ting1 de5 dong3"),
    ("没空", 800, "v", "mei2 kong4"), ("有空", 1500, "v", "you3 kong4"), ("抽空", 400, "v", "chou1 kong4"),
    ("空儿", 200, "n", "kong4 r5"), ("没事儿", 1500, "v", "mei2 shi4 r5"),
    ("重做", 300, "v", "chong2 zuo4"), ("重来", 400, "v", "chong2 lai2"), ("重写", 200, "v", "chong2 xie3"),
    ("重启", 300, "v", "chong2 qi3"), ("重看", 100, "v", "chong2 kan4"), ("重说", 100, "v", "chong2 shuo1"),
    ("挺好", 1500, "a", "ting3 hao3"), ("挺好的", 1000, "a", "ting3 hao3 de5"),
    ("好的", 4000, "x", "hao3 de5"), ("好了", 5000, "x", "hao3 le5"), ("对了", 2500, "x", "dui4 le5"),
    ("行了", 1500, "x", "xing2 le5"), ("算了", 2000, "x", "suan4 le5"), ("的话", 9000, "u", "de5 hua4"),
    ("得了吧", 300, "x", "de2 le5 ba5"), ("了不得", 300, "a", "liao3 bu5 de5"),
    ("吃不了", 300, "v", "chi1 bu5 liao3"), ("受不了", 1500, "v", "shou4 bu5 liao3"),
    ("忘不了", 500, "v", "wang4 bu5 liao3"), ("来不了", 300, "v", "lai2 bu5 liao3"),
    ("去不了", 300, "v", "qu4 bu5 liao3"), ("免不了", 300, "v", "mian3 bu5 liao3"),
    ("少不了", 300, "v", "shao3 bu5 liao3"), ("大不了", 400, "d", "da4 bu4 liao3"),
    ("没得", 200, "v", "mei2 de5"), ("总得", 800, "d", "zong3 dei3"), ("非得", 500, "d", "fei1 dei3"),
    ("必须得", 300, "d", "bi4 xu1 dei3"), ("怎么着", 300, "r", "zen3 me5 zhe5"),
    ("什么时候", 6000, "r", "shen2 me5 shi2 hou5"), ("为什么", 12000, "r", "wei4 shen2 me5"),
    ("干什么", 4000, "v", "gan4 shen2 me5"), ("干嘛", 2500, "v", "gan4 ma2"), ("干吗", 800, "v", "gan4 ma2"),
    ("干活", 800, "v", "gan4 huo2"), ("干活儿", 400, "v", "gan4 huo2 r5"), ("干杯", 500, "v", "gan1 bei1"),
    ("怎么样", 5000, "r", "zen3 me5 yang4"), ("不好意思", 2500, "x", "bu4 hao3 yi4 si5"),
    ("没关系", 2500, "x", "mei2 guan1 xi5"), ("没问题", 2000, "x", "mei2 wen4 ti2"),
    ("好久不见", 900, "l", "hao3 jiu3 bu4 jian4"),
    ("星期一", 600, "t", "xing1 qi1 yi1"), ("周一", 900, "t", "zhou1 yi1"), ("礼拜一", 300, "t", "li3 bai4 yi1"),
    ("第一", 20000, "m", "di4 yi1"), ("一月", 1500, "t", "yi1 yue4"), ("一一", 200, "d", "yi1 yi1"),
    ("数一数", 200, "v", "shu3 yi1 shu3"), ("数数", 200, "v", "shu3 shu4"),
    ("发朋友圈", 100, "v", "fa1 peng2 you5 quan1"), ("朋友圈", 500, "n", "peng2 you5 quan1"),
    ("微信", 3000, "n", "wei1 xin4"), ("支付宝", 800, "nz", "zhi1 fu4 bao3"),
    ("地铁站", 900, "n", "di4 tie3 zhan4"), ("高铁", 900, "n", "gao1 tie3"), ("外卖", 900, "n", "wai4 mai4"),
    ("分钟", 9000, "q", "fen1 zhong1"), ("天气预报", 600, "n", "tian1 qi4 yu4 bao4"),
    ("打车", 700, "v", "da3 che1"), ("堵车", 700, "v", "du3 che1"), ("加班", 900, "v", "jia1 ban1"),
    ("弹琴", 400, "v", "tan2 qin2"), ("弹吉他", 200, "v", "tan2 ji2 ta5"), ("弹钢琴", 200, "v", "tan2 gang1 qin2"),
    ("系鞋带", 150, "v", "ji4 xie2 dai4"), ("系好", 200, "v", "ji4 hao3"), ("系上", 200, "v", "ji4 shang4"),
    ("倒水", 300, "v", "dao4 shui3"), ("倒茶", 200, "v", "dao4 cha2"), ("倒垃圾", 100, "v", "dao4 la1 ji1"),
    ("背单词", 150, "v", "bei4 dan1 ci2"), ("背书", 300, "v", "bei4 shu1"), ("背包", 600, "n", "bei1 bao1"),
    ("当回事", 200, "v", "dang4 hui2 shi4"), ("当回事儿", 200, "v", "dang4 hui2 shi4 r5"),
    ("差不多", 3000, "l", "cha4 bu5 duo1"), ("来不及", 1200, "v", "lai2 bu5 ji2"), ("来得及", 700, "v", "lai2 de5 ji2"),
    ("对得起", 200, "v", "dui4 de5 qi3"), ("用得着", 200, "v", "yong4 de5 zhao2"),
    ("中文", 3000, "nz", "Zhong1 wen2"), ("普通话", 900, "n", "Pu3 tong1 hua4"), ("汉语", 1500, "nz", "Han4 yu3"),
    ("好不好", 1500, "l", "hao3 bu5 hao3"), ("是不是", 6000, "l", "shi4 bu5 shi4"),
    ("能不能", 3000, "l", "neng2 bu5 neng2"), ("要不要", 1500, "l", "yao4 bu5 yao4"),
    ("会不会", 1500, "l", "hui4 bu5 hui4"), ("对不对", 1500, "l", "dui4 bu5 dui4"),
    ("行不行", 900, "l", "xing2 bu5 xing2"), ("可不可以", 900, "l", "ke3 bu5 ke3 yi3"),
    ("有没有", 3000, "l", "you3 mei5 you3"), ("巴不得", 200, "v", "ba1 bu5 de5"),
    ("不由得", 300, "d", "bu4 you2 de5"), ("恨不得", 300, "v", "hen4 bu5 de5"),
    ("舍不得", 700, "v", "she3 bu5 de5"), ("怪不得", 400, "d", "guai4 bu5 de5"),
    ("朝阳区", 300, "ns", "Chao2 yang2 qu1"), ("朝阳公园", 200, "ns", "Chao2 yang2 gong1 yuan2"),
    ("重庆", 3000, "ns", "Chong2 qing4"), ("厦门", 1500, "ns", "Xia4 men2"), ("西安", 1500, "ns", "Xi1 an1"),
    ("出差", 900, "v", "chu1 chai1"), ("两口子", 200, "n", "liang3 kou3 zi5"),
    ("发消息", 200, "v", "fa1 xiao1 xi5"), ("地上", 1200, "s", "di4 shang5"), ("晚上", 5000, "t", "wan3 shang5"),
    ("早上", 3000, "t", "zao3 shang5"),
]

# Dictionary words that hide the everyday reading of the same characters.
BLOCK = set("""
都会 中的 地就 不了 得了 背着 为人 大得 的士高 好好的 上的 将就着 一行 几个个 过的 没的 可的 对的 对的话 还好说
打的 人和 一地 之地 这种地 一种 一种种 一把 一对一个 种地 着呢 了却 才干 没过 过人 人行 有得 还得 都得 就得 又得 也得
那得 你得 我得 他得 地说 地看 只好看 大长 天长 个长 多少钱 不得 要得 着实在 好长 当家 花了 为了为 才会 可得 做得 听得
看得 说得 走得 跑得 过得 来得 去得 吃得 干得 好得 还是的 是的 行的
""".split())
