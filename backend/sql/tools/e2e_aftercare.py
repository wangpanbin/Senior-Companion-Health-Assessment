"""银龄伴诊 诊后清单（ADR-0027）—— 端到端实测（真实 HTTP 打 8080 + 真实库断言）。

用法：
    python e2e_aftercare.py
        # 前提：后端已在 8080 启动（SPRING_PROFILES_ACTIVE=dev），MySQL 与 Redis 可用，
        #      且 Flyway 已应用到 V23（aftercare_* 四张表存在）

覆盖（对应 docs/api/16-aftercare.md 与 docs/adr/0027）：
  A 鉴权矩阵：未登录 401；ADMIN 读到 403；无关家属 13004；ELDER 写请求 403
  B 订单状态门禁：PENDING / ACCEPTED 订单建清单 -> 13002，且库里不落行
  C 幂等：同一订单重复创建返回同一条清单（库内仍只有一行）
  D 三类条目：报告新增与编辑；条目不存在 -> 13003
  E 复诊：日期早于今天 -> 13005；标记 DONE 后改状态或改内容 -> 13006
  F 附件：专属端点上传成功；/uploads 直连 403；受控端点 200 且 nosniff；第 4 个 -> 13007
  G 两套词表：医嘱正文含剂量可保存（用户数据不过医疗词表）；含加微信 -> 6003
  H 时间线联动：老人健康时间线出现 AFTERCARE 事件，文本不含判断词与项目名

为什么必须跑这一层（不只有单测）：
    本模块最关键的两条不变量都是跨层的 ——
    (1) ADMIN 完全不可见同时依赖控制器注解与 UploadAccessGuardFilter，
        单测只能证明注解在、名单里有它，证明不了 /uploads 直连真的被 403；
    (2) 用户转述不过医疗词表、平台文案过医疗词表是一条分流规则，
        单测各自都能绿，而真实链路上很可能两边都过或都不过。

数据安全：不动种子账号本身。脚本只用种子订单做只读定位，
所有写入都落在该订单新建的诊后清单上，退出前按 order_id 物理清理
（含 sys_file 行与已落盘的附件文件）；断言失败 / 中途异常同样走 finally 清理。
"""
import base64
import datetime as dt
import json
import os
import secrets
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request

BASE = "http://127.0.0.1:8080/api"
REDIS_CLI = r"D:\develop\Redis-8.8.0\redis-cli.exe"
MYSQL = r"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"
DB = "nianglin"

HERE = os.path.dirname(os.path.abspath(__file__))
BACKEND_ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, HERE)
from fixture_credentials import PASSWORD as SEED_PASSWORD  # noqa: E402

PASSWORD = SEED_PASSWORD

# 1x1 透明 PNG：附件只验能传、能受控读、能直连被拦，不关心图片内容
PNG_BYTES = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg=="
)

results = []
TOUCHED_ORDER_ID = None
CREATED_FILE_IDS = []
CREATED_FILE_URLS = []


def check(name, ok, detail=""):
    results.append((name, bool(ok), detail))
    print("[%s] %s%s" % ("PASS" if ok else "FAIL", name, ("  -> " + detail) if detail else ""))
    sys.stdout.flush()


def url_of(path):
    safe = "/?&=:%+,[]@!$()*;"
    return BASE + urllib.parse.quote(path, safe=safe)


def call(method, path, body=None, token=None, timeout=60):
    data = json.dumps(body, ensure_ascii=False).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url_of(path), data=data, method=method)
    req.add_header("Content-Type", "application/json;charset=UTF-8")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, (json.loads(raw) if raw else {})
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "replace")
        try:
            return e.code, json.loads(raw)
        except ValueError:
            return e.code, {"raw": raw[:300]}


def raw_call(method, path, data=None, headers=None, token=None, timeout=120):
    """不走 JSON 封装的调用：multipart 上传与二进制下载都用它。"""
    req = urllib.request.Request(url_of(path), data=data, method=method)
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, dict(resp.headers), resp.read()
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers or {}), e.read()

def multipart(field, filename, content_type, content):
    boundary = "----nianglin-e2e-" + secrets.token_hex(8)
    crlf = bytes([13, 10])
    head = ("--" + boundary).encode() + crlf
    disp = ("Content-Disposition: form-data; name=" + chr(34) + field + chr(34) +
            "; filename=" + chr(34) + filename + chr(34)).encode() + crlf
    ctype = ("Content-Type: " + content_type).encode() + crlf + crlf
    tail = crlf + ("--" + boundary + "--").encode() + crlf
    body = head + disp + ctype + content + tail
    return body, {"Content-Type": "multipart/form-data; boundary=" + boundary}


