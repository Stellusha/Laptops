#!/usr/bin/env python3
"""
Следене на цени на лаптопи в Ardes, Technomarket, Technopolis, Ozone и PIC.
Търси: екран 14", RAM 16 GB или повече, SSD 500 GB или повече.
Всички цени се водят в евро (ако магазинът дава само лв. - превръща по курса).

Инсталация:   pip install requests beautifulsoup4
Пускане:      python laptop_tracker.py --test ardes   (проба на един магазин)
              python laptop_tracker.py                (еднократно, всички)
              python laptop_tracker.py --loop 6       (на всеки 6 часа)
              python laptop_tracker.py --history      (най-евтините записани)
              python laptop_tracker.py --email        (проверка + отчет по имейл)
              python laptop_tracker.py --daily-at 08:00

Скриптът НЕ ползва CSS селектори: намира продуктите по линковете им (link_re)
и цената в най-близкия обграждащ блок. Ако магазин спре да работи, най-често
трябва да се поправи само link_re или url в SHOPS.
"""
import argparse
import html
import json
import os
import re
import smtplib
import sqlite3
import ssl
import time
from datetime import datetime, timedelta
from email.message import EmailMessage
from urllib.parse import parse_qsl, urlencode, urljoin, urlparse, urlunparse

import requests
from bs4 import BeautifulSoup


# ----------------------------------------------------------------------------
# НАСТРОЙКИ
# ----------------------------------------------------------------------------

# Какво търсим
SCREEN_MIN, SCREEN_MAX = 14.0, 14.99   # инчове (14.2" на MacBook също влиза)

MIN_RAM_GB = 16
MIN_SSD_GB = 500
MIN_PRICE = 300     # евро; отрязва аксесоари, отстъпки и вноски
MAX_PRICE = 1200    # евро; променете по бюджета си
EUR_RATE = 1.95583  # лв. за 1 евро (фиксиран курс)

FILTER_DESC = (f'екран {int(SCREEN_MIN)}"-{int(SCREEN_MAX)}.9", RAM >= {MIN_RAM_GB} GB, '
               f'SSD >= {MIN_SSD_GB} GB')

# Магазини.
#   url      - страница със списък (може да е с филтри, копирана от браузъра)
#   link_re  - регулярен израз, по който се познават линковете към продукти
#   max_pages- колко страници най-много да обходи
#   deep     - ако в картата няма RAM/SSD/екран, отваря страницата на продукта
SHOPS = {
    "ardes": {
        "url": "https://ardes.bg/laptopi/laptopi",
        "link_re": r"/product/",
        "max_pages": 12,
    },
    "laptopbg": {
            "url": "https://laptop.bg/laptops-all",
            "link_re": r"/product/",
            "max_pages": 12,
        },
    "technomarket": {
        "url": "https://www.technomarket.bg/produkti/laptopi",
        "link_re": r"/laptopi/[^/?#]+-\d{6,}",
        "max_pages": 12,
    },
    "technopolis": {   # вече филтриран по екран 14.0"
        "url": "https://www.technopolis.bg/bg/Kompyutri-i-periferiya/Laptopi/"
               "filtar/razmer-na-ekrana-v-inch,DISPLAYSIZEINCH:14-0--,14.0%20%22/c/P11010101",
        "link_re": r"/p/\d+",
        "max_pages": 6,
    },
    "ozone": {
        "url": "https://www.ozone.bg/laptopi-monitori-i-kompyutri/laptopi/",
        "link_re": r"/product/",
        "max_pages": 12,
    },
    "pic": {
        "url": "https://www.pic.bg/laptopi/c/1",
        "link_re": r"\d{5,}",
        "max_pages": 12,
    },
}

DB_FILE = "laptop_prices.db"
SPEC_CACHE_FILE = os.getenv("SPEC_CACHE") or "spec_cache.json"
HEADERS = {
    "User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                  "(KHTML, like Gecko) Chrome/124.0 Safari/537.36",
    "Accept-Language": "bg,en;q=0.8",
}
DELAY = 1.5  # секунди между заявките


