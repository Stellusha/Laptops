#!/usr/bin/env python3
"""
Облачна версия: пази историята в Google Таблица и праща дневен отчет по имейл.
Ползва настройките (FILTERS, SHOPS, MAX_PRICE...) от laptop_tracker.py.

Нужни променливи на средата (в GitHub: Settings -> Secrets):
  SHEET_ID      - ID на таблицата (частта между /d/ и /edit в линка)
  GOOGLE_CREDS  - цялото съдържание на JSON ключа на service account
  SMTP_USER, SMTP_PASS, MAIL_TO  - за имейла (виж laptop_tracker.py)
"""
import json
import os
from datetime import datetime
from zoneinfo import ZoneInfo

import gspread

import laptop_tracker as lt

HIST_HEAD = ["Дата", "Магазин", "Линк", "Име", "Цена"]
CUR_HEAD = ["Цена", "Мин. досега", "Макс. досега", "Магазин", "Име", "Линк", "Видян на"]


def get_ws(sh, title, head):
    try:
        return sh.worksheet(title)
    except gspread.WorksheetNotFound:
        ws = sh.add_worksheet(title=title, rows=1000, cols=len(head))
        ws.append_row(head, value_input_option="RAW")
        return ws


def load_history(ws):
    """Връща последна / минимална / максимална цена по линк."""
    last, lo, hi = {}, {}, {}
    rows = ws.get_all_values(value_render_option="UNFORMATTED_VALUE")[1:]
    for r in rows:                      # редовете са в хронологичен ред
        if len(r) < 5 or r[4] == "":
            continue
        try:
            url, price = r[2], float(r[4])
        except (TypeError, ValueError):
            continue
        last[url] = price
        lo[url] = min(lo.get(url, price), price)
        hi[url] = max(hi.get(url, price), price)
    return last, lo, hi


def main():
    sheet_id = os.environ["SHEET_ID"]
    gc = gspread.service_account_from_dict(json.loads(os.environ["GOOGLE_CREDS"]))
    sh = gc.open_by_key(sheet_id)
    hist = get_ws(sh, "История", HIST_HEAD)
    cur = get_ws(sh, "Текущи", CUR_HEAD)
    sheet_link = f"https://docs.google.com/spreadsheets/d/{sheet_id}"

    last, lo, hi = load_history(hist)
    now = datetime.now(ZoneInfo("Europe/Sofia")).strftime("%Y-%m-%d %H:%M")

    lt.EVENTS.clear()
    found = {}
    for shop, cfg in lt.SHOPS.items():
        for shop_, url, name, price in lt.scrape_shop(shop, cfg):
            found[url] = (shop_, name, price)

    if not found:
        msg = ("Днес не бяха намерени лаптопи. Възможни причини: магазинът "
               "блокира заявката или е сменен HTML-ът (проверете селекторите).\n"
               + sheet_link)
        lt.send_email("Лаптопи: няма резултати", msg, "<p>" + msg.replace("\n", "<br>") + "</p>")
        return

    new_rows, table = [], []
    for url, (shop, name, price) in found.items():
        prev = last.get(url)
        if prev is None:
            lt.notify(f"🆕 {name}\n{price:.2f} ({shop})\n{url}", "new")
        elif price < prev:
            extra = " (най-ниска досега!)" if price < lo.get(url, prev) else ""
            lt.notify(f"📉 {name}\n{prev:.2f} → {price:.2f}{extra} ({shop})\n{url}", "drop")
        if prev is None or prev != price:
            new_rows.append([now, shop, url, name, price])
        mn = min(lo.get(url, price), price)
        mx = max(hi.get(url, price), price)
        table.append([price, mn, mx, shop, name, url, now])

    if new_rows:
        hist.append_rows(new_rows, value_input_option="RAW")

    table.sort(key=lambda r: r[0])
    cur.clear()
    cur.append_rows([CUR_HEAD] + table, value_input_option="RAW")

    top = [(name, shop, price, url, mn)
           for price, mn, mx, shop, name, url, _ in table[:lt.TOP_N]]
    text, html_body = lt.format_report(top, len(table))
    text += f"\n\nТаблица: {sheet_link}"
    html_body += f'<p><a href="{sheet_link}">Отвори Google таблицата</a></p>'

    drops = sum(1 for k, _ in lt.EVENTS if k == "drop")
    subject = f"Лаптопи: {drops} спада на цени" if drops else "Лаптопи: дневен отчет"
    lt.send_email(subject, text, html_body)


if __name__ == "__main__":
    main()