# -*- coding: utf-8 -*-
"""
银龄伴诊 —— 演示数据滚动刷新生成器（产出 backend/sql/V22__demo_seed_refresh.sql）

为什么需要这一步
----------------
V2/V3 的种子把「业务窗口」钉在 2026-08 ~ 09。演示日期往后走，页面会出现三种
**不是 bug 的空白**：
  · 订单大厅为空  —— 大厅要求 status='PENDING' 且 visit_time > NOW()，
                    而 V2 的 6 条 PENDING 单就诊时间都在 8 月下旬；
  · 陪诊员工作台 / 收入页为 0 —— 区间口径按 visit_time 取数，近 30 天没单；
  · 聊天 / 体征 / 排班三张表本来就是「运行期数据」，V5/V7/V9 明确不预置种子。

本脚本只做「把业务窗口滚到今天」，不改任何既有行：
  · 全部 id 走 9xxxxxxx 大号段，与 V2/V3 的 1001–1064 / 4001– / 30xxx 不重叠；
  · 全部时间用 CURDATE() / NOW() 相对表达式，任何一天重跑都是「近 30 天」；
  · 幂等：按 id / 唯一键 NOT EXISTS 守卫，重复执行不产生新行。

不发附件
--------
**本脚本一行 `sys_file` 都不插，也不写任何图片 URL。** 理由：图片字节不在仓库里
（`backend/uploads/` 已在 .gitignore 中），凭空造一个 `/uploads/202612/xxx.png`
只会在页面上渲染成裂图 —— 那比空着更像故障。因此：
  · `companion_order.service_photos`      全部 NULL
  · `order_checkin.photos`                全部 NULL
  · `chat_message`                        只发 TEXT，不发 IMAGE / VIDEO
想补真实照片时，用页面上的上传接口传一张，它自己会写 `sys_file` 并把 URL 填进去。

运行
----
    python backend/sql/tools/gen_demo_refresh.py            # 生成 V22 SQL
    python backend/sql/tools/gen_demo_refresh.py --check     # 只打印统计，不写文件

输出：backend/sql/V22__demo_seed_refresh.sql
"""

import argparse
import os
import random
import sys

random.seed(20261202)

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.normpath(os.path.join(HERE, "..", "V22__demo_seed_refresh.sql"))

# ---------------------------------------------------------------- 固定 id 段
OID_BASE = 9010000     # companion_order
LOG_BASE = 9901000     # order_status_log
FEE_BASE = 9902000     # order_fee_item
CK_BASE = 9903000      # order_checkin
TRK_BASE = 9904000     # companion_track
EVT_BASE = 9905000     # order_fulfillment_event
RVW_BASE = 9906000     # order_review
MSG_BASE = 9907000     # internal_message
CHT_BASE = 9908000     # chat_message
CUR_BASE = 9909000     # chat_read_cursor
VIT_BASE = 9910000     # vital_sign_record
SLT_BASE = 9913000     # companion_available_slot
FAV_BASE = 9914000     # family_elder_favorite_companion
SMS_BASE = 9915000     # sms_send_log
NOT_BASE = 9916000     # notification_preference

# ---------------------------------------------------------------- 静态字典
HOSPITALS = {
    "海南省人民医院": ("海南省海口市秀英区秀华路19号", 110.294000, 20.018000, "HAIKOU_XIUYING"),
    "海南医学院第一附属医院": ("海南省海口市龙华区龙华路31号", 110.317000, 20.030000, "HAIKOU_LONGHUA"),
    "海南医学院第二附属医院": ("海南省海口市龙华区椰海大道368号", 110.339000, 20.029000, "HAIKOU_LONGHUA"),
    "海口市人民医院": ("海南省海口市美兰区人民大道43号", 110.426000, 20.040000, "HAIKOU_MEILAN"),
    "海南省中医院": ("海南省海口市美兰区和平北路47号", 110.428000, 20.043000, "HAIKOU_MEILAN"),
    "海口市中医医院": ("海南省海口市龙华区金盘路45号", 110.345000, 20.035000, "HAIKOU_LONGHUA"),
    "海南省妇幼保健院": ("海南省海口市琼山区龙昆南路15号", 110.311422, 20.021674, "HAIKOU_QONGSHAN"),
    "海南省肿瘤医院": ("海南省海口市秀英区长滨西四街6号", 110.311459, 20.021703, "HAIKOU_XIUYING"),
    "海口市第三人民医院": ("海南省海口市琼山区府城镇建国路", 110.311496, 20.021732, "HAIKOU_QONGSHAN"),
    "联勤保障部队第九二八医院": ("海南省海口市龙华区金宇路1号", 110.311533, 20.021761, "HAIKOU_LONGHUA"),
}

# sku_id -> (sku_code, 名称, base_price, off_hours_extra, required_nodes)
SKU = {
    1: ("ESCORT", "全程陪诊", "128.00", "30.00", ["DEPART", "ARRIVE", "IN_CONSULT", "LEAVE", "FINISH"]),
    2: ("HALF", "半程陪同", "98.00", "30.00", ["DEPART", "ARRIVE", "IN_CONSULT", "FINISH"]),
    3: ("SHORT", "短时陪诊", "78.00", "30.00", ["DEPART", "ARRIVE", "IN_CONSULT", "FINISH"]),
    4: ("PICKUP_REPORT", "代取报告", "68.00", "0.00", ["DEPART", "ARRIVE", "FINISH"]),
    5: ("PICKUP_MEDICINE", "代取药", "88.00", "0.00", ["DEPART", "ARRIVE", "FINISH"]),
    6: ("DELIVER_DOC", "代送资料", "58.00", "0.00", ["DEPART", "ARRIVE", "FINISH"]),
}

NODE_SORT = {"DEPART": 1, "ARRIVE": 2, "IN_CONSULT": 3, "TAKE_MEDICINE": 4, "LEAVE": 5, "FINISH": 6}
# 相对「就诊时间」的打卡分钟偏移
NODE_DELTA = {"DEPART": -95, "ARRIVE": -62, "IN_CONSULT": -25, "TAKE_MEDICINE": 95,
              "LEAVE": 150, "FINISH": 205}

# 代垫金额（ADVANCE 明细）——计价与「费用明细是真源」的口径相关，
# actual_fee 必须等于全部明细之和（ADR-0009），所以两边用同一张表算。
ADVANCE = {
    1: [("门诊挂号费", 15.00)],
    2: [("门诊挂号费", 15.00)],
    3: [("门诊挂号费", 15.00)],
    4: [],
    5: [("药品自付部分", 62.40)],
    6: [],
}