# По желание: известяване в Telegram (задайте променливи на средата)
TG_TOKEN = os.getenv("TG_TOKEN")
TG_CHAT = os.getenv("TG_CHAT")

# Дневен отчет по имейл (задайте променливи на средата).
# За Gmail: SMTP_HOST=smtp.gmail.com, SMTP_PORT=465, SMTP_USER=вашия адрес,
# SMTP_PASS=парола за приложение (не обикновената парола; изисква 2FA).
SMTP_HOST = os.getenv("SMTP_HOST") or "smtp.gmail.com"
SMTP_PORT = int(os.getenv("SMTP_PORT") or 465)   # 465 = SSL, 587 = STARTTLS
SMTP_USER = os.getenv("SMTP_USER")
SMTP_PASS = os.getenv("SMTP_PASS")
MAIL_TO = os.getenv("MAIL_TO") or SMTP_USER
TOP_N = 15   # колко най-евтини лаптопа да влязат в отчета

EVENTS = []  # събития от текущото пускане (нови продукти / спадове)

# ----------------------------------------------------------------------------




# ----------------------------------------------------------------------------
# ЦЕНИ
# ----------------------------------------------------------------------------

NUM = r"(?<![\d.,])((?:\d{1,3}(?:[\s\u00a0.,]\d{3})+|\d+)(?:[.,]\d{1,2})?)"
PRICE_RE = re.compile(NUM + r"\s*(€|EUR\b|евро|лв\.?|лева|BGN\b)", re.I)
# суми, които НЕ са цена на продукта: вноски, разлики, отстъпки
NOT_PRICE_RE = re.compile(
    r"(?:разлика|от|или за|вноск\w*|месечно|[-−–])\s*:?\s*"
    r"\d[\d\u00a0.,]*\s*(?:€|EUR|евро|лв\.?|лева|BGN)", re.I)


def to_float(s):
    """'1 299,99' / '1.299,00' / '1,299.50' -> float."""
    s = s.replace("\u00a0", "").replace(" ", "").strip(".,")
    if not s:
        return None
    if "," in s and "." in s:
        if s.rfind(",") > s.rfind("."):
            s = s.replace(".", "").replace(",", ".")
        else:
            s = s.replace(",", "")
    elif "," in s:
        head, _, tail = s.rpartition(",")
        s = head.replace(",", "") + "." + tail if len(tail) <= 2 else s.replace(",", "")
    elif s.count(".") > 1 or (s.count(".") == 1 and len(s.rsplit(".", 1)[1]) == 3):
        s = s.replace(".", "")
    try:
        return float(s)
    except ValueError:
        return None


def fix_text(text):
    """Слепва надписани стотинки: '899 .00 €' -> '899.00 €'."""
    return re.sub(r"(\d)\s+([.,]\d{2})(?!\d)", r"\1\2", text)


def eur_prices(text):
    out = []
    for m in PRICE_RE.finditer(NOT_PRICE_RE.sub(" ", fix_text(text))):
        v = to_float(m.group(1))
        if v is None:
            continue
        if not m.group(2).lower().startswith(("€", "eur", "евро")):
            v /= EUR_RATE            # цена в лева -> евро
        out.append(round(v, 2))
    return out


def parse_price(text):
    """Текуща цена в евро: най-ниската сума >= MIN_PRICE (старата цена е по-висока)."""
    cands = [p for p in eur_prices(text) if p >= MIN_PRICE]
    return min(cands) if cands else None


# ----------------------------------------------------------------------------
# ХАРАКТЕРИСТИКИ (екран / RAM / SSD) -> True / False / None (= не се споменава)
# ----------------------------------------------------------------------------

