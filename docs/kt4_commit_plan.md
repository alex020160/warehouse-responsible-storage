# Коммиты КТ4

Ветка: kt4-database-testing, исходный main b1185b4. Даты не меняются.
Памятка КТ4 требует содержательные группы изменений; требование КТ3 о разных
днях к этой контрольной точке не переносится. Коммиты описывают реальные этапы:

1. `Add normalized PostgreSQL schema, seed data and physical ER model`
   — db/, models/er_physical.drawio и PNG.
2. `Connect receiving workflow to PostgreSQL through transactional JDBC storage`
   — контракт хранения, JDBC, конфигурация, консоль, сборка, README и UML.
   Зафиксирован промежуточный вариант, на котором первый прогон дал 33/36.
3. `Synchronize PostgreSQL identity sequences and verify transactional receiving`
   — исправление последовательности, интеграционный стенд, первый и повторный
   протоколы, SQL-проверка состояния, чистая сборка и оценка качества.
4. `Document KT4 design, test results and cumulative practice report`
   — итоговый отчёт, соответствие требованиям, обзор проекта и состав сдачи.

После коммитов SHA первых трёх групп записываются ниже; последний коммит
определяется по реальной истории, которая выгружается после фиксации.
Для отправки готовой ветки из корня проекта в Git Bash:

```bash
git status --short
git push -u origin kt4-database-testing
```

ZIP/RAR КТ2–КТ3 и другие пользовательские изменения в коммиты КТ4 не входят.
После последнего коммита: `python docs/export_git_log.py` — UTF-8 без BOM.
Проверенный архив КТ4 пересобирается из финальных исходников и этой истории.

## Зафиксированные версии

- `e0c1eca5917fb2a401c4f81edef9201db1f17e6a` — Add normalized PostgreSQL schema, seed data and physical ER model.
- `06bd499d9be4027b6e83ca178ce81a110a686fb2` — Connect receiving workflow to PostgreSQL through transactional JDBC storage.
- `2d2b20eabbac916173f35ddabdc2b95b62d3a58d` — Synchronize PostgreSQL identity sequences and verify transactional receiving.