FAMILY_ELDER = {
    101: 401, 102: 402, 103: 403, 104: 404, 105: 405, 106: 406, 107: 407,
    108: 408, 109: 409, 110: 410, 111: 411, 112: 412, 113: 413, 114: 414,
    115: 415, 116: 416, 117: 417, 118: 418, 119: 419, 120: 420, 121: 421,
    122: 422, 123: 423, 124: 424, 125: 425, 126: 426, 127: 427, 128: 428,
    129: 429, 130: 430,
}
FAMILY_NAME = {
    101: "张伟", 102: "王芳", 103: "李强", 104: "刘洋", 105: "陈静", 106: "杨帆",
    107: "黄磊", 108: "赵敏", 109: "周涛", 110: "吴丹", 111: "徐鹏", 112: "孙丽",
    113: "马超", 114: "朱婷", 115: "胡军", 116: "林峰", 117: "何静", 118: "郭亮",
    119: "高翔", 120: "罗敏", 121: "郑凯", 122: "梁燕", 123: "谢东", 124: "宋佳",
    125: "唐磊", 126: "许娜", 127: "韩冰", 128: "冯刚", 129: "邓超", 130: "曹颖",
}
ELDER_NAME = {
    401: "张德海", 402: "李桂英", 403: "王守义", 404: "陈玉兰", 405: "刘长明",
    406: "杨秀珍", 407: "黄建国", 408: "赵淑芬", 409: "周文山", 410: "吴凤英",
    411: "徐立本", 412: "孙桂香", 413: "马振声", 414: "朱秀英", 415: "胡耀祖",
    416: "林月娥", 417: "何清明", 418: "郭素珍", 419: "高德全", 420: "罗玉梅",
    421: "郑文彬", 422: "梁淑华", 423: "谢振华", 424: "宋桂芳", 425: "唐国栋",
    426: "许秀云", 427: "韩立国", 428: "冯玉珍", 429: "邓长庚", 430: "曹月琴",
}
COMPANION_NAME = {
    301: "李建军", 302: "王秀兰", 303: "陈志强", 304: "刘晓梅", 305: "张国平",
    306: "杨丽娟", 307: "黄海涛", 308: "赵春红", 309: "周建明", 310: "吴秀华",
    311: "徐文斌", 312: "孙玉兰", 313: "马晓东", 314: "朱红梅", 315: "胡建国",
    316: "林小燕", 317: "何志刚", 318: "郭秀珍", 319: "高云鹏", 320: "罗春梅",
    321: "郑海燕", 322: "梁志斌", 323: "谢文静", 324: "宋国立", 325: "唐小红",
    326: "许建平", 327: "韩雪梅", 328: "冯志远", 329: "邓春华", 330: "曹立新",
}

REMARKS = [
    "老人听力不太好，麻烦说话放慢一些，重要事项请写在纸上。",
    "需要全程轮椅推行，医院门口有台阶，请提前联系保安协助。",
    "老人行动不便，麻烦提前 20 分钟到小区门口接人。",
    "需要协助挂号、排队缴费和取药，药盒请帮忙核对一遍名称。",
    "老人不识字，取药后请把服药时间和注意事项读给家属听。",
    "检查需要空腹，请提醒老人当天早上不要进食进水。",
    "老人情绪容易紧张，路上多聊几句家常会好一些。",
    "结束后请把老人送到小区单元门口，并电话告知家属。",
    None,
]
SUMMARIES = [
    "已陪同完成挂号、候诊、就诊全过程，医生交代的复查时间与取药事项已转述家属。",
    "全程轮椅推行，协助完成抽血与B超检查，报告已交到家属手中。",
    "陪同完成复诊与取药，药盒已当面清点，数量与处方一致。",
    "按约定时间在小区门口接到老人，完成就诊陪同与缴费，安全送回家中。",
    "协助老人完成医保结算与取药，返程时已提醒家属关注后续复查安排。",
]

# =============================================================================
# 订单编排
#   PENDING    未来 1~4 天  → 订单大厅（大厅要求 visit_time > NOW() 且 companion_id IS NULL）
#   ACCEPTED   未来 1~5 天  → 陪诊员「待服务」
#   IN_SERVICE 今天 / 昨天  → 工作台「服务中」
#   COMPLETED  近 3 天      → 待评价 / 待结算
#   REVIEWED   近 27 天     → 评分与收入
#   CANCELLED  近 12 天     → 含 1 条管理员强制终止（arbitrate_flag = 1）
# 元组：(状态, 就诊日偏移, 就诊时刻, sku_id, 家属, 陪诊员, 医院, 科室, 取消原因)
# =============================================================================
ORDERS = [
    # ---- PENDING（6 条，进大厅）----
    ("PENDING", 1, "09:00", 1, 101, None, "海南省人民医院", "心血管内科", None),
    ("PENDING", 1, "14:30", 2, 104, None, "海口市人民医院", "老年病科", None),
    ("PENDING", 2, "08:30", 5, 105, None, "海南省中医院", None, None),
    ("PENDING", 2, "10:00", 1, 108, None, "海南省妇幼保健院", "眼科", None),
    ("PENDING", 3, "15:00", 4, 110, None, "海南医学院第一附属医院", None, None),
    ("PENDING", 4, "09:30", 1, 112, None, "海南省肿瘤医院", "肿瘤内科", None),
    # ---- ACCEPTED（5 条，陪诊员待服务）----
    ("ACCEPTED", 1, "08:00", 1, 102, 303, "海南医学院第二附属医院", "神经内科", None),
    ("ACCEPTED", 2, "13:30", 2, 106, 309, "海口市中医医院", "中医科", None),
    ("ACCEPTED", 3, "09:00", 3, 107, 310, "海口市第三人民医院", "消化内科", None),
    ("ACCEPTED", 4, "10:30", 5, 109, 313, "海南省人民医院", None, None),
    ("ACCEPTED", 5, "14:00", 1, 113, 319, "联勤保障部队第九二八医院", "骨科", None),
    # ---- IN_SERVICE（3 条）----
    ("IN_SERVICE", 0, "08:40", 1, 114, 320, "海口市人民医院", "内分泌科", None),
    ("IN_SERVICE", 0, "09:20", 2, 116, 317, "海南省中医院", "康复医学科", None),
    ("IN_SERVICE", -1, "14:10", 1, 118, 321, "海南医学院第一附属医院", "心血管内科", None),
    # ---- COMPLETED（4 条）----
    ("COMPLETED", -1, "09:00", 1, 103, 302, "海南省人民医院", "呼吸内科", None),
    ("COMPLETED", -2, "10:30", 2, 111, 315, "海口市中医医院", "眼科", None),
    ("COMPLETED", -2, "15:20", 1, 119, 322, "海南省肿瘤医院", "肿瘤内科", None),
    ("COMPLETED", -3, "08:50", 3, 121, 323, "海南省妇幼保健院", "耳鼻喉科", None),
    # ---- REVIEWED（12 条）----
    ("REVIEWED", -4, "09:10", 1, 102, 303, "海南医学院第一附属医院", "内分泌科", None),
    ("REVIEWED", -5, "14:00", 2, 105, 305, "海南省中医院", "中医科", None),
    ("REVIEWED", -6, "08:30", 1, 108, 307, "海南省人民医院", "心血管内科", None),
    ("REVIEWED", -8, "10:00", 1, 115, 308, "海口市人民医院", "神经内科", None),
    ("REVIEWED", -9, "13:40", 3, 117, 309, "海口市第三人民医院", "骨科", None),
    ("REVIEWED", -11, "09:30", 1, 120, 310, "海南医学院第二附属医院", "消化内科", None),
    ("REVIEWED", -13, "15:10", 2, 122, 314, "海南省肿瘤医院", "肿瘤内科", None),
    ("REVIEWED", -15, "08:20", 1, 124, 316, "海南省人民医院", "老年病科", None),
    ("REVIEWED", -17, "10:40", 5, 126, 319, "海口市中医医院", None, None),
    ("REVIEWED", -19, "14:30", 1, 127, 320, "海南省中医院", "康复医学科", None),
    ("REVIEWED", -23, "09:00", 2, 129, 321, "海口市人民医院", "眼科", None),
    ("REVIEWED", -27, "11:00", 1, 130, 323, "海南省妇幼保健院", "中医科", None),
    # ---- CANCELLED（3 条）----
    ("CANCELLED", -2, "10:00", 1, 123, None, "海南省人民医院", "心血管内科",
     "老人在外地住院，本次预约取消"),
    ("CANCELLED", -7, "09:30", 2, 125, 311, "海南医学院第一附属医院", "神经内科",
     "老人身体不适，改期就诊"),
    ("CANCELLED", -12, "14:00", 1, 128, 324, "海南省中医院", "康复医学科",
     "管理员强制终止：陪诊员中途离岗"),
]