SIZE_RE = re.compile(
    r"(?<![\d.,])(\d{2}(?:[.,]\d)?)\s*(?:\"|''|'|″|”|“|inch\b|инча|инч\b)", re.I)
SIZE_LABEL_RE = re.compile(
    r"(?:размер на екрана|display size|screen size|екран)[^0-9]{0,25}(\d{2}(?:[.,]\d)?)", re.I)
GB_RE = re.compile(r"(?<![\d.,])(\d{1,4})\s?(?:GB|ГБ|GiB)\b", re.I)
TB_RE = re.compile(r"(?<![\d.,])(\d(?:[.,]\d)?)\s?(?:TB|ТБ)\b", re.I)
RAM_VALUES = {4, 6, 8, 12, 16, 18, 20, 24, 32, 36, 40, 48, 64, 96}
SSD_ATTR_RE = re.compile(r"ssd\s*\(gb\)\W{0,5}(\d{3,5})", re.I)   # Ozone: "SSD (GB): 512"


def screen_state(t):
    vals = [float(x.replace(",", ".")) for x in SIZE_RE.findall(t)]
    vals += [float(x.replace(",", ".")) for x in SIZE_LABEL_RE.findall(t)]
    vals = [v for v in vals if 10 <= v <= 20]
    if not vals:
        return None
    return any(SCREEN_MIN <= v <= SCREEN_MAX for v in vals)


def ram_state(t):
    vals = [int(x) for x in GB_RE.findall(t) if int(x) in RAM_VALUES]
    if not vals:
        return None
    return any(v >= MIN_RAM_GB for v in vals)


def _storage_values(seg):
    vals = [int(x) for x in GB_RE.findall(seg) if int(x) not in RAM_VALUES and int(x) >= 100]
    vals += [int(float(x.replace(",", ".")) * 1000) for x in TB_RE.findall(seg)]
    vals += [int(x) for x in SSD_ATTR_RE.findall(seg)]
    return vals


def ssd_state(t):
    if "ssd" in t.lower():
        found = False
        for m in re.finditer("ssd", t, re.I):
            vals = _storage_values(t[max(0, m.start() - 24): m.end() + 24])
            if vals:
                found = True
                if any(v >= MIN_SSD_GB for v in vals):
                    return True
        if found:
            return False
    vals = _storage_values(t)       # няма дума SSD (напр. "16GB/512GB")
    if not vals:
        return None
    return any(v >= MIN_SSD_GB for v in vals)


def states(t):
    return [screen_state(t), ram_state(t), ssd_state(t)]


# ----------------------------------------------------------------------------
# ИЗТЕГЛЯНЕ
# ----------------------------------------------------------------------------

def fetch(url):
    try:
        r = requests.get(url, headers=HEADERS, timeout=25)
    except requests.RequestException as e:
        print(f"   грешка при {url}: {e}")
        return None
    time.sleep(DELAY)
    if r.status_code != 200:
        print(f"   {url} -> HTTP {r.status_code}"
              + (" (вероятно блокиран достъп)" if r.status_code in (403, 429) else ""))
        return None
    soup = BeautifulSoup(r.text, "html.parser")
    return soup


def clean_url(base, href):
    return urljoin(base, href).split("#")[0].split("?")[0]


