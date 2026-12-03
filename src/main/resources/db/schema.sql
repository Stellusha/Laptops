-- ============================================================================
--  Схема на базата данни (PostgreSQL 16)
--  Скриптът е идемпотентен - изпълнява се безопасно при всяко стартиране на приложението.
-- ============================================================================

-- Магазини ------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS shops (
    id   SMALLSERIAL PRIMARY KEY,
    code VARCHAR(30)  NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL
);

INSERT INTO shops (code, name) VALUES
    ('ardes',        'Ardes'),
    ('laptopbg',     'Laptop.bg'),
    ('technomarket', 'Technomarket'),
    ('technopolis',  'Technopolis'),
    ('ozone',        'Ozone'),
    ('pic',          'PIC.bg'),
    ('flip',         'Flip.bg (реновирани)')
ON CONFLICT (code) DO NOTHING;

-- Лаптопи (един ред за всеки продуктов адрес) --------------------------------
CREATE TABLE IF NOT EXISTS laptops (
    id         BIGSERIAL PRIMARY KEY,
    shop_id    SMALLINT NOT NULL REFERENCES shops (id),
    url        TEXT     NOT NULL UNIQUE,
    name       TEXT     NOT NULL,
    first_seen DATE     NOT NULL,
    last_seen  DATE     NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_laptops_shop ON laptops (shop_id);

-- История на цените: ТОЧНО една снимка на ден за лаптоп ----------------------
CREATE TABLE IF NOT EXISTS price_history (
    laptop_id     BIGINT        NOT NULL REFERENCES laptops (id) ON DELETE CASCADE,
    snapshot_date DATE          NOT NULL,
    price         NUMERIC(10,2) NOT NULL CHECK (price > 0),   -- евро
    recorded_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    PRIMARY KEY (laptop_id, snapshot_date)
);
CREATE INDEX IF NOT EXISTS ix_price_history_date ON price_history (snapshot_date);

-- Събития: нов лаптоп, спад, повишение ---------------------------------------
CREATE TABLE IF NOT EXISTS price_events (
    id          BIGSERIAL PRIMARY KEY,
    laptop_id   BIGINT        NOT NULL REFERENCES laptops (id) ON DELETE CASCADE,
    event_type  VARCHAR(10)   NOT NULL CHECK (event_type IN ('NEW', 'DROP', 'RISE')),
    old_price   NUMERIC(10,2),
    new_price   NUMERIC(10,2) NOT NULL,
    lowest_ever BOOLEAN       NOT NULL DEFAULT FALSE,
    event_date  DATE          NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (laptop_id, event_date, event_type)
);
CREATE INDEX IF NOT EXISTS ix_price_events_created ON price_events (created_at DESC);

-- ============================================================================
--  Седмично сравнение на цените
--
--  fn_price_comparison(p_days, p_as_of) връща за всеки лаптоп, който още е в продажба:
--    * текуща цена  - последната снимка към датата p_as_of;
--    * базова цена  - последната снимка към/преди (p_as_of - p_days); ако лаптопът е
--                     проследяван по-кратко, се взема най-ранната налична снимка;
--    * min / max / avg за последните p_days дни;
--    * промяна в евро и в проценти, тенденция (NEW / UP / DOWN / SAME).
-- ============================================================================
CREATE OR REPLACE FUNCTION fn_price_comparison(
    p_days  INT  DEFAULT 7,
    p_as_of DATE DEFAULT CURRENT_DATE)
RETURNS TABLE (
    laptop_id     BIGINT,
    shop_code     TEXT,
    laptop_name   TEXT,
    laptop_url    TEXT,
    current_price NUMERIC,
    current_on    DATE,
    base_price    NUMERIC,
    base_on       DATE,
    min_price     NUMERIC,
    max_price     NUMERIC,
    avg_price     NUMERIC,
    price_change  NUMERIC,
    change_pct    NUMERIC,
    trend         TEXT,
    days_tracked  INT)
LANGUAGE sql STABLE AS $$
    WITH latest AS (
        SELECT DISTINCT ON (ph.laptop_id)
               ph.laptop_id AS lid, ph.snapshot_date AS on_date, ph.price
        FROM price_history ph
        WHERE ph.snapshot_date <= p_as_of
        ORDER BY ph.laptop_id, ph.snapshot_date DESC
    ),
    baseline AS (
        SELECT DISTINCT ON (ph.laptop_id)
               ph.laptop_id AS lid, ph.snapshot_date AS on_date, ph.price
        FROM price_history ph
        WHERE ph.snapshot_date <= p_as_of
        ORDER BY ph.laptop_id,
                 (ph.snapshot_date <= p_as_of - p_days) DESC,                       -- първо: към/преди T-N
                 CASE WHEN ph.snapshot_date <= p_as_of - p_days
                      THEN ph.snapshot_date END DESC,                                -- най-близката до T-N
                 ph.snapshot_date ASC                                                -- иначе: най-ранната
    ),
    period AS (
        SELECT ph.laptop_id AS lid,
               MIN(ph.price)           AS min_price,
               MAX(ph.price)           AS max_price,
               ROUND(AVG(ph.price), 2) AS avg_price,
               COUNT(*)::INT           AS days_tracked
        FROM price_history ph
        WHERE ph.snapshot_date BETWEEN p_as_of - p_days AND p_as_of
        GROUP BY ph.laptop_id
    )
    SELECT l.id,
           s.code::TEXT,
           l.name,
           l.url,
           cur.price,
           cur.on_date,
           b.price,
           b.on_date,
           p.min_price,
           p.max_price,
           p.avg_price,
           cur.price - b.price,
           CASE WHEN b.price > 0
                THEN ROUND((cur.price - b.price) / b.price * 100, 2)
                ELSE 0 END,
           CASE WHEN b.on_date = cur.on_date THEN 'NEW'
                WHEN cur.price < b.price     THEN 'DOWN'
                WHEN cur.price > b.price     THEN 'UP'
                ELSE 'SAME' END,
           p.days_tracked
    FROM latest cur
    JOIN baseline b ON b.lid = cur.lid
    JOIN period   p ON p.lid = cur.lid
    JOIN laptops  l ON l.id  = cur.lid
    JOIN shops    s ON s.id  = l.shop_id
    WHERE cur.on_date >= p_as_of - 1          -- още се среща в магазина (виден днес или вчера)
$$;

-- Готов изглед за стандартния 7-дневен период -----------------------------------
CREATE OR REPLACE VIEW v_weekly_price_comparison AS
    SELECT * FROM fn_price_comparison(7, CURRENT_DATE);

-- Обобщение по магазини за 7 дни --------------------------------------------------
CREATE OR REPLACE VIEW v_shop_weekly_summary AS
    SELECT c.shop_code,
           COUNT(*)                                 AS laptops,
           ROUND(AVG(c.current_price), 2)           AS avg_price,
           ROUND(AVG(c.change_pct), 2)              AS avg_change_pct,
           COUNT(*) FILTER (WHERE c.trend = 'DOWN') AS drops,
           COUNT(*) FILTER (WHERE c.trend = 'UP')   AS rises
    FROM v_weekly_price_comparison c
    GROUP BY c.shop_code;