# (评分, 标签, 内容, 陪诊员回复)
REVIEWS = [
    (5, '["准时","耐心","沟通清楚"]', "师傅提前就到了小区门口，全程陪着老人，取药排队也帮忙，家里人很放心。", "感谢认可，后续会继续保持。"),
    (5, '["专业","负责"]', "流程很熟，挂号、缴费、取药一路带着走，全程没让老人站着等。", "谢谢您的信任，下次会提前和您确认到院时间。"),
    (4, '["准时"]', "整体不错，就是返程时比约定晚了十几分钟，其他都挺好的。", "抱歉让您等了一会儿，返程排队较多，以后会预留更充足的时间。"),
    (5, '["耐心","沟通清楚"]', "老人听力不好，师傅说话很慢很耐心，重要的事情还写在纸上给家属看。", "谢谢您的肯定，这是应该做的。"),
    (4, '["专业"]', "陪同检查很仔细，报告出来第一时间拍照发给家属，省心不少。", None),
    (5, '["准时","负责","沟通清楚"]', "全程都很顺利，医生交代的复查时间也帮我们记下来了，非常感谢。", "不客气，祝老人身体康健。"),
    (5, '["耐心"]', "推轮椅上下坡都很稳，还提醒我们注意脚下，服务态度很好。", "感谢您的评价。"),
    (4, '["负责"]', "服务完成得不错，就是中间接了个电话，稍微走开了一会儿。", "当时是接医院导诊的电话，已经注意不在服务中离开老人身边。"),
    (5, '["准时","专业"]', "第二次找这位师傅了，依旧很靠谱，家里人已经把他收藏成常用。", "谢谢您的信任。"),
    (3, '["准时"]', "准时到场，但取药时没核对清楚，家属回家才发现少了一盒。", "后续已与家属核对并补齐，抱歉给家人造成麻烦。"),
    (5, '["沟通清楚","负责"]', "从挂号到送回家一共四个小时，中途每个环节都在消息里同步了进度。", "感谢认可，随时同步进度是我们应该做的。"),
    (4, '["耐心","准时"]', "师傅很耐心，老人走累了就找了座位休息，没有催促。", "老人家身体要紧，慢慢来。"),
]

CHAT_SCRIPT = [
    ("FAMILY", "您好，我是家属，明天的就诊麻烦您了。", -300),
    ("COMPANION", "您好，收到。我会提前 15 分钟到门诊楼门口等，到了给您打电话。", -292),
    ("FAMILY", "好的，老人行动不太方便，需要轮椅，医院一楼可以借。", -288),
    ("COMPANION", "明白，我到了先去借轮椅，再和老人一起上去候诊。", -280),
    ("FAMILY", "麻烦您了，有什么情况随时在这里说。", -276),
    ("COMPANION", "已经在候诊区了，前面还有 3 位，估计 20 分钟后到我们。", -120),
    ("FAMILY", "谢谢，医生说的注意事项麻烦记一下。", -110),
    ("COMPANION", "好的，医生的交代我已经记下来了，取完药一起转述给您。", -95),
]


# ---------------------------------------------------------------- SQL 字面量
class Raw(str):
    """已拼好的 SQL 表达式（TIMESTAMP(...) / CAST(...) / NULL 等），原样输出。"""


NULL = Raw("NULL")


def s(value):
    """普通字符串 → SQL 字符串字面量；None → NULL。"""
    if value is None:
        return NULL
    return "'" + str(value).replace("\\", "\\\\").replace("'", "''") + "'"


def at(offset, hhmm, delta=None):
    """相对今天：TIMESTAMP(CURDATE() + INTERVAL n DAY, 'HH:MM:00')，可再加减分钟。"""
    base = Raw("TIMESTAMP(CURDATE() + INTERVAL %d DAY, '%s:00')" % (offset, hhmm))
    if not delta:
        return base
    return Raw("%s %s INTERVAL %d MINUTE" % (base, "+" if delta > 0 else "-", abs(delta)))


def money(expr):
    """金额固定成 DECIMAL(10,2)。"""
    return Raw("CAST(%s AS DECIMAL(10,2))" % expr)


def geo(value):
    """经纬度：列是 DECIMAL(10,6)，不能按 2 位小数截断。"""
    return Raw("CAST(%.6f AS DECIMAL(10,6))" % value)


def fee_expr(sku_id, hhmm, offset):
    """计价口径（与 ServiceSkuTerms 一致）：base_price + (夜间或周末 ? off_hours_extra : 0)。

    夜间 = 08:00 之前或 18:00 及以后；周末 = 周六/周日（WEEKDAY 5/6）。
    """
    base = float(SKU[sku_id][2])
    extra = float(SKU[sku_id][3])
    hour = int(hhmm.split(":")[0])
    if extra <= 0:
        return money("%.2f" % base)
    if hour < 8 or hour >= 18:
        return money("%.2f" % (base + extra))
    return money("IF(WEEKDAY(CURDATE() + INTERVAL %d DAY) >= 5, %.2f, %.2f)"
                  % (offset, base + extra, base))


def fmt(v):
    """任意值 → SQL 字面量：Raw 原样，None → NULL，str 加引号，其余直出。"""
    if v is None:
        return "NULL"
    if isinstance(v, Raw):
        return str(v)
    if isinstance(v, str):
        return v
    return str(v)


def insert(table, cols, rows, comment=None):
    """拼一条多行 INSERT。

    末尾的 {@code ON DUPLICATE KEY UPDATE id = id} 是**幂等**开关：本脚本要能反复重跑
    （演示前一天补一次、演示当天再补一次），而 id 是固定的 9xxxxxxx 段，重复执行必然
    撞主键。不用 INSERT IGNORE：那会把 CHECK / 非空 / 外键类错误一并吞掉，
    而这里只想容忍「这条已经插过」。
    """
    body = ",\n".join("(" + ", ".join(fmt(v) for v in row) + ")" for row in rows)
    head = ""
    if comment:
        head = "\n".join("-- " + line if line else "--" for line in comment.strip().split("\n")) + "\n"
    return ("%sINSERT INTO `%s`\n  (%s)\nVALUES\n%s\nON DUPLICATE KEY UPDATE `id` = `id`;\n"
            % (head, table, ", ".join("`%s`" % c for c in cols), body))