def extract_cards(soup, base, link_re):
    """Намира продуктовите карти: най-малкият блок около линк към продукт,
    който съдържа цена и не обхваща други продукти."""
    work = BeautifulSoup(str(soup), "html.parser")
    for t in work(["script", "style", "noscript", "template"]):
        t.decompose()
    cards = {}
    for a in work.find_all("a", href=True):
        if not link_re.search(a["href"]):
            continue
        url = clean_url(base, a["href"])
        if url in cards:
            continue
        node, ok = a, False
        while node.parent is not None and node.parent.name not in ("body", "html", "[document]"):
            node = node.parent
            hrefs = {clean_url(base, x["href"]) for x in node.find_all("a", href=True)
                     if link_re.search(x["href"])}
            if len(hrefs) > 1:
                break                       # стигнахме до списъка с много продукти
            if PRICE_RE.search(fix_text(node.get_text(" ", strip=True))):
                ok = True
                break
        if not ok:
            continue
        text = " ".join(node.get_text(" ", strip=True).split())
        names = [" ".join(x.get_text(" ", strip=True).split())
                 for x in node.find_all("a", href=True) if clean_url(base, x["href"]) == url]
        names += [x.get("title", "") for x in node.find_all("a", href=True)
                  if clean_url(base, x["href"]) == url]
        names += [x.get("alt", "") for x in node.find_all("img")]
        names += [h.get_text(" ", strip=True) for h in node.find_all(["h2", "h3", "h4"])]
        name = max((n for n in names if n), key=len, default="") or url.rsplit("/", 1)[-1]
        cards[url] = {"url": url, "name": name[:200], "text": text}
    return list(cards.values())


def find_next(soup, base, page_no):
    cur = base.split("#")[0]
    tag = soup.find(["link", "a"], rel="next", href=True)
    if tag:
        return urljoin(base, tag["href"])
    for a in soup.find_all("a", href=True):
        href = a["href"]
        if href.startswith(("#", "javascript")):
            continue
        text = a.get_text(strip=True).lower()
        label = (a.get("aria-label") or a.get("title") or "").lower()
        cls = " ".join(a.get("class") or []).lower()
        if "disabled" in cls:
            continue
        if text in {"»", "›", ">", ">>", "→", "следваща", "напред", "next"} or \
                any(k in label for k in ("next", "следва", "напред")):
            u = urljoin(base, href)
            if u != cur:
                return u
        if text == str(page_no + 1):
            for p in a.parents:
                meta = (" ".join(p.get("class") or []) + " " + (p.get("id") or "")).lower()
                if "pag" in meta:
                    return urljoin(base, href)
    return None


def with_param(url, key, value):
    p = urlparse(url)
    q = dict(parse_qsl(p.query, keep_blank_values=True))
    q[key] = str(value)
    return urlunparse(p._replace(query=urlencode(q)))


# --- допълнително четене от страницата на продукта --------------------------

_cache = None


def _load_cache():
    global _cache
    if _cache is None:
        try:
            with open(SPEC_CACHE_FILE, encoding="utf-8") as f:
                _cache = json.load(f)
        except (OSError, ValueError):
            _cache = {}
    return _cache


def save_cache():
    if _cache is not None:
        try:
            with open(SPEC_CACHE_FILE, "w", encoding="utf-8") as f:
                json.dump(_cache, f, ensure_ascii=False)
        except OSError:
            pass


def detail_text(url):
    soup = fetch(url)
    if soup is None:
        return ""
    parts, have_desc = [], False
    for s in soup.find_all("script", type="application/ld+json"):
        try:
            data = json.loads(s.string or "")
        except ValueError:
            continue
        stack = [data]
        while stack:
            d = stack.pop()
            if isinstance(d, list):
                stack.extend(d)
            elif isinstance(d, dict):
                if "@graph" in d:
                    stack.append(d["@graph"])
                if str(d.get("@type", "")).lower() == "product":
                    parts += [str(d.get("name", "")), str(d.get("description", ""))]
                    have_desc = have_desc or bool(d.get("description"))
    m = soup.find("meta", attrs={"name": "description"})
    if m and m.get("content"):
        parts.append(m["content"])
    h1 = soup.find("h1")
    if h1:
        parts.append(h1.get_text(" ", strip=True))
    text = " ".join(parts)
    if not have_desc:     # няма структурирани данни - взимаме началото на страницата
        for t in soup(["script", "style", "noscript"]):
            t.decompose()
        text = soup.get_text(" ", strip=True)[:3000]
    return text


