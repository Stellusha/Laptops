# База данни (PostgreSQL 16)

Схемата е в [`src/main/resources/db/schema.sql`](../src/main/resources/db/schema.sql). Скриптът е
**идемпотентен** (`CREATE … IF NOT EXISTS`, `CREATE OR REPLACE`, `ON CONFLICT DO NOTHING`) и се изпълнява
автоматично при всяко стартиране на приложението (`init-db`, `serve`, `run` …).

## 1. ER диаграма

```mermaid
erDiagram
    SHOPS ||--o{ LAPTOPS : "продава"
    LAPTOPS ||--o{ PRICE_HISTORY : "има дневни цени"
    LAPTOPS ||--o{ PRICE_EVENTS : "поражда събития"

    SHOPS {
        smallint id PK
        varchar code UK "ardes, ozone, ..."
        varchar name
    }
    LAPTOPS {
        bigint id PK
        smallint shop_id FK
        text url UK "адрес на продукта"
        text name
        date first_seen
        date last_seen
    }
    PRICE_HISTORY {
        bigint laptop_id PK, FK
        date snapshot_date PK "една цена на ден"
        numeric price "евро, > 0"
        timestamptz recorded_at
    }
    PRICE_EVENTS {
        bigint id PK
        bigint laptop_id FK
        varchar event_type "NEW, DROP, RISE"
        numeric old_price
        numeric new_price
        boolean lowest_ever
        date event_date
        timestamptz created_at
    }
```

## 2. Таблици и проектантски решения

| Таблица | Назначение | Ключови решения |
|---|---|---|
| `shops` | Магазини | `code` е уникален; зарежда се със стартовите 6 магазина. |
| `laptops` | Един ред за всеки продуктов адрес | `url` е `UNIQUE` → естествен ключ за `UPSERT`; `shop_id` е външен ключ (нормализация – името на магазина не се повтаря). |
| `price_history` | **Дневни снимки на цената** | Съставен първичен ключ `(laptop_id, snapshot_date)` гарантира **точно една цена на ден**; `CHECK (price > 0)`; `ON DELETE CASCADE`. |
| `price_events` | Нов лаптоп / спад / повишение | `CHECK` върху `event_type`; `UNIQUE (laptop_id, event_date, event_type)` пази от дублиране при повторно пускане в същия ден. |

**Защо дневна снимка, а не „запис само при промяна“** (както в старата SQLite версия)?
Със снимка за всеки ден сравнението „преди 7 дни“ е директно и точно, графиката няма „дупки“, а
минимумът / максимумът / средната стойност за периода се смятат правилно (иначе дълго стоящата цена би
тежала като един ред).

**Индекси:** `ix_laptops_shop`, `ix_price_history_date` (търсене по период), `ix_price_events_created`
(последни събития). Първичният ключ на `price_history` покрива търсенията по лаптоп.

**Парите** са `NUMERIC(10,2)` (точна аритметика, не `float`); в Java – `BigDecimal`.

## 3. Седмичното сравнение – `fn_price_comparison`

Сърцето на заданието „цените да се сравняват за една седмица“ е SQL функцията
`fn_price_comparison(p_days, p_as_of)`.

Правила (за всеки лаптоп, който **още е в продажба** – виждан днес или вчера):

| Поле | Как се определя |
|---|---|
| **текуща цена** | Последната снимка към датата `p_as_of`. |
| **базова цена** | Последната снимка **към или преди** `p_as_of − p_days`. Ако лаптопът е проследяван по-кратко (няма такава снимка), се взема **най-ранната налична**. |
| **min / max / avg** | За снимките в прозореца `[p_as_of − p_days ; p_as_of]`. |
| **промяна** | `текуща − базова` в евро и `% = промяна / базова × 100`. |
| **тенденция** | `NEW` (има само една снимка), `DOWN`, `UP`, `SAME`. |

Реализация (съкратено; пълният текст е в `schema.sql`) – три CTE и техника `DISTINCT ON`:

```sql
WITH latest AS (          -- последна снимка на лаптоп
    SELECT DISTINCT ON (laptop_id) laptop_id AS lid, snapshot_date AS on_date, price
    FROM price_history WHERE snapshot_date <= p_as_of
    ORDER BY laptop_id, snapshot_date DESC),
baseline AS (             -- цената отпреди p_days дни (или най-ранната налична)
    SELECT DISTINCT ON (laptop_id) laptop_id AS lid, snapshot_date AS on_date, price
    FROM price_history WHERE snapshot_date <= p_as_of
    ORDER BY laptop_id,
             (snapshot_date <= p_as_of - p_days) DESC,                 -- 1) към/преди T-N
             CASE WHEN snapshot_date <= p_as_of - p_days
                  THEN snapshot_date END DESC,                          -- 2) най-близката до T-N
             snapshot_date ASC),                                        -- 3) иначе най-ранната
period AS (               -- агрегати за прозореца
    SELECT laptop_id AS lid, MIN(price), MAX(price), ROUND(AVG(price), 2), COUNT(*)
    FROM price_history WHERE snapshot_date BETWEEN p_as_of - p_days AND p_as_of
    GROUP BY laptop_id)
SELECT … FROM latest JOIN baseline USING … JOIN period USING … JOIN laptops … JOIN shops …
```