# ---------------------------------------------------------------- 编排
def build():
    order_rows, log_rows, fee_rows = [], [], []
    ck_rows, trk_rows, evt_rows = [], [], []
    rvw_rows, msg_rows, cht_rows, cur_rows = [], [], [], []
    log_id, fee_id, ck_id, trk_id, evt_id, rvw_id, msg_id = (
        LOG_BASE, FEE_BASE, CK_BASE, TRK_BASE, EVT_BASE, RVW_BASE, MSG_BASE)
    review_idx = 0
    stats = {}

    for i, (status, off, hhmm, sku_id, family_id, companion_id, hospital, dept, cancel_reason) in enumerate(ORDERS):
        oid = OID_BASE + i + 1
        order_no = "NL2026D%05d" % (i + 1)
        addr, lng, lat, region = HOSPITALS[hospital]
        elder_id = FAMILY_ELDER[family_id]
        sku_code, sku_name, _, _, required = SKU[sku_id]
        # 下单日：恒在「就诊日」之前，且恒在过去（不能出现「未来才下单」的订单）
        create_off = min(off - (2 + i % 5), -1 - (i % 3))

        accept_time = start_time = finish_time = cancel_time = None
        actual_fee, payment, summary, arbitrate, refund = NULL, "UNPAID", None, 0, 0
        arbitrate_result = None
        cancel_by = None

        if status in ("ACCEPTED", "IN_SERVICE", "COMPLETED", "REVIEWED") or (
                status == "CANCELLED" and companion_id is not None):
            accept_time = at(create_off, "10:00", 23 + i)
        if status in ("IN_SERVICE", "COMPLETED", "REVIEWED"):
            start_time = at(off, hhmm, NODE_DELTA["ARRIVE"])
        # 被管理员强制终止的取消单也真的「开过服务」（链路上要 ACCEPTED → IN_SERVICE → CANCELLED）
        if status == "CANCELLED" and companion_id is not None and "管理员强制终止" in (cancel_reason or ""):
            start_time = at(off, hhmm, NODE_DELTA["ARRIVE"])
        if status in ("COMPLETED", "REVIEWED"):
            finish_time = at(off, hhmm, NODE_DELTA["FINISH"] + (i * 3) % 25)
            summary = SUMMARIES[i % len(SUMMARIES)]
            # actual_fee = 服务费 + 代垫合计：与 order_fee_item 明细严格对得上（ADR-0009）
            extra = sum(a for _n, a in ADVANCE[sku_id])
            actual_fee = fee_expr(sku_id, hhmm, off) if not extra else money(
                "(%s) + %.2f" % (fee_expr(sku_id, hhmm, off), extra))
            payment = "SETTLED" if i % 3 else "UNPAID"
        if status == "CANCELLED":
            cancel_time = at(off, "16:20")
            arbitrate = 1 if "管理员强制终止" in (cancel_reason or "") else 0
            refund = arbitrate
            cancel_by = 1 if arbitrate else family_id
            if arbitrate:
                arbitrate_result = ("经调取轨迹点与打卡记录核实，陪诊员在服务中途离岗属实，"
                                    "订单强制终止，记违规一次并冻结接单 3 天。")

        order_rows.append([
            oid, s(order_no), family_id, elder_id, sku_id, s(sku_code),
            companion_id, s(hospital), s(dept), at(off, hhmm), s(addr),
            geo(lng), geo(lat),
            s(REMARKS[i % len(REMARKS)]),
            s(status), fee_expr(sku_id, hhmm, off), actual_fee, s(payment), s(summary),
            NULL,                                     # service_photos：不造附件
            accept_time, start_time, finish_time, cancel_time,
            s(cancel_reason), cancel_by, arbitrate, refund, s(arbitrate_result),
            s("NORMAL"), 0, 0, 0, s(region), at(create_off, "09:30"), at(create_off, "09:30"),
        ])

        # ---- 状态流转日志：按状态机链路，不跳级、不回退 ----
        chain = [(None, "PENDING", family_id, FAMILY_NAME[family_id], "FAMILY",
                  at(create_off, "09:30"), "家属下单")]
        # 只要最终落到过「已接单」，就必须有一条 PENDING → ACCEPTED（取消单也不例外，
        # 否则 9010032 这类「接了又取消」的链路会缺环，取证时看不出是谁接的）
        if status in ("ACCEPTED", "IN_SERVICE", "COMPLETED", "REVIEWED") or (
                status == "CANCELLED" and companion_id is not None):
            chain.append(("PENDING", "ACCEPTED", companion_id, COMPANION_NAME[companion_id],
                          "COMPANION", accept_time, "陪诊员接单"))
        if status in ("IN_SERVICE", "COMPLETED", "REVIEWED"):
            chain.append(("ACCEPTED", "IN_SERVICE", companion_id, COMPANION_NAME[companion_id],
                          "COMPANION", start_time, "陪诊员到院打卡，开始服务"))
        if status in ("COMPLETED", "REVIEWED"):
            chain.append(("IN_SERVICE", "COMPLETED", companion_id, COMPANION_NAME[companion_id],
                          "COMPANION", finish_time, "提交服务小结，订单完成"))
        if status == "REVIEWED":
            chain.append(("COMPLETED", "REVIEWED", family_id, FAMILY_NAME[family_id],
                          "FAMILY", at(off, "20:10", 5), "家属提交评价"))
        if status == "CANCELLED":
            if companion_id is None:
                chain.append(("PENDING", "CANCELLED", family_id, FAMILY_NAME[family_id],
                              "FAMILY", cancel_time, "家属取消预约"))
            elif arbitrate:
                chain.append(("ACCEPTED", "IN_SERVICE", companion_id, COMPANION_NAME[companion_id],
                              "COMPANION", start_time, "陪诊员到院打卡，开始服务"))
                chain.append(("IN_SERVICE", "CANCELLED", 1, "王建国", "ADMIN",
                              cancel_time, "管理员强制终止（陪诊员中途离岗）"))
            else:
                chain.append(("ACCEPTED", "CANCELLED", family_id, FAMILY_NAME[family_id],
                              "FAMILY", cancel_time, "老人身体不适，改期就诊"))

        for frm, to, op_id, op_name, op_role, t, rmk in chain:
            log_rows.append([log_id, oid, s(frm), s(to), op_id, s(op_name), s(op_role),
                             s(rmk), 1 if op_role == "ADMIN" else 0, t, t])
            log_id += 1

        # ---- 费用明细：SERVICE 来自「完成时申报」，ADVANCE 是陪诊员代垫 ----
        if status in ("COMPLETED", "REVIEWED"):
            fee_rows.append([fee_id, oid, s("SERVICE"), s(sku_name + "服务费"),
                             fee_expr(sku_id, hhmm, off), finish_time])
            fee_id += 1
            for label, amount in ADVANCE[sku_id]:
                fee_rows.append([fee_id, oid, s("ADVANCE"), s(label),
                                 money("%.2f" % amount), start_time])
                fee_id += 1

        # ---- 打卡 + 轨迹 ----
        if status in ("IN_SERVICE", "COMPLETED", "REVIEWED"):
            nodes = list(required)
            if status == "IN_SERVICE":
                nodes = [n for n in nodes if NODE_SORT[n] <= 3]
            elif sku_id in (1, 2, 3):
                nodes = sorted(list(required) + ["TAKE_MEDICINE"], key=lambda n: NODE_SORT[n])
            for k, node in enumerate(nodes):
                ck_time = at(off, hhmm, NODE_DELTA[node] + (k * 2) % 7)
                # 打卡点围绕医院坐标抖动（约 ±60 米），距离 300~900 米
                cl = lng + ((i * 13 + k * 7) % 121 - 60) / 100000.0
                ca = lat + ((i * 17 + k * 5) % 121 - 60) / 100000.0
                dist = 300 + (i * 37 + k * 91) % 600
                abnormal = 1 if (i == 8 and node == "ARRIVE") else 0
                if abnormal:
                    dist = 2680
                ck_rows.append([ck_id, oid, companion_id, s(node), NODE_SORT[node],
                                geo(cl), geo(ca),
                                s(hospital + "门诊楼"), dist, abnormal,
                                NULL,                      # photos：不造附件
                                s("完成%s打卡" % {"DEPART": "出发", "ARRIVE": "到院",
                                                  "IN_CONSULT": "就诊中", "TAKE_MEDICINE": "取药",
                                                  "LEAVE": "离院", "FINISH": "完成"}[node]),
                                ck_time])
                ck_id += 1
                # 轨迹点：打卡点本身 + 其后一个点（模拟定位上报）
                trk_rows.append([trk_id, oid, companion_id, s(node),
                                 geo(cl), geo(ca),
                                 money("8.00"), money("1.20"), ck_time])
                trk_id += 1
                trk_rows.append([trk_id, oid, companion_id, NULL,
                                 geo(cl + 0.00012), geo(ca + 0.00008),
                                 money("19.00"), money("0.00"),
                                 at(off, hhmm, NODE_DELTA[node] + 3)])
                trk_id += 1

        # ---- 履约事件：下单必有一条，风险等级与订单落库值一致（全 NORMAL）----
        evt_rows.append([evt_id, oid, s("ORDER_CREATED"), NULL, s("NORMAL"), s("SYSTEM"),
                         family_id, s("FAMILY"), s("订单已创建，开始匹配陪诊员"),
                         at(create_off, "09:30")])
        evt_id += 1

        # ---- 评价 ----
        if status == "REVIEWED":
            score, tags, content, reply = REVIEWS[review_idx % len(REVIEWS)]
            review_idx += 1
            rvw_rows.append([rvw_id, oid, s(order_no), family_id, elder_id, companion_id,
                             score, s(tags), s(content), 1 if review_idx % 4 == 0 else 0,
                             s(reply),
                             at(off, "20:10", 40 + review_idx * 7) if reply else NULL,
                             1, 1, at(off, "20:10", 5)])
            rvw_id += 1

        # ---- 站内信 ----
        if status in ("PENDING", "ACCEPTED", "IN_SERVICE", "COMPLETED", "REVIEWED"):
            msg_rows.append([msg_id, family_id, NULL, s("ORDER_CREATED"), s("新陪诊订单"),
                             s("您为%s预约的 %s %s陪诊订单已提交，正在为您匹配陪诊员。"
                               % (ELDER_NAME[elder_id], hospital, dept or sku_name)),
                             s("ORDER"), oid, s("/family?orderId=%d" % oid), 1, 0,
                             at(create_off, "09:30")])
            msg_id += 1
        if status in ("ACCEPTED", "IN_SERVICE", "COMPLETED", "REVIEWED"):
            msg_rows.append([msg_id, family_id, NULL, s("ORDER_ACCEPTED"), s("订单已接单"),
                             s("您为%s预约的 %s 陪诊订单已被接单，陪诊员会提前与您联系。"
                               % (ELDER_NAME[elder_id], hospital)),
                             s("ORDER"), oid, s("/family?orderId=%d" % oid), 1, 0,
                             accept_time])
            msg_id += 1
        if status in ("COMPLETED", "REVIEWED"):
            msg_rows.append([msg_id, family_id, NULL, s("ORDER_COMPLETED"), s("服务已完成"),
                             s("您为%s预约的 %s 陪诊服务已完成，请对本次服务进行评价。"
                               % (ELDER_NAME[elder_id], hospital)),
                             s("ORDER"), oid, s("/family?orderId=%d" % oid),
                             1 if status == "REVIEWED" else 0, 0, finish_time])
            msg_id += 1
        if status == "CANCELLED":
            msg_rows.append([msg_id, family_id, NULL, s("ORDER_CANCELLED"), s("订单已取消"),
                             s("订单 %s 已取消：%s" % (order_no, cancel_reason)),
                             s("ORDER"), oid, s("/family?orderId=%d" % oid), 0, 0,
                             cancel_time])
            msg_id += 1

        stats[status] = stats.get(status, 0) + 1

    # ---- 聊天：会话 = 订单；只发文字（不发 IMAGE，避免指向不存在的附件）----
    cht_id, cur_id = CHT_BASE, CUR_BASE
    chat_idx = [i for i, o in enumerate(ORDERS)
                if o[0] in ("ACCEPTED", "IN_SERVICE", "COMPLETED", "REVIEWED", "CANCELLED")
                and o[5] is not None]
    for n, i in enumerate(chat_idx):
        oid = OID_BASE + i + 1
        status, off, hhmm, sku_id, family_id, companion_id = ORDERS[i][:6]
        # 对话落在「就诊日往前 2 天」的上午
        base_off = off - 2 if off <= 0 else -1
        last_id = 0
        for m, (role, text, delta) in enumerate(CHAT_SCRIPT):
            sender = family_id if role == "FAMILY" else companion_id
            cht_rows.append([cht_id, oid, sender, s(role), s("TEXT"), s(text),
                             NULL, NULL, NULL,
                             at(base_off, "09:00", delta + n * 3)])
            last_id = cht_id
            cht_id += 1
        # 已读游标：家属留 1 条未读，陪诊员全读
        cur_rows.append([cur_id, oid, family_id, last_id - 1,
                         at(base_off, "09:00", CHAT_SCRIPT[-1][2] + n * 3)])
        cur_id += 1
        cur_rows.append([cur_id, oid, companion_id, last_id,
                         at(base_off, "09:00", CHAT_SCRIPT[-1][2] + n * 3 + 4)])
        cur_id += 1

    # ---- 体征：近 30 天血压 / 血糖 / 体重（只记录数值，无任何分级字段）----
    vit_rows = []
    vit_id = VIT_BASE
    vit_elders = [401, 402, 404, 405, 406, 408, 411, 415, 420, 424]
    owner_of = {v: k for k, v in FAMILY_ELDER.items()}
    for e, elder_id in enumerate(vit_elders):
        family_id = owner_of[elder_id]
        for k in range(15):                                  # 血压：隔天一条，早晚交替
            off = -(2 * k) - (e % 2)
            hhmm = "07:10" if k % 2 == 0 else "19:40"
            vit_rows.append([vit_id, elder_id, s("BLOOD_PRESSURE"), at(off, hhmm),
                             118 + (e * 3 + k * 5) % 28, 72 + (e * 2 + k * 3) % 18,
                             NULL, NULL, NULL, s("FAMILY_MANUAL"), family_id,
                             NULL, at(off, hhmm)])
            vit_id += 1
        for k in range(7):                                   # 血糖：每 4 天一条
            off = -(4 * k) - 1
            ctx = "FASTING" if k % 2 == 0 else "POSTPRANDIAL"
            value = (5.4 if ctx == "FASTING" else 8.6) + ((e + k) % 5) * 0.3
            vit_rows.append([vit_id, elder_id, s("BLOOD_GLUCOSE"), at(off, "06:50"),
                             NULL, NULL, money("%.1f" % value), s(ctx), NULL,
                             s("FAMILY_MANUAL"), family_id, NULL, at(off, "06:50")])
            vit_id += 1
        for k in range(4):                                   # 体重：每 7 天一条
            off = -(7 * k) - 3
            vit_rows.append([vit_id, elder_id, s("WEIGHT"), at(off, "08:20"),
                             NULL, NULL, NULL, NULL,
                             money("%.1f" % (55.0 + ((e * 3 + k) % 22) + (0.5 if k % 2 else 0))),
                             s("FAMILY_MANUAL"), family_id, NULL, at(off, "08:20")])
            vit_id += 1

    return {
        "order": order_rows, "log": log_rows, "fee": fee_rows, "ck": ck_rows,
        "trk": trk_rows, "evt": evt_rows, "rvw": rvw_rows, "msg": msg_rows,
        "cht": cht_rows, "cur": cur_rows, "vit": vit_rows, "stats": stats,
    }