def deep_states(url, card_states):
    cache = _load_cache()
    if url not in cache:
        text = detail_text(url)
        if not text:                  # неуспешно зареждане - не го запомняме
            return card_states
        cache[url] = states(text)
    return [a if a is not None else b for a, b in zip(card_states, cache[url])]


def scrape_shop(shop, cfg, verbose=True):
    """Връща списък от (магазин, url, име, цена_в_евро) за подходящите лаптопи."""
    link_re = re.compile(cfg["link_re"])
    start = cfg["url"]
    seen, results = set(), []
    stats = {"cards": 0, "no_price": 0, "price_out": 0, "spec_no": 0, "unknown": 0}
    visited = {start}
    soup = fetch(start)
    cards = extract_cards(soup, start, link_re) if soup else []
    url, page = start, 1
    if not cards:
        print(f"[{shop}] няма продукти на първата страница - проверете url / link_re "
              f"или магазинът блокира заявките.")
    while cards and page <= cfg.get("max_pages", 10):
        new = [c for c in cards if c["url"] not in seen]
        if verbose:
            print(f"[{shop}] стр. {page}: {len(cards)} продукта, {len(new)} нови")
        for c in new:
            seen.add(c["url"])
            stats["cards"] += 1
            price = parse_price(c["text"])
            if price is None:
                stats["no_price"] += 1
                continue
            if price > MAX_PRICE:
                stats["price_out"] += 1
                continue
            st = states(c["text"])
            if False not in st and None in st and cfg.get("deep", True):
                st = deep_states(c["url"], st)
            if all(s is True for s in st):
                results.append((shop, c["url"], c["name"], price))
            elif False in st:
                stats["spec_no"] += 1
            else:
                stats["unknown"] += 1
        # следваща страница: истински линк, иначе опит с ?page=N
        cands = []
        nxt = find_next(soup, url, page)
        if nxt:
            cands.append(nxt)
        cands += [with_param(start, "page", page + 1), with_param(start, "page", page)]
        soup, cards = None, []
        for cu in cands:
            if cu in visited:
                continue
            visited.add(cu)
            s = fetch(cu)
            if s is None:
                continue
            cs = extract_cards(s, cu, link_re)
            if any(c["url"] not in seen for c in cs):
                soup, cards, url = s, cs, cu
                break
        page += 1
    save_cache()
    if verbose:
        print(f"[{shop}] прегледани: {stats['cards']} | подходящи: {len(results)} | "
              f"без цена: {stats['no_price']} | над бюджета: {stats['price_out']} | "
              f"не отговарят: {stats['spec_no']} | неясни: {stats['unknown']}")
    return results
def init_db():
    con = sqlite3.connect(DB_FILE)
    con.execute("""CREATE TABLE IF NOT EXISTS prices(
        id INTEGER PRIMARY KEY, shop TEXT, url TEXT, name TEXT,
        price REAL, ts TEXT)""")
    con.execute("CREATE INDEX IF NOT EXISTS ix_url ON prices(url)")
    con.execute("CREATE TABLE IF NOT EXISTS seen(url TEXT PRIMARY KEY, last_seen TEXT)")
    return con


def notify(msg, kind="info"):
    print(msg)
    EVENTS.append((kind, msg))
    if TG_TOKEN and TG_CHAT:
        try:
            requests.post(f"https://api.telegram.org/bot{TG_TOKEN}/sendMessage",
                          data={"chat_id": TG_CHAT, "text": msg}, timeout=15)
        except requests.RequestException:
            pass


