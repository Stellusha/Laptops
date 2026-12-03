# Архитектура

## 1. Слоеве

Приложението е разделено на слоеве със строга посока на зависимостите: **горните слоеве знаят за
долните, но не и обратното**. Бизнес логиката (`service`) зависи само от *интерфейси*
(`PriceRepository`, `Notifier`, `HtmlFetcher`), а не от PostgreSQL, Telegram или Jsoup.

```mermaid
flowchart TB
    subgraph PRES["Представяне"]
        CLI[cli.Main]
        WEB[web.ApiServer]
    end
    subgraph BIZ["Бизнес логика"]
        TS[TrackingService]
        CS[ComparisonService]
        RS[ReportService]
        DS[DemoDataSeeder]
        SCH[DailyScheduler]
    end
    subgraph DOM["Домейн"]
        M[model: ScrapedLaptop · PriceComparison · PriceEvent · Specs · Trend]
    end
    subgraph INFRA["Инфраструктура"]
        SCR[scraper: ShopScraper · CardExtractor · HtmlFetcher]
        PAR[parser: PriceParser · SpecParser]
        REP[repository: PriceRepository ⇒ JdbcPriceRepository]
        NOT[notify: Notifier ⇒ Console · Telegram · Composite]
    end
    CLI --> BIZ
    WEB --> BIZ
    BIZ --> DOM
    BIZ --> SCR
    BIZ --> REP
    BIZ --> NOT
    SCR --> PAR
    INFRA --> DOM
```

| Слой | Пакет | Отговорност |
|---|---|---|
| Представяне | `cli`, `web` | Команди и REST/табло. Само превежда заявки към услугите. |
| Бизнес логика | `service` | „Какво“ се случва при пускане: запис на цена, откриване на спад, сравнение, отчет. |
| Домейн | `model` | Неизменяеми обекти (Java `record`), без логика за достъп до данни. |
| Инфраструктура | `scraper`, `parser`, `repository`, `notify`, `config` | Връзка с външния свят: HTTP, база, известия. |

`cli.Application` е **composition root** – единственото място, където се създават и свързват
обектите (ръчно внедряване на зависимости, без framework).

## 2. Класова диаграма (основни класове)

```mermaid
classDiagram
    class ShopScraper {
        <<abstract>>
        #ShopDefinition shop
        #ScraperContext ctx
        +scrape() ScrapeResult
        #cleanName(String) String
        #nextPageCandidates(Document, String, int) List~String~
    }
    class GenericShopScraper
    class ArdesScraper {
        #cleanName(String) String
    }
    class FlipScraper {
        #cleanName(String) String
    }
    ShopScraper <|-- GenericShopScraper
    ShopScraper <|-- ArdesScraper
    ShopScraper <|-- FlipScraper
    class ScraperFactory {
        +create(ShopDefinition, ScraperContext) ShopScraper
    }
    ScraperFactory ..> ShopScraper : създава

    class HtmlFetcher {
        <<interface>>
        +fetch(String) Optional~Document~
    }
    class JsoupHtmlFetcher
    HtmlFetcher <|.. JsoupHtmlFetcher
    ShopScraper o-- HtmlFetcher
    ShopScraper o-- PriceParser
    ShopScraper o-- SpecParser
    ShopScraper o-- SpecCache
    ShopScraper o-- CardExtractor
    ShopScraper o-- ProductPageSpecReader

    class PriceRepository {
        <<interface>>
        +upsertLaptop(ScrapedLaptop, LocalDate) StoredLaptop
        +saveSnapshot(long, LocalDate, BigDecimal)
        +saveEvent(PriceEvent) boolean
        +compare(int, LocalDate) List~PriceComparison~
        +history(long, int, LocalDate) List~PricePoint~
    }
    class JdbcPriceRepository
    class InMemoryPriceRepository {
        <<тестов двойник>>
    }
    PriceRepository <|.. JdbcPriceRepository
    PriceRepository <|.. InMemoryPriceRepository

    class Notifier {
        <<interface>>
        +onEvent(PriceEvent)
    }
    class ConsoleNotifier
    class TelegramNotifier
    class CompositeNotifier
    Notifier <|.. ConsoleNotifier
    Notifier <|.. TelegramNotifier
    Notifier <|.. CompositeNotifier
    CompositeNotifier o-- Notifier

    class TrackingService {
        +runOnce() RunSummary
    }
    TrackingService o-- ShopScraper
    TrackingService o-- PriceRepository
    TrackingService o-- Notifier

    class ComparisonService {
        +compare(int) List~PriceComparison~
        +biggestDrops(List, int)$ List
    }
    ComparisonService o-- PriceRepository

    class EmailSender {
        <<interface>>
        +send(String, String, String) boolean
    }
    class SmtpEmailSender
    EmailSender <|.. SmtpEmailSender
```

## 3. ООП принципи и шаблони – къде се виждат в кода

### Четирите стълба

| Принцип | Пример |
|---|---|
| **Абстракция** | [`ShopScraper`](../src/main/java/bg/laptops/tracker/scraper/ShopScraper.java) описва *какво* е обхождане на магазин; детайлите (HTTP, парсване) са скрити зад интерфейси. |
| **Капсулация** | Полетата са `private`/`protected`, състоянието на моделите е неизменяемо (`record`), кешът скрива формата на файла си зад `get/put/save`. |
| **Наследяване** | `GenericShopScraper` и `ArdesScraper` наследяват `ShopScraper` и повторно ползват целия алгоритъм за обхождане. |
| **Полиморфизъм** | `TrackingService` работи с `List<ShopScraper>`, `Notifier`, `PriceRepository` – без да знае конкретните класове. Подмяната на `JdbcPriceRepository` с `InMemoryPriceRepository` в тестовете не променя нито ред от услугата. |