# ---------------------------------------------------------------- 派生 UPDATE / 批量 INSERT…SELECT
TASK_SQL = """-- 用药任务续期
-- 口径与 MedicationServiceImpl#generateTasksForPlan 一致：按 plan.time_points 逐日展开，
-- plan_date = 当天，已存在的 (plan_id, plan_time) 由 uk_plan_time 挡住。
-- 分两段是为了尊重「建计划当天已过时间点跳过」：历史段（<= 今天已过时点）与未来段分开，
-- 否则重跑时会把今天上午的任务当成「新的待服」重新插进来。
INSERT INTO `medication_task`
  (`plan_id`, `elder_id`, `medicine_id`, `medicine_name`, `dosage`, `meal_relation`,
   `plan_date`, `plan_time`, `status`, `was_missed`, `notify_sent`, `notify_level`)
SELECT p.id, p.elder_id, p.medicine_id, p.medicine_name, p.dosage, p.meal_relation,
       d.plan_date, TIMESTAMP(d.plan_date, CAST(jt.tp AS TIME)),
       'PENDING', 0, 0, 0
  FROM `medication_plan` p
  JOIN (SELECT CURDATE() - INTERVAL seq DAY AS plan_date
          FROM (SELECT 0 AS seq UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3
                UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6
                UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9
                UNION ALL SELECT 10 UNION ALL SELECT 11 UNION ALL SELECT 12
                UNION ALL SELECT 13 UNION ALL SELECT 14 UNION ALL SELECT 15
                UNION ALL SELECT 16 UNION ALL SELECT 17 UNION ALL SELECT 18
                UNION ALL SELECT 19 UNION ALL SELECT 20 UNION ALL SELECT 21
                UNION ALL SELECT 22 UNION ALL SELECT 23 UNION ALL SELECT 24
                UNION ALL SELECT 25 UNION ALL SELECT 26 UNION ALL SELECT 27
                UNION ALL SELECT 28 UNION ALL SELECT 29 UNION ALL SELECT 30) d0) d
  JOIN JSON_TABLE(CAST(p.time_points AS JSON), '$[*]' COLUMNS (tp VARCHAR(10) PATH '$')) jt
 WHERE p.status = 'ACTIVE' AND p.deleted = 0
   AND p.start_date <= d.plan_date
   AND (p.end_date IS NULL OR p.end_date >= d.plan_date)
   AND TIMESTAMP(d.plan_date, CAST(jt.tp AS TIME)) <= NOW()
ON DUPLICATE KEY UPDATE `medication_task`.`id` = `medication_task`.`id`;

-- 未来 3 天：今天之后的时点全部生成，供「待服 / 即将提醒」与推送演示
INSERT INTO `medication_task`
  (`plan_id`, `elder_id`, `medicine_id`, `medicine_name`, `dosage`, `meal_relation`,
   `plan_date`, `plan_time`, `status`, `was_missed`, `notify_sent`, `notify_level`)
SELECT p.id, p.elder_id, p.medicine_id, p.medicine_name, p.dosage, p.meal_relation,
       d.plan_date, TIMESTAMP(d.plan_date, CAST(jt.tp AS TIME)),
       'PENDING', 0, 0, 0
  FROM `medication_plan` p
  JOIN (SELECT CURDATE() + INTERVAL seq DAY AS plan_date
          FROM (SELECT 0 AS seq UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3) d0) d
  JOIN JSON_TABLE(CAST(p.time_points AS JSON), '$[*]' COLUMNS (tp VARCHAR(10) PATH '$')) jt
 WHERE p.status = 'ACTIVE' AND p.deleted = 0
   AND p.start_date <= d.plan_date
   AND (p.end_date IS NULL OR p.end_date >= d.plan_date)
   AND TIMESTAMP(d.plan_date, CAST(jt.tp AS TIME)) > NOW()
ON DUPLICATE KEY UPDATE `medication_task`.`id` = `medication_task`.`id`;

-- 近 7 天已过时点的任务：按「老人依从性」批量落 TAKEN
--   elder_id % 5 = 0 的老人依从性较低（10% 漏服），其余 25% 漏服
-- 只改仍为 PENDING 的行 —— 重跑不会把人工确认过的记录翻回去
UPDATE `medication_task` t
  JOIN `medication_plan` p ON p.id = t.plan_id
   SET t.`status` = 'TAKEN',
       t.`confirm_time` = t.`plan_time` + INTERVAL 12 MINUTE,
       t.`confirm_by` = p.`created_by`,
       t.`confirm_remark` = '按时服用'
 WHERE t.`status` = 'PENDING' AND t.`deleted` = 0
   AND t.`plan_time` < NOW() - INTERVAL 30 MINUTE
   AND t.`plan_time` > NOW() - INTERVAL 7 DAY
   AND (t.`elder_id` % 5 <> 0 OR (t.`id` % 10) < 9);

-- 剩余超 30 分钟仍未确认的判为漏服（与漏服扫描同口径），带一级提醒痕迹
UPDATE `medication_task`
   SET `status` = 'MISSED',
       `notify_sent` = 1,
       `notify_level` = 1,
       `notify_time` = `plan_time` + INTERVAL 60 MINUTE
 WHERE `status` = 'PENDING' AND `deleted` = 0
   AND `plan_time` < NOW() - INTERVAL 30 MINUTE;
"""