def run_once():
    con = init_db()
    now = datetime.now().isoformat(timespec="seconds")
    for shop, cfg in SHOPS.items():
        found = scrape_shop(shop, cfg)
        print(f"[{shop}] намерени отговарящи лаптопи: {len(found)}")
        for shop_, url, name, price in found:
            con.execute("INSERT OR REPLACE INTO seen(url,last_seen) VALUES(?,?)",
                        (url, now))
            row = con.execute(
                "SELECT price FROM prices WHERE url=? ORDER BY ts DESC LIMIT 1",
                (url,)).fetchone()
            low = con.execute("SELECT MIN(price) FROM prices WHERE url=?",
                              (url,)).fetchone()[0]
            if row is None:
                notify(f"🆕 {name}\n{price:.2f} ({shop_})\n{url}", "new")
            elif price < row[0]:
                extra = " (най-ниска досега!)" if low is None or price < low else ""
                notify(f"📉 {name}\n{row[0]:.2f} → {price:.2f}{extra} ({shop_})\n{url}", "drop")
            if row is None or row[0] != price:
                con.execute("INSERT INTO prices(shop,url,name,price,ts) VALUES(?,?,?,?,?)",
                            (shop_, url, name, price, now))
        con.commit()
    con.close()
    return now


def build_report(run_ts):
    """Връща (текст, html) с отчета за последното пускане."""
    con = init_db()
    top = con.execute("""
        SELECT p.name, p.shop, p.price, p.url,
               (SELECT MIN(price) FROM prices WHERE url=p.url)
        FROM prices p JOIN seen s ON s.url = p.url
        WHERE s.last_seen = ?
          AND p.ts = (SELECT MAX(ts) FROM prices WHERE url = p.url)
        ORDER BY p.price LIMIT ?""", (run_ts, TOP_N)).fetchall()
    total = con.execute("SELECT COUNT(*) FROM seen WHERE last_seen=?",
                        (run_ts,)).fetchone()[0]
    con.close()
    return format_report(top, total)


def format_report(top, total):
    """top: списък от (име, магазин, цена, линк, мин. цена)."""
    drops = [m for k, m in EVENTS if k == "drop"]
    news = [m for k, m in EVENTS if k == "new"]
    day = datetime.now().strftime("%d.%m.%Y")

    t = [f"Отчет за лаптопи - {day}",
         f"Отговарят на филтрите: {total} | спадове: {len(drops)} | нови: {len(news)}",
         f"Филтри: {FILTER_DESC} | до {MAX_PRICE} EUR", ""]
    h = [f"<h2>Отчет за лаптопи - {day}</h2>",
         f"<p>Отговарят на филтрите: <b>{total}</b> &middot; спадове: <b>{len(drops)}</b>"
         f" &middot; нови: <b>{len(news)}</b><br>"
         f"<small>Филтри: {html.escape(FILTER_DESC)} &middot; до {MAX_PRICE} EUR</small></p>"]

    def section(title, msgs):
        if not msgs:
            return
        t.extend([title, "-" * len(title)] + msgs + [""])
        h.append(f"<h3>{title}</h3><ul>")
        for m in msgs:
            lines = m.split("\n")
            link = lines[-1]
            body = "<br>".join(html.escape(x) for x in lines[:-1])
            h.append(f'<li>{body}<br><a href="{html.escape(link)}">линк</a></li>')
        h.append("</ul>")

    section("📉 Спадове на цени", drops)
    section("🆕 Нови предложения", news)

    t.extend([f"Топ {len(top)} най-евтини в момента", "-" * 30])
    h.append(f"<h3>Топ {len(top)} най-евтини в момента</h3>"
             "<table border='1' cellpadding='6' cellspacing='0' "
             "style='border-collapse:collapse'>"
             "<tr><th>Цена</th><th>Мин. досега</th><th>Магазин</th><th>Модел</th></tr>")
    for name, shop, price, url, mn in top:
        t.append(f"{price:8.2f} (мин {mn:.2f}) [{shop}] {name}\n    {url}")
        h.append(f"<tr><td><b>{price:.2f}</b></td><td>{mn:.2f}</td><td>{shop}</td>"
                 f'<td><a href="{html.escape(url)}">{html.escape(name)}</a></td></tr>')
    h.append("</table>")
    return "\n".join(t), "".join(h)