def mysql_value(sql):
    out = subprocess.run(
        [MYSQL, "--host=127.0.0.1", "--port=3306", "--user=root",
         "--password=" + os.environ.get("MYSQL_PASSWORD", ""),
         "--batch", "--skip-column-names", "--raw",
         "--default-character-set=utf8mb4", "--database=" + DB, "-e", sql],
        capture_output=True, text=True, encoding="utf-8", errors="replace")
    if out.returncode != 0:
        print("[SQL 失败] %s" % (out.stderr or "").strip()[:300])
    return (out.stdout or "").strip()


def mysql_int(sql):
    try:
        return int(mysql_value(sql) or 0)
    except ValueError:
        return -1


def redis_get(key):
    return subprocess.run([REDIS_CLI, "GET", key], capture_output=True,
                          text=True).stdout.strip()


def login_ok(username, password=PASSWORD):
    _, body = call("GET", "/auth/captcha")
    key = body["data"]["captchaKey"]
    code = redis_get("captcha:" + key)
    _, body = call("POST", "/auth/login", {
        "username": username, "password": password,
        "captchaKey": key, "captchaCode": code})
    if body.get("code") != 200:
        raise RuntimeError("登录 %s 失败：%s" % (username, body))
    return body["data"]["accessToken"]


def username_of(user_id):
    return mysql_value("SELECT username FROM sys_user WHERE id=%d LIMIT 1;" % int(user_id))


def pick_involved_order():
    """挑一单已终态且有陪诊员的订单：诊后清单只在这类状态下可写。"""
    sql = ("SELECT id, family_id, elder_id, companion_id, status FROM companion_order "
           "WHERE deleted=0 AND companion_id IS NOT NULL "
           "AND status IN (\"COMPLETED\", \"REVIEWED\") ORDER BY id LIMIT 1;")
    row = mysql_value(sql)
    if not row:
        return None
    parts = row.split("\t")
    if len(parts) < 5:
        return None
    return {"id": int(parts[0]), "familyId": int(parts[1]), "elderId": int(parts[2]),
            "companionId": int(parts[3]), "status": parts[4]}


def pick_pending_order():
    """全局挑一单 PENDING / ACCEPTED：状态门禁与「哪一家人」无关，限定同一家属会漏覆盖。

    返回 (order_id, family_user_id) 或 None。
    """
    sql = ("SELECT id, family_id FROM companion_order WHERE deleted=0 "
           "AND status IN (\"PENDING\", \"ACCEPTED\") ORDER BY id LIMIT 1;")
    row = mysql_value(sql)
    if not row:
        return None
    parts = row.split("\t")
    if len(parts) < 2:
        return None
    return int(parts[0]), int(parts[1])


def elder_user_id(elder_id):
    return mysql_int("SELECT user_id FROM elder_profile WHERE id=%d LIMIT 1;" % int(elder_id))


def cleanup():
    if TOUCHED_ORDER_ID is None:
        return
    for t in ("aftercare_report", "aftercare_advice", "aftercare_followup", "aftercare_checklist"):
        mysql_value("DELETE FROM %s WHERE order_id=%d;" % (t, int(TOUCHED_ORDER_ID)))
    # sys_file 的数字主键是 id，但接口下发的是 varchar 的 file_id ——
    # 两者别混用：早期版本对 file_id 做 int() 直接 ValueError，
    # 结果整段清理失败、附件行与落盘文件都留在了库里。
    if CREATED_FILE_IDS:
        ids = ",".join(chr(39) + str(i) + chr(39) for i in CREATED_FILE_IDS)
        mysql_value("DELETE FROM sys_file WHERE file_id IN (%s);" % ids)
    for rel in CREATED_FILE_URLS:
        local = os.path.join(BACKEND_ROOT, rel.lstrip("/").replace("/", os.sep))
        try:
            if os.path.exists(local):
                os.remove(local)
        except OSError:
            pass