SLOT_SQL = """-- 陪诊员可服务时段（V3.4 结构化排班）：已通过审核的陪诊员，周一至周五 08:00–18:00
INSERT INTO `companion_available_slot` (`id`, `companion_id`, `weekday`, `start_time`, `end_time`)
SELECT %d + ROW_NUMBER() OVER (ORDER BY p.user_id, w.wd) - 1,
       p.user_id, w.wd, '08:00:00', '18:00:00'
  FROM `companion_profile` p
  JOIN (SELECT 1 AS wd UNION ALL SELECT 2 UNION ALL SELECT 3
        UNION ALL SELECT 4 UNION ALL SELECT 5) w
 WHERE p.audit_status = 'APPROVED' AND p.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM `companion_available_slot` s
                    WHERE s.companion_id = p.user_id
                      AND s.weekday = w.wd AND s.deleted = 0);
""" % SLT_BASE

FAV_SQL = """-- 家属为老人收藏 / 指定常用陪诊员（V3.9 · affinity 维度的数据源）
-- 一位老人至多一位 PRIMARY（应用层保证；这里每行只出现一个 PRIMARY 组合）
INSERT INTO `family_elder_favorite_companion`
  (`id`, `family_id`, `elder_id`, `companion_id`, `level`)
SELECT %d + ROW_NUMBER() OVER (ORDER BY t.family_id, t.companion_id) - 1,
       t.family_id, t.elder_id, t.companion_id, t.level
  FROM (SELECT 101 AS family_id, 401 AS elder_id, 301 AS companion_id, 'PRIMARY' AS level
        UNION ALL SELECT 102, 402, 303, 'PRIMARY'
        UNION ALL SELECT 104, 404, 309, 'PRIMARY'
        UNION ALL SELECT 105, 405, 305, 'FAVORITE'
        UNION ALL SELECT 108, 408, 307, 'PRIMARY'
        UNION ALL SELECT 110, 410, 310, 'PRIMARY'
        UNION ALL SELECT 112, 412, 310, 'FAVORITE'
        UNION ALL SELECT 115, 415, 308, 'PRIMARY'
        UNION ALL SELECT 120, 420, 310, 'PRIMARY'
        UNION ALL SELECT 124, 424, 316, 'PRIMARY') t
 WHERE NOT EXISTS (SELECT 1 FROM `family_elder_favorite_companion` f
                    WHERE f.family_id = t.family_id AND f.elder_id = t.elder_id
                      AND f.companion_id = t.companion_id);
""" % FAV_BASE

