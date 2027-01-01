#!/usr/bin/env python3
"""Bugami/AB_myTV: assets/shared/sharh.json, short sayings of the Prophet with their explanation («الشرح»), word for word
from HadeethEnc.com (موسوعة الأحاديث النبوية), which allows storing its content offline with credit to it.
Kept: graded «صحيح», attributed to al-Bukhari and Muslim («متفق عليه», «رواه البخاري», «رواه مسلم»), the saying short
enough for a TV (MAX_TEXT). Nothing is typed by hand.

  python3 .github/tools/fetch_sharh.py OUT.json      (runs in CI: .github/workflows/sharh.yml)
"""
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

API = "https://hadeethenc.com/api/v1"
MAX_TEXT = 240
BOOKS = ("متفق عليه", "رواه البخاري", "رواه مسلم")


def get(path, **q):
    url = f"{API}{path}?{urllib.parse.urlencode(q)}"
    for i in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "AB_myTV/1.0 (+https://github.com/Bugami/AB_myTV)"})
            with urllib.request.urlopen(req, timeout=60) as r:
                body = r.read().decode("utf-8")
                return json.loads(body) if body.strip() else None
        except urllib.error.HTTPError as e:
            if e.code in (404, 204):
                return None
            time.sleep(3 * (i + 1))
        except Exception:
            time.sleep(3 * (i + 1))
    raise SystemExit(f"!! {url} failed four times")


def main():
    out = sys.argv[1]
    cats = get("/categories/list/", language="ar") or []
    ids = set()
    for c in cats:
        page = 1
        while True:
            r = get("/hadeeths/list/", language="ar", category_id=c["id"], page=page, per_page=100)
            if not r or not r.get("data"):
                break
            ids.update(int(h["id"]) for h in r["data"])
            if int(r["meta"]["current_page"]) >= int(r["meta"]["last_page"]):
                break
            page += 1
            time.sleep(.2)
    print(f"{len(cats)} categories, {len(ids)} hadeeths")
    keep, seen = [], 0
    for hid in sorted(ids):
        h = get("/hadeeths/one/", id=hid, language="ar")
        time.sleep(.1)
        if not h:
            continue
        seen += 1
        text, expl = " ".join(str(h.get("hadeeth", "")).split()), " ".join(str(h.get("explanation", "")).split())
        attr, grade = str(h.get("attribution", "")).strip(), str(h.get("grade", "")).strip()
        if not text or not expl or len(text) > MAX_TEXT or "صحيح" not in grade or not any(attr.startswith(b) for b in BOOKS):
            continue
        keep.append({"id": int(hid), "text": text, "attribution": attr, "grade": grade, "explanation": expl})
    with open(out, "w", encoding="utf-8") as f:
        json.dump(keep, f, ensure_ascii=False, indent=0)
        f.write("\n")
    print(f"read {seen}, kept {len(keep)} -> {out}")


if __name__ == "__main__":
    main()