Параметризирането (`p_days`, `p_as_of`) позволява същата функция да обслужва 3-, 7-, 14- или 30-дневно
сравнение, както и тестове с фиксирана дата.

### Изгледи

| Изглед | Описание |
|---|---|
| `v_weekly_price_comparison` | `fn_price_comparison(7, CURRENT_DATE)` – готовото седмично сравнение. |
| `v_shop_weekly_summary` | По магазин: брой лаптопи, средна цена, средна промяна в %, брой спадове и повишения (`COUNT(*) FILTER (WHERE …)`). |

## 4. Примерни заявки

Всички примери са изпълнени върху демо данните (`seed-demo`).

```sql
-- Най-големите спадове за седмицата
SELECT shop_code, laptop_name, base_price, current_price, change_pct
FROM v_weekly_price_comparison
WHERE trend = 'DOWN'
ORDER BY change_pct
LIMIT 10;

-- Най-евтиният лаптоп във всеки магазин (DISTINCT ON)
SELECT DISTINCT ON (shop_code) shop_code, current_price, laptop_name
FROM v_weekly_price_comparison
ORDER BY shop_code, current_price;

-- Дневна промяна на цената на един лаптоп (прозоречна функция LAG)
SELECT snapshot_date, price,
       price - LAG(price) OVER (ORDER BY snapshot_date) AS diff
FROM price_history
WHERE laptop_id = 1
ORDER BY snapshot_date;

-- Обобщение по магазини
SELECT * FROM v_shop_weekly_summary ORDER BY shop_code;

-- Сравнение за 3 дни вместо 7
SELECT laptop_id, current_price, base_price, trend FROM fn_price_comparison(3);

-- Колко дни е проследяван всеки лаптоп
SELECT l.name, COUNT(*) AS days, MIN(ph.price) AS min, MAX(ph.price) AS max
FROM laptops l JOIN price_history ph ON ph.laptop_id = l.id
GROUP BY l.id ORDER BY days DESC;
```

## 5. Записване на данни (UPSERT)

В `JdbcPriceRepository` се ползват подготвени заявки (`PreparedStatement` – защита от SQL инжекция) и
`INSERT … ON CONFLICT`:

```sql
-- нов или вече познат лаптоп; (xmax = 0) показва дали редът е вмъкнат, или обновен
INSERT INTO laptops (shop_id, url, name, first_seen, last_seen)
VALUES ((SELECT id FROM shops WHERE code = ?), ?, ?, ?, ?)
ON CONFLICT (url) DO UPDATE SET name = EXCLUDED.name, last_seen = EXCLUDED.last_seen
RETURNING id, (xmax = 0) AS created;

-- дневна снимка: повторно пускане в същия ден просто я презаписва
INSERT INTO price_history (laptop_id, snapshot_date, price) VALUES (?, ?, ?)
ON CONFLICT (laptop_id, snapshot_date) DO UPDATE SET price = EXCLUDED.price, recorded_at = now();

-- събитие: RETURNING връща ред само ако е ново или цената му се е променила → тогава известяваме
INSERT INTO price_events (...) VALUES (...)
ON CONFLICT (laptop_id, event_date, event_type) DO UPDATE SET ...
WHERE price_events.new_price IS DISTINCT FROM EXCLUDED.new_price
RETURNING id;
```

## 6. Миграция от старата SQLite база

Старата версия пази данните в `laptop_prices.db` (таблици `prices` и `seen`).

```bash
python3 scripts/import_sqlite.py laptop_prices.db > import.sql
docker compose exec -T db psql -U laptops -d laptops < import.sql
```

Всеки ред от `prices` (записван само при промяна) става дневна снимка за деня си. Скриптът може да се
пуска повторно. Импортираните лаптопи няма да се виждат в седмичното сравнение, докато не бъдат видени
отново от обхождането (правилото „още е в продажба“).

## 7. Достъп до базата

- **Adminer:** `docker compose --profile tools up -d adminer` → <http://localhost:8081>
  (система PostgreSQL, сървър `db`).
- **psql:** `docker compose exec db psql -U laptops -d laptops`
- **Външен клиент (DBeaver, DataGrip):** `localhost:5432` (портът е отворен само за локалната машина).

Архивиране: `docker compose exec -T db pg_dump -U laptops laptops > backup.sql`