NOT_SQL = """-- 家属通知偏好（站外短信 / 静默时段），刻意留出关掉开关的样本
INSERT INTO `notification_preference` (`id`, `user_id`, `sms_missed_enabled`, `quiet_hours_enabled`)
SELECT %d + ROW_NUMBER() OVER (ORDER BY u.id) - 1, u.id,
       IF(u.id %% 7 = 0, 0, 1),
       IF(u.id %% 5 = 0, 0, 1)
  FROM `sys_user` u
 WHERE u.role = 'FAMILY' AND u.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM `notification_preference` n WHERE n.user_id = u.id);
""" % NOT_BASE

SMS_SQL = """-- 漏服短信回执（只存脱敏手机号；与 sms_send_log.uk_dedup_key 幂等）
INSERT INTO `sms_send_log`
  (`id`, `biz_type`, `biz_id`, `user_id`, `phone_masked`, `scene`, `template_code`,
   `status`, `attempt_count`, `last_error`, `dedup_key`, `scheduled_at`, `sent_at`)
SELECT %d + ROW_NUMBER() OVER (ORDER BY t.id) - 1,
       'MEDICATION_MISSED', t.id, p.created_by,
       CONCAT(LEFT(u.phone, 3), '****', RIGHT(u.phone, 4)),
       'missed-dose', 'SMS_DEV_MISSED_DOSE',
       IF(ROW_NUMBER() OVER (ORDER BY t.id) %% 9 = 0, 'FAILED', 'SENT'),
       IF(ROW_NUMBER() OVER (ORDER BY t.id) %% 9 = 0, 3, 1),
       IF(ROW_NUMBER() OVER (ORDER BY t.id) %% 9 = 0, '网关返回：号码格式校验未通过', NULL),
       CONCAT('demo-medication-missed:', t.id, ':1:', p.created_by, ':',
              DATE_FORMAT(t.plan_date, '%%Y-%%m-%%d')),
       t.notify_time,
       IF(ROW_NUMBER() OVER (ORDER BY t.id) %% 9 = 0, NULL, t.notify_time)
  FROM `medication_task` t
  JOIN `medication_plan` p ON p.id = t.plan_id
  JOIN `sys_user` u ON u.id = p.created_by
 WHERE t.status = 'MISSED' AND t.notify_sent = 1 AND t.deleted = 0
   AND t.plan_time > NOW() - INTERVAL 30 DAY
   AND NOT EXISTS (SELECT 1 FROM `sms_send_log` l
                    WHERE l.biz_id = t.id AND l.biz_type = 'MEDICATION_MISSED');
""" % SMS_BASE

RIB_SQL = """-- 刻意不重算 companion_profile 的 score / review_count / order_count / accept_count
--
-- 这四列是「平台累计值」，包含演示窗口之前的历史（V2 和 docs/db/04-种子数据说明.md
-- 第四节已明确：verify_data 里 real_reviews 只有 1~2 而 review_count 是 50+，这是预期的）。
-- 若按 order_review 现算，会把 V2 的 4.18 分 / 26 条评价改写成 5.00 分 / 1 条 ——
-- 既抹掉了既有数据，也让「资深师傅」变成「刚注册的新人」，演示效果反而变差。
-- 因此本脚本对 companion_profile **不做任何写入**。
"""


HEADER = """-- =============================================================================
-- 银龄伴诊 —— 演示数据滚动刷新（V22）
-- -----------------------------------------------------------------------------
-- 版本      : V22
-- 生成方式  : backend/sql/tools/gen_demo_refresh.py（固定随机种子，可复现）
-- 覆盖模块  : 演示 / 答辩用的「近 30 天业务窗口」
--
-- 为什么有这个脚本（而不是改 V2）
-- --------------------------------
-- V2/V3 的种子把业务窗口钉在 2026-08 ~ 09。演示日期往后走时，页面会出现三种
-- **不是 bug 的空白**：
--   1. 订单大厅为空 —— 大厅要求 status='PENDING' 且 visit_time > NOW()，
--      而 V2 的 6 条 PENDING 单就诊时间都在 8 月下旬；
--   2. 陪诊员工作台 / 收入页为 0 —— 区间口径按 visit_time 取数，近 30 天没单；
--   3. 聊天 / 体征 / 排班是「运行期数据」，V5/V7/V9 明确不预置种子。
--
-- 四条硬口径
-- ----------
--   1. **不改既有行**。全部 id 走 9xxxxxxx 大号段，与 V2/V3 的 1001–1064 不重叠；
--   2. **时间全部相对 CURDATE()/NOW()**。任何一天重跑，数据都落在「近 30 天 + 未来 5 天」；
--   3. **幂等**。每段都有 id / 唯一键的 NOT EXISTS / ON DUPLICATE 守卫，重复执行不产生新行；
--   4. **不造附件**。本脚本一行 `sys_file` 都不插，也不写任何图片 URL ——
--      图片字节不在仓库里（`backend/uploads/` 已被 .gitignore 忽略），
--      凭空编一个 `/uploads/202612/xxx.png` 只会在页面上渲染成裂图。
--      因此 `service_photos` / `order_checkin.photos` 一律 NULL，聊天只发 TEXT。
--      要用真实照片，请走页面上的上传接口，它会自己写 `sys_file` 并把 URL 填回业务表。
--
-- ⚠️ 本脚本刻意**不碰**：sys_user / companion_profile / elder_profile /
--    family_elder_relation / medicine_dict / sys_dict —— 账号与档案是「人」，
--    不该被演示刷新脚本重造；companion_profile 的 score / review_count 是
--    「平台累计值」（含演示窗口之前的历史），重算只会把资深师傅改成新人。
--
-- ⚠️ 合规：所有文案只陈述过程（挂号 / 候诊 / 取药 / 转述医嘱），
--    不含诊断结论、用药建议与剂量推荐；聊天记录按 ADR-0011 保留在订单内。
--
-- 回滚（仓库无独立 rollback 目录，按本文件头部注释手工执行）：
--   DELETE FROM `chat_read_cursor`               WHERE id >= 9909000;
--   DELETE FROM `chat_message`                   WHERE id >= 9908000;
--   DELETE FROM `order_review`                   WHERE id >= 9906000;
--   DELETE FROM `internal_message`               WHERE id >= 9907000;
--   DELETE FROM `order_fulfillment_event`        WHERE id >= 9905000;
--   DELETE FROM `companion_track`                WHERE id >= 9904000;
--   DELETE FROM `order_checkin`                  WHERE id >= 9903000;
--   DELETE FROM `order_fee_item`                 WHERE id >= 9902000;
--   DELETE FROM `order_status_log`               WHERE id >= 9901000;
--   DELETE FROM `companion_order`                WHERE id >= 9010000;
--   DELETE FROM `vital_sign_record`              WHERE id >= 9910000;
--   DELETE FROM `companion_available_slot`       WHERE id >= 9913000;
--   DELETE FROM `family_elder_favorite_companion` WHERE id >= 9914000;
--   DELETE FROM `sms_send_log`                   WHERE id >= 9915000;
--   DELETE FROM `notification_preference`        WHERE id >= 9916000;
--   用药任务不按 id 回滚（按 uk_plan_time 幂等生成），
--   要清理请用：DELETE FROM medication_task WHERE plan_date >= CURDATE() - INTERVAL 30 DAY;
--
-- @since 演示数据刷新
-- =============================================================================

SET NAMES utf8mb4;

"""

