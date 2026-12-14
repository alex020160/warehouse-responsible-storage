# Приёмка товара на ответственное хранение — КТ4

Консольная ООП-программа КТ3 подключена к PostgreSQL. По умолчанию операции
читают БД и сохраняют изменения в ней. JSON оставлен как исходный набор и
режим регрессионной проверки. Количество и вместимость — одинаковые условные
единицы; одна единица товара занимает одну единицу ячейки.

## Среда

JDK 21 (проверен Corretto 21.0.13.1.2), PostgreSQL 18 (проверен 18.4),
сборка javac --release 21, PowerShell или sh. Зависимости: Gson 2.13.2 и
pgJDBC 42.7.15. Скрипты скачивают JAR с Maven Central и сверяют фиксированные
SHA-256. Первый запуск требует интернета. Внешний сервер БД нужен отдельно.
Запускайте java из JAVA_HOME; системная Java может иметь другую версию.

## Создание БД

Команды выполняются из **корня комплекта/репозитория**. psql, createuser и
createdb должны быть в PATH (Windows: C:/Program Files/PostgreSQL/18/bin).
Используйте установленную локальную PostgreSQL, PGHOST=127.0.0.1 и нужный
PGPORT (обычно 5432). Проверочный кластер разработчика работал на 55439;
это не обязательный порт проекта.

Из Git Bash / Linux / macOS, при наличии прав администратора БД:

```bash
export PGCLIENTENCODING=UTF8
createuser -h 127.0.0.1 -p 5432 -U postgres -P warehouse_app
createdb -h 127.0.0.1 -p 5432 -U postgres -E UTF8 -T template0 -O warehouse_app warehouse_receiving
psql -X -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 5432 -U warehouse_app -d warehouse_receiving -f db/schema.sql
psql -X -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 5432 -U warehouse_app -d warehouse_receiving -f db/seed.sql
```

В PowerShell перед psql задайте $env:PGCLIENTENCODING = 'UTF8'.
Команды createuser/createdb/psql те же в PowerShell. При необходимости
добавьте -W для запроса пароля. Реальный пароль не записывайте в файлы.
schema.sql применяется **один раз к пустой БД**, seed.sql — один раз после него.
Оба файла задают client_encoding=UTF8 до русских SQL-строк. Это необходимо
для корректных CHECK-ограничений и исходных данных на Windows.
Если старая схема уже загружена в неверной кодировке, создайте новую базу
с другим именем и примените исправленные файлы, затем измените DB_URL.
Просто изменить кодировку подключения к старой базе недостаточно.
Скрипты не удаляют существующие данные. Для повторной демонстрации создайте
ещё одну пустую БД с новым именем и примените оба файла; не очищайте рабочую БД.

## Обновление существующей корректной схемы

Для схемы, созданной до исправления аудита, сначала сделайте резервную копию.
Затем из корня проекта примените обновление без удаления рабочих данных:

```bash
psql -X -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 5432 -U warehouse_app -d warehouse_receiving -f db/upgrade_audit_guards.sql
```

Для новой БД достаточно schema.sql, обновление отдельно не нужно. Скрипт
меняет функции и триггер, не исправляет ранее повреждённые данные. Если queries.sql
показывает отрицательные остатки, сначала разберите ошибочные размещения.

## Сборка и запуск

Рабочий каталог дальнейших команд — **src/java**.

Git Bash на Windows (подставьте путь к своему JDK):

```bash
export JAVA_HOME='/c/Program Files/Amazon Corretto/jdk21.0.13_1'
export DB_URL='jdbc:postgresql://127.0.0.1:5432/warehouse_receiving'
export DB_USER='warehouse_app'
read -rsp 'Пароль БД: ' DB_PASSWORD; echo
export DB_PASSWORD
sh build.sh --test
"$JAVA_HOME/bin/java" -cp 'build/classes;lib/*' ru.mirea.warehouse.cli.ConsoleApp --db
unset DB_PASSWORD
```