def send_email(subject, text, html_body):
    if not (SMTP_USER and SMTP_PASS and MAIL_TO):
        print("Липсват SMTP_USER / SMTP_PASS / MAIL_TO - имейлът не е изпратен.")
        return False
    msg = EmailMessage()
    msg["Subject"], msg["From"], msg["To"] = subject, SMTP_USER, MAIL_TO
    msg.set_content(text)
    msg.add_alternative(html_body, subtype="html")
    try:
        if SMTP_PORT == 465:
            with smtplib.SMTP_SSL(SMTP_HOST, SMTP_PORT,
                                  context=ssl.create_default_context()) as srv:
                srv.login(SMTP_USER, SMTP_PASS)
                srv.send_message(msg)
        else:
            with smtplib.SMTP(SMTP_HOST, SMTP_PORT) as srv:
                srv.starttls(context=ssl.create_default_context())
                srv.login(SMTP_USER, SMTP_PASS)
                srv.send_message(msg)
    except (smtplib.SMTPException, OSError) as e:
        print(f"Грешка при изпращане на имейл: {e}")
        return False
    print(f"Отчетът е изпратен до {MAIL_TO}")
    return True


def run_and_email():
    EVENTS.clear()
    ts = run_once()
    text, html_body = build_report(ts)
    n = sum(1 for k, _ in EVENTS if k == "drop")
    subject = f"Лаптопи: {n} спада на цени" if n else "Лаптопи: дневен отчет"
    send_email(subject, text, html_body)


def show_history(limit=20):
    con = init_db()
    q = """SELECT name, shop, MIN(price), MAX(price),
                  (SELECT price FROM prices p2 WHERE p2.url=p.url
                   ORDER BY ts DESC LIMIT 1), url
           FROM prices p GROUP BY url ORDER BY 5 LIMIT ?"""
    print(f"{'Сега':>9} {'Мин':>9} {'Макс':>9}  Магазин   Име")
    for name, shop, mn, mx, cur, url in con.execute(q, (limit,)):
        print(f"{cur:9.2f} {mn:9.2f} {mx:9.2f}  {shop:<9} {name[:70]}")
    con.close()


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--loop", type=float, metavar="ЧАСОВЕ",
                    help="повтаря проверката на всеки N часа")
    ap.add_argument("--email", action="store_true",
                    help="проверява и изпраща отчет по имейл (за cron)")
    ap.add_argument("--daily-at", metavar="HH:MM",
                    help="работи постоянно и праща отчет всеки ден в този час")
    ap.add_argument("--test", metavar="МАГАЗИН",
                    help="проба на един магазин (ardes, technomarket, technopolis, "
                         "ozone, pic) - показва намерените лаптопи, без запис")
    ap.add_argument("--history", action="store_true",
                    help="показва най-евтините записани лаптопи")
    args = ap.parse_args()

    if args.test:
        if args.test not in SHOPS:
            raise SystemExit(f"Непознат магазин. Налични: {', '.join(SHOPS)}")
        res = scrape_shop(args.test, SHOPS[args.test])
        for shop, url, name, price in sorted(res, key=lambda r: r[3]):
            print(f"{price:8.2f} EUR  {name[:90]}\n           {url}")
        print(f"\nОбщо подходящи: {len(res)}")
    elif args.history:
        show_history()
    elif args.email:
        run_and_email()
    elif args.daily_at:
        hh, mm = map(int, args.daily_at.split(":"))
        while True:
            nxt = datetime.now().replace(hour=hh, minute=mm, second=0, microsecond=0)
            if nxt <= datetime.now():
                nxt += timedelta(days=1)
            print(f"Следващ отчет: {nxt:%d.%m.%Y %H:%M}")
            time.sleep((nxt - datetime.now()).total_seconds())
            run_and_email()
    elif args.loop:
        while True:
            run_once()
            time.sleep(args.loop * 3600)
    else:
        run_once()