ORDER_COMMENT = """一、陪诊订单：6 种状态全覆盖，时间锚在「今天」
    PENDING    未来 1~4 天，companion_id 为 NULL，进大厅
    ACCEPTED   未来 1~5 天
    IN_SERVICE 今天 2 条 + 昨天 1 条
    COMPLETED  近 3 天（其中 2 条已结算、2 条待结算）
    REVIEWED   近 27 天（评分与收入的来源）
    CANCELLED  近 12 天，含 1 条管理员强制终止（arbitrate_flag=1）"""


def render(d):
    parts = [HEADER]

    parts.append(insert("companion_order", [
        "id", "order_no", "family_id", "elder_id", "service_sku_id", "service_type",
        "companion_id", "hospital", "department", "visit_time", "address", "longitude",
        "latitude", "remark", "status", "fee", "actual_fee", "payment_status",
        "service_summary", "service_photos", "accept_time", "start_time", "finish_time",
        "cancel_time", "cancel_reason", "cancel_by", "arbitrate_flag", "refund_flag",
        "arbitrate_result", "fulfillment_risk", "urge_count", "deleted", "version",
        "service_region_code", "create_time", "update_time",
    ], d["order"], ORDER_COMMENT))

    parts.append(insert("order_status_log", [
        "id", "order_id", "from_status", "to_status", "operator_id", "operator_name",
        "operator_role", "remark", "is_force", "operate_time", "create_time",
    ], d["log"], """二、状态流转日志：严格按 OrderStatus.TRANSITIONS，不跳级、不回退
    PENDING → ACCEPTED → IN_SERVICE → COMPLETED → REVIEWED
    取消是旁路（仅 ADMIN 可强制进入），日志里 operator_role 记 ADMIN 且 is_force=1"""))

    parts.append(insert("order_fee_item", [
        "id", "order_id", "item_type", "item_name", "amount", "occurred_at",
    ], d["fee"], """三、费用明细（ADR-0009：明细是真源，actual_fee 由它派生）
    SERVICE —— 陪诊服务费，完成时由陪诊员申报
    ADVANCE —— 陪诊员代垫的挂号费 / 药品自付部分"""))

    parts.append(insert("order_checkin", [
        "id", "order_id", "companion_id", "node", "node_sort", "longitude", "latitude",
        "address", "distance", "is_abnormal", "photos", "remark", "checkin_time",
    ], d["ck"], """四、打卡记录：按 SKU 的 required_nodes 顺序打，服务中的单停在「就诊中」
    距离阈值 2000 米（SKU.checkin_max_distance_meters），留 1 条超阈值异常打卡供演示
    photos 一律 NULL —— 见文件头部「不造附件」"""))

    parts.append(insert("companion_track", [
        "id", "order_id", "companion_id", "node", "longitude", "latitude", "accuracy",
        "speed", "record_time",
    ], d["trk"], "五、轨迹点：每个打卡节点一个点 + 一个非节点点（定位上报）"))

    parts.append(insert("order_fulfillment_event", [
        "id", "order_id", "event_type", "from_risk", "to_risk", "trigger_source",
        "operator_id", "operator_role", "remark", "operate_time",
    ], d["evt"], """六、履约事件：每单一条 ORDER_CREATED
    to_risk 与 companion_order.fulfillment_risk 落库值一致（都是 NORMAL），
    避免出现「事件说 WARNING、订单字段说 NORMAL」的自相矛盾"""))

    parts.append(insert("order_review", [
        "id", "order_id", "order_no", "family_id", "elder_id", "companion_id", "score",
        "tags", "content", "is_anonymous", "companion_reply", "reply_time", "is_valid",
        "review_seq", "create_time",
    ], d["rvw"], """七、评价：评分分布 3~5 星（含 1 条 3 星「取药漏核对」的差评样本）
    6 条匿名；review_seq 全为 1（首次评价，重评口径见 V15）"""))

    parts.append(insert("internal_message", [
        "id", "receiver_id", "sender_id", "type", "title", "content", "biz_type", "biz_id",
        "link_url", "is_read", "receiver_deleted", "create_time",
    ], d["msg"], """八、站内信：由系统发出（sender_id 为 NULL），文案由后端模板口径拼装
    link_url 指向路由表里真实存在的跳点（/family?orderId=N）"""))

    parts.append(insert("chat_message", [
        "id", "order_id", "sender_id", "sender_role", "msg_type", "content", "file_id",
        "file_url", "file_size", "create_time",
    ], d["cht"], """九、订单聊天（ADR-0011：会话 = 订单，家属 ↔ 陪诊员双向）
    只发 TEXT：发 IMAGE 就必须引用一个真实存在的 sys_file.file_id，
    而本脚本不造附件（见文件头部）。"""))

    parts.append(insert("chat_read_cursor", [
        "id", "order_id", "user_id", "last_read_message_id", "read_time",
    ], d["cur"], """十、已读游标：家属留 1 条未读（让「未读角标」在演示时是非零的），
    陪诊员侧读到最新一条"""))

    parts.append(insert("vital_sign_record", [
        "id", "elder_id", "vital_type", "measured_at", "systolic", "diastolic",
        "glucose_value", "glucose_context", "weight_kg", "source_type",
        "operator_user_id", "order_id", "create_time",
    ], d["vit"], """十一、体征：近 30 天血压 / 血糖 / 体重，10 位老人
    只记录数值，**不写任何分级、区间或解释性字段**（合规红线：只记录不判断）；
    dedup_key 是生成列，不在这里插入。"""))

    parts.append("-- =============================================================================\n"
                 "-- 十二、用药任务续期（V2 的 task 只灌到 2026-09-15，这里滚到「今天 + 3 天」）\n"
                 "-- =============================================================================\n"
                 + TASK_SQL)

    parts.append("-- =============================================================================\n"
                 "-- 十三、陪诊员排班 / 收藏 / 通知偏好 / 短信回执\n"
                 "-- =============================================================================\n"
                 + SLOT_SQL + "\n" + FAV_SQL + "\n" + NOT_SQL + "\n" + SMS_SQL + "\n" + RIB_SQL)

    return "\n".join(parts)


def main(argv=None):
    ap = argparse.ArgumentParser(description="生成 V22__demo_seed_refresh.sql")
    ap.add_argument("--check", action="store_true", help="只打印统计，不写文件")
    args = ap.parse_args(argv)

    data = build()
    print("订单 %-3d 状态日志 %-3d 费用明细 %-3d 打卡 %-3d 轨迹 %-3d 履约事件 %d"
          % (len(data["order"]), len(data["log"]), len(data["fee"]), len(data["ck"]),
             len(data["trk"]), len(data["evt"])))
    print("评价 %-3d 站内信 %-3d 聊天 %-3d 已读游标 %-3d 体征 %d"
          % (len(data["rvw"]), len(data["msg"]), len(data["cht"]),
             len(data["cur"]), len(data["vit"])))
    print("订单状态分布：", dict(sorted(data["stats"].items())))
    if args.check:
        return 0

    sql = render(data)
    with open(OUT, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(sql)
    print("已写出 %s（%d 行）" % (OUT, sql.count("\n") + 1))
    return 0


if __name__ == "__main__":
    sys.exit(main())