def main():
    global TOUCHED_ORDER_ID

    print("=" * 74)
    print("诊后清单（ADR-0027）端到端实测")
    print("=" * 74)

    order = pick_involved_order()
    if not order:
        print("!! 库里找不到「已终态 + 有陪诊员」的订单：先按 docs/agents/local-runbook.md 造数")
        return 2
    print("锚定订单 %d（%s，家属 %d / 老人 %d / 陪诊员 %d）"
          % (order["id"], order["status"], order["familyId"], order["elderId"], order["companionId"]))
    TOUCHED_ORDER_ID = order["id"]

    family_name = username_of(order["familyId"])
    companion_name = username_of(order["companionId"])
    elder_name = username_of(elder_user_id(order["elderId"]))
    if not (family_name and companion_name and elder_name):
        print("!! 参与方登录名解析失败：%r / %r / %r" % (family_name, companion_name, elder_name))
        return 2

    family_token = login_ok(family_name)
    companion_token = login_ok(companion_name)
    elder_token = login_ok(elder_name)
    admin_token = login_ok("admin")
    outsider = "fam002" if family_name != "fam002" else "fam001"
    outsider_token = login_ok(outsider)

    path = "/aftercare/order/%d" % order["id"]

    print("-" * 74)
    print("A 鉴权矩阵")
    status, _ = call("GET", path)
    check("A1 未登录读清单 -> 401", status == 401, "实际 %d" % status)

    status, _ = call("GET", path, token=admin_token)
    check("A2 ADMIN 读清单 -> 403（含读，比聊天仲裁更严）", status == 403, "实际 %d" % status)

    status, body = call("GET", path, token=outsider_token)
    check("A3 无关家属读清单 -> 13004",
          status == 200 and body.get("code") == 13004, "实际 %s/%s" % (status, body.get("code")))

    status, _ = call("POST", path, token=elder_token)
    check("A4 ELDER 创建清单 -> 403（只读拦截器兜底）", status == 403, "实际 %d" % status)

    print("-" * 74)
    print("B 订单状态门禁")
    pending = pick_pending_order()
    if pending:
        pending_id, pending_family = pending
        pending_name = username_of(pending_family)
        pending_token = login_ok(pending_name) if pending_name else None
        if pending_token:
            status, body = call("POST", "/aftercare/order/%d" % pending_id, token=pending_token)
            check("B1 PENDING 订单建清单 -> 13002",
                  status == 200 and body.get("code") == 13002,
                  "order=%d 实际 %s/%s" % (pending_id, status, body.get("code")))
            left = mysql_int(
                "SELECT COUNT(*) FROM aftercare_checklist WHERE order_id=%d;" % pending_id)
            check("B2 被门禁拒绝时库里没落行", left == 0, "实际 %d 行" % left)
        else:
            check("B1 PENDING 订单建清单 -> 13002", False, "待接单订单的家属登录名解析失败")
            check("B2 被门禁拒绝时库里没落行", False, "同上")
    else:
        check("B1 PENDING 订单建清单 -> 13002", False, "库里没有待接单订单，未覆盖")
        check("B2 被门禁拒绝时库里没落行", False, "同上")

    print("-" * 74)
    print("C 创建与幂等")
    status, body = call("POST", path, token=family_token)
    first_id = (body.get("data") or {}).get("id")
    check("C1 允许状态建清单 -> 200 且有 id",
          status == 200 and body.get("code") == 200 and bool(first_id),
          "实际 %s/%s" % (status, body.get("code")))

    status, body = call("POST", path, token=family_token)
    second_id = (body.get("data") or {}).get("id")
    check("C2 重复创建返回同一条（幂等）",
          status == 200 and second_id == first_id, "第一次 %r / 第二次 %r" % (first_id, second_id))
    rows = mysql_int("SELECT COUNT(*) FROM aftercare_checklist WHERE order_id=%d;" % order["id"])
    check("C3 库内仍只有一行清单（唯一键生效）", rows == 1, "实际 %d 行" % rows)

    status, body = call("GET", path, token=family_token)
    data = body.get("data") or {}
    check("C4 editable 对可写家属为 true", data.get("editable") is True, "实际 %r" % data.get("editable"))
    check("C5 三类条目初始为空数组（不是 null）",
          data.get("reports") == [] and data.get("advices") == [] and data.get("followups") == [],
          "reports=%r advices=%r followups=%r"
          % (data.get("reports"), data.get("advices"), data.get("followups")))

    print("-" * 74)
    print("D 检查报告条目")
    status, body = call("POST", path + "/report", {
        "itemName": "血常规", "resultText": "已出报告", "referenceRange": "3.5-9.5",
        "examDate": dt.date.today().isoformat()}, family_token)
    report_id = (body.get("data") or {}).get("id")
    check("D1 新增检查报告 -> 200",
          status == 200 and body.get("code") == 200 and bool(report_id),
          "实际 %s/%s" % (status, body.get("code")))

    status, body = call("PUT", "/aftercare/report/%s" % report_id,
                        {"itemName": "血常规（复查）"}, family_token)
    check("D2 编辑报告 -> 字段已变",
          status == 200 and (body.get("data") or {}).get("itemName") == "血常规（复查）",
          "实际 %r" % ((body.get("data") or {}).get("itemName")))

    status, body = call("PUT", "/aftercare/report/99999999",
                        {"itemName": "不存在"}, family_token)
    check("D3 编辑不存在的报告 -> 13003",
          status == 200 and body.get("code") == 13003, "实际 %s/%s" % (status, body.get("code")))

    print("-" * 74)
    print("G 两套词表")
    status, body = call("POST", path + "/advice", {
        "adviceType": "MEDICATION", "medicineName": "示例药名",
        "frequency": "每日两次", "timePoints": "08:00,20:00",
        "content": "按医院交代每日两次，每次 1 片"}, family_token)
    advice_id = (body.get("data") or {}).get("id")
    check("G1 医嘱正文含剂量仍可保存（用户数据不过医疗词表）",
          status == 200 and body.get("code") == 200 and bool(advice_id),
          "实际 %s/%s" % (status, body.get("code")))

    status, body = call("POST", path + "/advice", {
        "adviceType": "OTHER", "content": "有问题加微信问我"}, family_token)
    check("G2 医嘱正文含敏感词 -> 6003",
          status == 200 and body.get("code") == 6003, "实际 %s/%s" % (status, body.get("code")))

    print("-" * 74)
    print("F 附件受控读取")
    body_bytes, headers = multipart("file", "report.png", "image/png", PNG_BYTES)
    status, _h, raw = raw_call("POST", "/aftercare/report/%s/attachment" % report_id,
                               body_bytes, headers, family_token)
    try:
        parsed = json.loads(raw.decode("utf-8"))
    except ValueError:
        parsed = {}
    att = parsed.get("data") or {}
    file_id = att.get("fileId")
    file_url = att.get("url")
    check("F1 专属端点上传 PNG -> 200 且返回 fileId/url",
          status == 200 and bool(file_id) and bool(file_url),
          "实际 %s/%r" % (status, parsed.get("code")))
    if file_id:
        CREATED_FILE_IDS.append(file_id)
    if file_url:
        CREATED_FILE_URLS.append(file_url)

    if file_url:
        direct_status = 0
        req = urllib.request.Request("http://127.0.0.1:8080" + file_url)
        try:
            with urllib.request.urlopen(req, timeout=30) as resp:
                direct_status = resp.status
        except urllib.error.HTTPError as e:
            direct_status = e.code
        except urllib.error.URLError:
            direct_status = 0
        check("F2 /uploads 直连附件 -> 403（受控名单生效）",
              direct_status == 403, "实际 %d" % direct_status)

        status, hdrs, payload = raw_call(
            "GET", "/aftercare/report/%s/attachment/%s" % (report_id, file_id),
            token=family_token)
        check("F3 受控端点读回同一文件 -> 字节一致",
              status == 200 and payload == PNG_BYTES,
              "实际 %s / %d 字节" % (status, len(payload or b"")))
        check("F4 受控响应带 X-Content-Type-Options: nosniff",
              (hdrs.get("X-Content-Type-Options") or "").lower() == "nosniff",
              "实际 %r" % hdrs.get("X-Content-Type-Options"))

        status, _hx, payload_x = raw_call(
            "GET", "/aftercare/report/%s/attachment/%s" % (report_id, file_id),
            token=outsider_token)
        leaked = status == 200 and payload_x == PNG_BYTES
        check("F5 无关家属读附件 -> 拿不到字节", not leaked, "实际 %d" % status)

    if file_id:
        fourth_code = None
        for _ in range(3):
            b, h = multipart("file", "report.png", "image/png", PNG_BYTES)
            _s, _hh, _r = raw_call("POST", "/aftercare/report/%s/attachment" % report_id,
                                   b, h, family_token)
            try:
                pj = json.loads(_r.decode("utf-8"))
            except ValueError:
                pj = {}
            fid = (pj.get("data") or {}).get("fileId")
            if fid and pj.get("code") == 200:
                CREATED_FILE_IDS.append(fid)
            furl = (pj.get("data") or {}).get("url")
            if furl:
                CREATED_FILE_URLS.append(furl)
            fourth_code = pj.get("code")
        check("F6 超过 3 个附件 -> 13007",
              fourth_code == 13007, "最后一条实际 %r" % fourth_code)

    print("-" * 74)
    print("E 复诊与终态")
    yesterday = (dt.date.today() - dt.timedelta(days=1)).isoformat()
    status, body = call("POST", path + "/followup", {
        "followupDate": yesterday, "period": "AM"}, family_token)
    check("E1 复诊日期早于今天 -> 13005",
          status == 200 and body.get("code") == 13005, "实际 %s/%s" % (status, body.get("code")))

    tomorrow = (dt.date.today() + dt.timedelta(days=1)).isoformat()
    status, body = call("POST", path + "/followup", {
        "followupDate": tomorrow, "period": "AM", "hospital": "示例医院"}, family_token)
    followup_id = (body.get("data") or {}).get("id")
    check("E2 明天复诊 -> 200",
          status == 200 and body.get("code") == 200 and bool(followup_id),
          "实际 %s/%s" % (status, body.get("code")))

    status, body = call("PUT", "/aftercare/followup/%s/status" % followup_id,
                        {"status": "DONE"}, family_token)
    check("E3 标记 DONE -> status=DONE",
          status == 200 and (body.get("data") or {}).get("status") == "DONE",
          "实际 %r" % ((body.get("data") or {}).get("status")))

    status, body = call("PUT", "/aftercare/followup/%s/status" % followup_id,
                        {"status": "PENDING"}, family_token)
    check("E4 终态改回 PENDING -> 13006",
          status == 200 and body.get("code") == 13006, "实际 %s/%s" % (status, body.get("code")))

    status, body = call("PUT", "/aftercare/followup/%s" % followup_id,
                        {"followupDate": tomorrow, "period": "PM"}, family_token)
    check("E5 终态改内容 -> 13006",
          status == 200 and body.get("code") == 13006, "实际 %s/%s" % (status, body.get("code")))

    status, body = call("DELETE", "/aftercare/followup/%s" % followup_id, None, family_token)
    check("E6 终态条目仍可删除 -> 200", status == 200 and body.get("code") == 200,
          "实际 %s/%s" % (status, body.get("code")))

    print("-" * 74)
    print("H 时间线联动")
    # 清单 create_time 决定事件是否落在时间线默认区间内：这里把它对齐到此刻，
    # 否则刚建的清单可能因区间收窄而根本不出现，断言会误红。
    mysql_value("UPDATE aftercare_checklist SET create_time=NOW(), update_time=NOW() "
                "WHERE order_id=%d;" % order["id"])
    status, body = call("GET", "/elder/health/timeline", token=elder_token)
    items = (body.get("data") or {}).get("items") or []
    after = [i for i in items if i.get("category") == "AFTERCARE"]
    check("H1 老人时间线出现 AFTERCARE 事件",
          status == 200 and len(after) >= 1, "实际 %d 条" % len(after))
    if after:
        detail = after[0].get("detail") or ""
        title = after[0].get("title") or ""
        check("H2 detail 只陈述计数与复诊",
              "检查报告" in detail and "医嘱要点" in detail and "复诊" in detail,
              "实际 %r" % detail)
        forbidden = ["偏高", "异常", "建议", "诊断", "示例药名", "血常规"]
        hit = [w for w in forbidden if w in detail or w in title]
        check("H3 事件文本不含判断词与项目名 / 药名", not hit, "命中 %r" % hit)

    print("-" * 74)
    cleanup()

    passed = sum(1 for _n, ok, _d in results if ok)
    failed = len(results) - passed
    print("通过 %d / 共 %d，失败 %d" % (passed, len(results), failed))
    for name, ok, detail in results:
        if not ok:
            print("  x %s  %s" % (name, detail))
    return 0 if failed == 0 else 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:  # noqa: BLE001  清理必须无条件执行
        print("!! 异常中断：%r" % (exc,))
        cleanup()
        raise