### Шаблони за дизайн

Използвани са четири шаблона; за всеки – проблемът, решението и мястото в кода – е описано в
[README → „Шаблони за дизайн“](../README.md#-шаблони-за-дизайн). Накратко:

| Шаблон | Къде | Какъв проблем решава |
|---|---|---|
| **Template Method** | `ShopScraper.scrape()` (`final`) + кукички `cleanName()`, `nextPageCandidates()` | Един алгоритъм за 7 магазина; `ArdesScraper` и `FlipScraper` променят само името. |
| **Repository** | `PriceRepository` → `JdbcPriceRepository` / `InMemoryPriceRepository` | Логиката не зависи от PostgreSQL и се тества без база. |
| **Strategy** | `HtmlFetcher` → `JsoupHtmlFetcher` / `FakeFetcher` | Обхождането се тества без интернет. |
| **Observer** | `Notifier` (+ `CompositeNotifier`) | Нов канал за известия = нов клас, без промяна в `TrackingService`. |

Други конструкции, които **не** претендираме за шаблони: `ScraperFactory` (избор на клас по код на магазина),
`record` обектите (неизменяеми данни), ръчното внедряване на зависимости в `Application`.

### SOLID

- **S** – всеки клас има една причина да се промени: `PriceParser` (формати на цени), `CardExtractor`
  (структура на страница), `PageNavigator` (пагинация), `ReportService` (вид на отчета).
- **O** – нов магазин с особености = нов подклас + ред във `ScraperFactory`; нов канал за известия = нов
  `Notifier`; съществуващият код не се пипа.
- **L** – всеки `ShopScraper` и `PriceRepository` може да замести базовия тип (договорните тестове го доказват
  за репозиторито).
- **I** – малки интерфейси (`HtmlFetcher` има 1 метод, `Notifier` – 1, `EmailSender` – 1).
- **D** – `service` зависи от абстракции, а `Application` решава кои имплементации да се ползват.

## 4. Как работи едно пускане

```mermaid
sequenceDiagram
    autonumber
    participant SCH as DailyScheduler
    participant APP as Application
    participant TS as TrackingService
    participant SC as ShopScraper
    participant REPO as PriceRepository
    participant DB as PostgreSQL
    participant N as Notifier

    SCH->>APP: 07:00 → runAndReport()
    APP->>TS: runOnce()
    loop за всеки магазин
        TS->>SC: scrape()
        SC-->>TS: ScrapeResult (подходящи лаптопи)
        loop за всеки лаптоп
            TS->>REPO: upsertLaptop()
            REPO->>DB: INSERT … ON CONFLICT (url) DO UPDATE
            TS->>REPO: findPriceBefore(днес), findLowestPrice()
            TS->>REPO: saveSnapshot(днес, цена)
            REPO->>DB: INSERT … ON CONFLICT (laptop_id, snapshot_date) DO UPDATE
            alt нов / спад / повишение
                TS->>REPO: saveEvent()
                REPO-->>TS: true (ново или променено)
                TS->>N: onEvent(събитие)
            end
        end
    end
    TS-->>APP: RunSummary
    APP->>APP: ComparisonService.compare(7) → ReportService → имейл
```

Забележки:

- **Идемпотентност:** повторно пускане в същия ден *презаписва* дневната снимка и **не** изпраща
  повторно същото известие (`saveEvent` връща `false`, ако събитието вече е записано със същата цена).
- **Устойчивост:** ако един магазин се провали, останалите продължават (`TrackingService` хваща грешката
  по магазин). Грешка в един канал за известия не засяга другите (`CompositeNotifier`).
- **Едно пускане наведнъж:** `Application.runAndReport` е синхронизиран, а `POST /api/run` връща `409`, ако
  обхождане вече върви.

## 5. Алгоритъм за обхождане на магазин

Пренесен от Python версията и подробно описан тук, защото е сърцето на приложението.

1. Зарежда се началната страница на магазина (`HtmlFetcher`).
2. **`CardExtractor`** намира продуктовите карти: за всеки `<a>`, чийто `href` съвпада с `linkRegex`, се
   качва по дървото към родителите, докато стигне блок, който **съдържа цена** и **не обхваща линкове към
   други продукти**. Така не са нужни CSS класове, специфични за сайта.
3. За всяка нова карта:
   - `PriceParser` извлича цената (евро и лева→евро, игнорира вноски, отстъпки и „разлика“; взима най-ниската
     сума ≥ `MIN_PRICE`);
   - ако цената е над `MAX_PRICE` – отпада;
   - `SpecParser` проверява **екран, RAM, SSD** → `YES` / `NO` / `UNKNOWN`;
   - ако няма `NO`, но има `UNKNOWN` – отваря се страницата на продукта (резултатът се кешира в
     `SpecCache`);
   - лаптопът се приема само когато и трите са `YES`.
4. `PageNavigator` намира следващата страница (`rel=next`, бутон „»/следваща“, номерирана пагинация,
   резервно `?page=N`), до `maxPages`.
5. Връща се `ScrapeResult` със статистика (колко карти са отпаднали и защо) – полезна за диагностика.