PowerShell:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Amazon Corretto\jdk21.0.13_1'
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:5432/warehouse_receiving'
$env:DB_USER = 'warehouse_app'
$secret = Read-Host 'Пароль БД' -AsSecureString
$env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', $secret).Password
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -Test
& "$env:JAVA_HOME\bin\java.exe" -cp 'build/classes;lib/*' ru.mirea.warehouse.cli.ConsoleApp --db
Remove-Item Env:DB_PASSWORD
```

Linux/macOS: JAVA_HOME — абсолютный путь к JDK 21; остальные переменные те же,
сборка sh build.sh --test, в запуске Java используйте **двоеточие**:

```sh
"$JAVA_HOME/bin/java" -cp 'build/classes:lib/*' ru.mirea.warehouse.cli.ConsoleApp --db
```

Ключ --db можно опустить. DB_URL не содержит параметры или пароль; логин и
пароль передаются отдельно. Сетевой адрес и секрет не печатаются при ошибке.
Пустой DB_PASSWORD допустим только если локальная аутентификация это разрешает.

## Кодировка консоли Windows

Консоль читает и выводит UTF-8. Настройте терминал до запуска, иначе ответы
«да» и «нет» могут не распознаться. PGCLIENTENCODING относится только к psql.
В терминале VS Code выберите UTF-8. В Git Bash на Windows выполните:

```bash
chcp.com 65001
"$JAVA_HOME/bin/java" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp 'build/classes;lib/*' ru.mirea.warehouse.cli.ConsoleApp --db
```

В PowerShell задайте кодировку ввода, вывода и конвейера. Кавычки у параметров
JVM нужны, чтобы PowerShell передал их без изменения:

```powershell
$utf8 = [System.Text.UTF8Encoding]::new($false)
[Console]::InputEncoding = $utf8
[Console]::OutputEncoding = $utf8
$OutputEncoding = $utf8
& "$env:JAVA_HOME\bin\java.exe" '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' -cp 'build/classes;lib/*' ru.mirea.warehouse.cli.ConsoleApp --db
```

Файлы перенаправленного ввода также сохраняйте в UTF-8. Параметры JVM не
перекодируют CP866-файл. Русские подтверждения с UTF-8 проверены через
перенаправленные потоки Git Bash и PowerShell, протокол в ../../tests/audit-console.json.
Клавиатурный ввод в пользовательской сессии отдельно не проверялся.

## Пример на исходных данных

Операции меню: 1 — ожидаемая поставка, 2 — факт и сопоставление, 3 — регистрация
расхождений и подтверждение приёмки, 4 — подбор, 5 — размещение, 6 — просмотр,
0 — выход. Ошибочный ввод возвращает меню; EOF отменяет незавершённый ввод.

Для D001 по порядку введите строки (пустая строка обозначена словами):

1. Пункт 2; D001; да (поставка и документы найдены); 2026-12-09; P001:10; да.
2. Пункт 3; D001; нет (добавить качество); да (согласовано); 10; DEMO-KT4;
   пустая строка (срок годности); да (сохранить).
3. Пункт 4; B002. Ожидается S001, свободно 10. Изменений в БД нет.
4. Пункт 5; B002; да; 2026-12-09; да. Ожидается PL002 количеством 10.
5. Пункт 0; запустите программу заново, пункт 6: D001 размещена, S001 свободно 0.

Недостача: D002, ожидание P001:10, факт P001:8 даёт разность -2.
Излишек: D003, факт P001:12 даёт +2. Незаявленный товар: D004, факт
P001:10,P002:3 даёт «неожиданный товар» P002:+3. Для D005/P004:5 подходящей
ячейки нет. Качественное расхождение требует описания, разность равна 0.

Из корня проверка таблиц:

```bash
psql -X -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 5432 -U warehouse_app -d warehouse_receiving -f db/queries.sql
```

## Тесты

Из корня создайте отдельную БД для тестов; имя обязательно заканчивается _test.
Используйте новое имя, если прежняя тестовая схема загружена в неверной кодировке:

```bash
createdb -h 127.0.0.1 -p 5432 -U postgres -E UTF8 -T template0 -O warehouse_app warehouse_receiving_test
psql -X -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 5432 -U warehouse_app -d warehouse_receiving_test -f db/schema.sql
```

Из src/java после сборки, Git Bash Windows:

```bash
export DB_URL='jdbc:postgresql://127.0.0.1:5432/warehouse_receiving_test'
"$JAVA_HOME/bin/java" -cp 'build/classes;lib/*' ru.mirea.warehouse.DatabaseVerificationMain --reset-test-database
```

PowerShell: задайте $env:DB_URL с этой БД, затем:

```powershell
& "$env:JAVA_HOME\bin\java.exe" -cp 'build/classes;lib/*' ru.mirea.warehouse.DatabaseVerificationMain --reset-test-database
```

Linux/macOS: замените разделитель classpath на двоеточие. DB_USER и DB_PASSWORD
сохраняются из настройки запуска. **Стенд удаляет данные только указанной _test-БД**:
перед каждым сценарием восстанавливает исходное состояние, после набора — также.
Не используйте _test для рабочих данных. Ожидание: DATABASE TESTS: 44/44 passed.
Подробный результат записывается в build/database-results.json; исходники стенда
в src/test/java/ru/mirea/warehouse/DatabaseVerificationMain.java.
Протокол комплекта — ../../tests/test_cases.md; он содержит ожидания, факты,
отладку, способ восстановления и 44 сценария. Исторический прогон 36/36
сохранён отдельно от дополнительной проверки после аудита.

build.ps1 -Test / sh build.sh --test повторяет проверки КТ3: 41 эталон, JSON,
даты и отказ записи. Дополнительный JUnit для этой работы не нужен.
Процедурная версия и парная сверка остаются в репозитории: docs/compare_versions.py.
В архив КТ4 Python не включён, поскольку не изменялся.

## Структура и согласованность

- ../../db/: восемь таблиц, ключи, CHECK, индексы, отложенные триггеры, seed и запросы;
- domain/: восемь сущностей ER, Warehouse и QualityDiscrepancy из КТ3;
- application/: ReceivingService, DeliveryComparator и StorageSelector без изменений;
- infrastructure/: WarehouseStorage, JDBC-реализация, DatabaseConfig и режим JSON;
- cli/ConsoleApp.java: ввод, подтверждение, работа через общий интерфейс хранения;
- src/test/java/: автономные проверки и интеграционный стенд;
- data/warehouse.json: исходный набор; verification/: сохранённые результаты КТ3;
- ../../models/: физическая ER-модель и обновлённая UML.

| Операция BPMN / Python | Java | Таблицы/представления |
|---|---|---|
| register_expected_delivery | ReceivingService.registerExpectedDelivery | delivery, delivery_item; client, product |
| compare_delivery_items | DeliveryComparator.compareDeliveryItems; recordActualReceipt | delivery_item, delivery |
| register_discrepancies | ReceivingService.registerDiscrepancies; acceptDelivery | discrepancy, discrepancy_state, batch, delivery |
| select_storage_cell | StorageSelector.selectStorageCell; selectForBatch | storage_cell_state, product, batch, delivery_item |
| register_placement | ReceivingService.registerPlacement | placement, delivery; storage_cell_state |

Сопоставление сохраняет вложенные циклы: O(n*m+n+m), для непустых списков
O(n*m). Подбор — один проход O(k), память O(1), best fit; при равенстве первая
ячейка в сохранённом sort_order. Нет сортировки кандидатов или подмены поиска
словарём. Оценки относятся к алгоритмам; загрузка всего склада и проверки БД
имеют собственные затраты, они в O(k) не включаются.

Восемь таблиц сохраняют 3НФ. Batch.product_id не возвращён. available_capacity
и quantity_difference вычисляются представлениями; в Java/JSON поля прежние.
sort_order — технический уникальный порядок, SKU уникален. numeric без масштаба
с отдельным CHECK сохраняет целые BigInteger и отвергает дроби без округления,
NaN и бесконечность; фактический предел размера numeric задаёт PostgreSQL.
Даты ограничены годами 0001–9999, как в Java. Удаление связанных записей RESTRICT;
индексы FK поддерживают связи и суммы, индекс сортировки best fit не нужен.

Чтение — согласованный REPEATABLE READ. Запись разрешена только при READ COMMITTED,
это проверяется SQL-триггером, JDBC задаёт уровень явно. Другой уровень записи
отклоняется с SQLState 0A000. Изменение: проверка Java, короткая
транзакция, общая advisory-блокировка, сверка исходного снимка, параметризованные
upsert/delete, повторная загрузка, COMMIT. При ошибке ROLLBACK; пользователь
повторяет операцию на свежих данных. Блокировка не удерживается при вводе.
Триггеры SQL проверяют межтабличные правила при COMMIT и используют тот же замок.
Новое размещение, смена партии, ячейки или количества требуют доступной
ячейки. Позднее блокирование занятой ячейки разрешено, прежние размещения
сохраняются. Исправление только даты не считается новым размещением.
Уникальность sort_order отложена; identity синхронизируется после записи.

Решение рассчитано на небольшой учебный склад: загружается весь Warehouse,
записи сериализуются, глобальные отложенные проверки повторяются по строкам.
Для промышленного объёма нужны адресные DAO, более узкие блокировки, миграции,
разделение прав и нагрузочные испытания. Для удалённой БД отдельно настраивается
защищённое соединение; учебные прогоны выполнены только на loopback.

## Режим КТ3 и резервная копия

JSON: ConsoleApp --json data/warehouse.json (тот же classpath). Для копии из src/java:

```powershell
Copy-Item -LiteralPath .\data\warehouse.json -Destination .\data\warehouse.backup.json
```

```sh
cp data/warehouse.json data/warehouse.backup.json
```

Рабочая PostgreSQL сохраняется отдельно. Из любого каталога при psql/pg_dump в PATH:

```sh
pg_dump -h 127.0.0.1 -p 5432 -U warehouse_app -d warehouse_receiving -Fc -f warehouse_receiving.dump
```

Дамп и секреты в репозиторий и комплект не включаются. Пример резервирования
приведён как инструкция; восстановление pg_restore в этой работе не проверялось.
