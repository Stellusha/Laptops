#!/usr/bin/env python3
"""
Еднократен импорт на историята от старата SQLite база (laptop_prices.db) в PostgreSQL.

Употреба:
    python3 scripts/import_sqlite.py laptop_prices.db > import.sql
    psql -h localhost -U laptops -d laptops -f import.sql
    # или в Docker:
    docker compose exec -T db psql -U laptops -d laptops < import.sql

Старата база пази ред само когато цената се е променила; тук всеки ред става дневна снимка
за деня на записа. Скриптът може да се пуска повторно - дублиращи се редове се пропускат.
"""
import sqlite3
import sys


def q(value: str) -> str:
    return "'" + value.replace("'", "''") + "'"


def main(path: str) -> None:
    con = sqlite3.connect(path)
    rows = con.execute("SELECT shop, url, name, price, ts FROM prices ORDER BY ts").fetchall()
    print("BEGIN;")
    for shop, url, name, price, ts in rows:
        day = ts[:10]
        print(f"INSERT INTO shops (code, name) VALUES ({q(shop)}, {q(shop)}) ON CONFLICT (code) DO NOTHING;")
        print("INSERT INTO laptops (shop_id, url, name, first_seen, last_seen) "
              f"VALUES ((SELECT id FROM shops WHERE code = {q(shop)}), {q(url)}, {q(name)}, '{day}', '{day}') "
              "ON CONFLICT (url) DO UPDATE SET "
              "last_seen = GREATEST(laptops.last_seen, EXCLUDED.last_seen), "
              "first_seen = LEAST(laptops.first_seen, EXCLUDED.first_seen);")
        print("INSERT INTO price_history (laptop_id, snapshot_date, price) "
              f"SELECT id, '{day}', {float(price):.2f} FROM laptops WHERE url = {q(url)} "
              "ON CONFLICT (laptop_id, snapshot_date) DO NOTHING;")
    print("COMMIT;")
    print(f"-- импортирани редове: {len(rows)}", file=sys.stderr)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
