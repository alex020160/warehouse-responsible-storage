# Проверка требований КТ4

Проверено 09.12.2026. Источники требований: памятка КТ4 от 15.12,
методические указания и отчёт КТ3 из переданного RAR. Актуальный исходный
репозиторий — main, b1185b4; изменения предыдущих этапов не заменялись черновиками.

| Требование | Файл / раздел | Способ проверки | Результат |
|---|---|---|---|
| Тот же процесс и пять операций | application/, отчёт 4.2 | Сравнение с КТ3 и T02–T21 | Сохранены; классы сущностей и три файла application побайтово прежние |
| Все восемь сущностей и M:N | db/schema.sql, models/er_physical.drawio | Каталог PostgreSQL, tests/schema-check.json | 8 таблиц, 7 FK; Delivery–Product через delivery_item |
| Реальная физическая модель | models/er_physical.drawio и .png | Разбор XML, сверка столбцов с каталогом, экспорт draw.io | Типы, PK, FK, NULL, UNIQUE и производные представления согласованы |
| 3НФ и отличия от КТ2 | отчёт 4.1, db/README.md | Анализ зависимостей | Товар партии не дублируется; две производные величины вычисляются; sort_order технический |
| Ограничения, индексы, удаление | db/schema.sql | T26–T36 и queries.sql | FK, CHECK, RESTRICT, уникальность и отложенные межтабличные правила действуют |
| Создание схемы с нуля | db/schema.sql, seed.sql, queries.sql | Реальный psql с ON_ERROR_STOP на пустой БД | Схема и seed применены; read-only queries выполнены |
| Java с постоянной БД | JdbcWarehouseRepository, ConsoleApp | T01–T25, восемь процессов JVM | Изменения прочитаны после перезапуска, подтверждены SQL |
| Разделение обязанностей | domain/, application/, infrastructure/, cli/ | Чтение кода и UML, tests/quality.md | WarehouseStorage имеет JDBC и JSON реализации; алгоритмы сохранены |
| Параметризованные запросы, без секретов | DatabaseConfig, JdbcWarehouseRepository | Чтение кода | Значения PreparedStatement, имена таблиц из закрытого списка, пароль только из окружения |
| Атомарность и конкуренция | JdbcWarehouseRepository.save | T23–T25, T29 | Откат связанных записей; один COMMIT при двух конкурирующих снимках |
| Два алгоритма | DeliveryComparator, StorageSelector | Эталоны КТ3, T06–T10 и T16–T19 | Вложенные циклы и один проход best fit; порядок первого кандидата сохранён |
| Позитивные, негативные, граничные и интеграционные тесты | tests/test_cases.md | 36 запусков, ожидание и фактическое состояние | 36/36 после исправлений; до исправлений 33/36 сохранены отдельно |
| Восстановление исходных данных | DatabaseVerificationMain | Reset перед каждым T-сценарием | Только явный --reset-test-database и отдельная *_test-БД |
| Ошибочный ввод | tests/console/ | Ошибочный пункт, число, EOF | Код 0, без stderr, исходные данные прежние |
| Отладка и повторная проверка | tests/quality.md, database-results-before-fix.json | Первый и повторный прогоны, отдельный коммит исправления | Синхронизация identity; ожидание RESTRICT уточнено |
| README и чистая копия | src/java/README.md, tests/clean-build.json | PowerShell и Git Bash без lib/build | Загрузка JAR с SHA-256, сборка, 41 эталон, запуск БД успешны |
| Оценка качества | tests/quality.md, javac-lint.txt | javac -Xlint:all, анализ структуры и ограничений | Код 0; 8 предупреждений аннотаций внешней Gson сохранены |
| Накопительный отчёт | docs/Отчет_ИКБО-10-24_ИвановаАВ_КТ4.docx | Рендер, сравнение исходных частей DOCX | КТ1–КТ3 сохранены; добавлен раздел 4 с пятью подразделами |
| Новые источники | отчёт, позиции 27–32 | Официальные PostgreSQL, JDBC, Oracle, ISTQB | Ссылки проверены 09.12.2026 |
| История, UTF-8 и ZIP | vcs/, docs/kt4_commit_plan.md | Реальные git log, структура и CRC ZIP | Отдельные группы коммитов; финальная выгрузка и ZIP после последней фиксации |
| Комплект из чистой распаковки | tests/archive-check.json и .txt | Новый каталог, новая БД, schema/seed, загрузка JAR, сборка и перезапуск | 41 эталон и 36 интеграционных проверок прошли; факт D001 сохранился после нового JVM |

## Сущность ER, Java и PostgreSQL

| ER / класс Java | Таблица | Первичный ключ | Внешние ключи |
|---|---|---|---|
| Client | client | client_id | — |
| Delivery | delivery | delivery_id | client_id |
| Product | product | product_id | — |
| DeliveryItem | delivery_item | delivery_item_id | delivery_id, product_id |
| Batch | batch | batch_id | delivery_item_id |
| Discrepancy, QualityDiscrepancy | discrepancy | discrepancy_id | delivery_item_id |
| StorageCell | storage_cell | cell_id | — |
| Placement | placement | placement_id | batch_id, cell_id |

QualityDiscrepancy — специализация класса существующей сущности, не девятая
таблица. Warehouse — контейнер коллекций. JDBC, JSON, конфигурация и Table
выполняют технические обязанности, не добавляют предметные сущности.
available_capacity загружается из storage_cell_state; quantity_difference —
из discrepancy_state. Остальные snake_case поля напрямую соответствуют Java
полям через сохранённый кодек Gson и затем проверяются IntegrityValidator.
sort_order есть только в БД, в JSON не попадает.

Таблица операций BPMN → Python → Java → таблицы приведена в src/java/README.md.
JSON КТ2, процедурная версия и модели КТ2 не изменены. В накопительном отчёте
сведения КТ3 описывают её историческую версию; текущая UML содержит десятый
лист хранения КТ4 и дополнительную перегрузку ConsoleApp.run.

Не заявляются: нагрузочные и эксплуатационные испытания, проверки Linux/macOS,
сбои удалённого сервера, промышленная авторизация и новый парный прогон Python.

Проверка отчёта: 89 страниц, 39 ссылок содержания; результат в kt4_report_check.json.
