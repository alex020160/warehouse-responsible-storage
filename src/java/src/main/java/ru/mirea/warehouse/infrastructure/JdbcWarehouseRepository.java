package ru.mirea.warehouse.infrastructure;

import com.google.gson.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import ru.mirea.warehouse.domain.Warehouse;

/** JDBC unit of work для небольшого учебного склада. Имена SQL заданы в коде. */
public final class JdbcWarehouseRepository implements WarehouseStorage {
    private record Table(String name, String collection, String source, List<String> columns) { }
    private static final List<Table> TABLES=List.of(
        new Table("client", "clients", "client", List.of("client_id", "name", "contact_info")),
        new Table("product", "products", "product", List.of("product_id", "name", "sku", "storage_conditions", "allowed_zone")),
        new Table("delivery", "deliveries", "delivery", List.of("delivery_id", "client_id", "expected_date", "actual_date", "status")),
        new Table("delivery_item", "delivery_items", "delivery_item", List.of("delivery_item_id", "delivery_id", "product_id", "expected_quantity", "actual_quantity")),
        new Table("batch", "batches", "batch", List.of("batch_id", "delivery_item_id", "batch_number", "expiration_date", "quantity")),
        new Table("discrepancy", "discrepancies", "discrepancy_state", List.of("discrepancy_id", "delivery_item_id", "discrepancy_type", "description")),
        new Table("storage_cell", "storage_cells", "storage_cell_state", List.of("cell_id", "zone", "capacity", "storage_conditions", "status")),
        new Table("placement", "placements", "placement", List.of("placement_id", "batch_id", "cell_id", "quantity", "placement_date")));
    private final DatabaseConfig config;
    private final JsonWarehouseRepository codec;
    public JdbcWarehouseRepository(DatabaseConfig config, JsonWarehouseRepository codec) { this.config=config; this.codec=codec; }
    @Override public String description() { return "PostgreSQL"; }
    @Override public Warehouse load() throws IOException {
        try (Connection c=config.open()) {
            c.setAutoCommit(false); c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ); c.setReadOnly(true);
            try { Warehouse result=read(c); c.commit(); return result; }
            catch (SQLException | RuntimeException error) { rollback(c,error); throw error; }
        } catch (SQLException error) { throw databaseError(error); }
    }
    private Warehouse read(Connection c) throws SQLException {
        JsonObject document=new JsonObject();
        for (Table table:TABLES) {
            JsonArray records=new JsonArray();
            try (PreparedStatement query=c.prepareStatement("SELECT * FROM "+table.source()+" ORDER BY sort_order"); ResultSet rs=query.executeQuery()) {
                ResultSetMetaData fields=rs.getMetaData();
                while (rs.next()) {
                    JsonObject record=new JsonObject();
                    for (int i=1;i<=fields.getColumnCount();i++) {
                        String name=fields.getColumnName(i); if (name.equals("sort_order")) continue;
                        Object value=rs.getObject(i);
                        if (value==null) record.add(name,JsonNull.INSTANCE);
                        else if (value instanceof BigDecimal number) record.addProperty(name,number.toBigIntegerExact());
                        else if (value instanceof Number number) record.addProperty(name,number);
                        else record.addProperty(name,value.toString());
                    }
                    records.add(record);
                }
            }
            document.add(table.collection(),records);
        }
        return codec.decode(document.toString());
    }
    @Override public void save(Warehouse expected, Warehouse candidate) throws IOException {
        codec.getValidator().validate(expected); codec.getValidator().validate(candidate);
        try (Connection c=config.open()) {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            try {
                try (PreparedStatement lock=c.prepareStatement("SELECT pg_advisory_xact_lock(20261209,4)")) { lock.execute(); }
                Warehouse current=read(c);
                if (!codec.getGson().toJsonTree(current).equals(codec.getGson().toJsonTree(expected)))
                    throw new IllegalArgumentException("Данные изменились другим пользователем. Повторите операцию на свежих данных.");
                JsonObject before=codec.getGson().toJsonTree(current).getAsJsonObject();
                JsonObject after=codec.getGson().toJsonTree(candidate).getAsJsonObject();
                // Только повторная регистрация расхождений допускает удаление старых записей.
                for (Table table:TABLES) {
                    Set<String> remaining=new HashSet<>(); String key=table.columns().getFirst();
                    for (JsonElement row:after.getAsJsonArray(table.collection())) remaining.add(row.getAsJsonObject().get(key).getAsString());
                    for (JsonElement row:before.getAsJsonArray(table.collection())) {
                        String id=row.getAsJsonObject().get(key).getAsString();
                        if (!remaining.contains(id)) {
                            if (!table.name().equals("discrepancy")) throw new IllegalArgumentException("Удаление записей вне процесса приёмки запрещено.");
                            try (PreparedStatement delete=c.prepareStatement("DELETE FROM discrepancy WHERE discrepancy_id=?")) { delete.setString(1,id); delete.executeUpdate(); }
                        }
                    }
                }
                for (Table table:TABLES) upsert(c,table,after.getAsJsonArray(table.collection()));
                // Load also validates computed fields against Java, before COMMIT.
                Warehouse saved=read(c);
                if (!codec.getGson().toJsonTree(saved).equals(codec.getGson().toJsonTree(candidate)))
                    throw new IllegalArgumentException("Данные БД не совпали с результатом операции.");
                c.commit();
            } catch (SQLException | RuntimeException error) { rollback(c,error); throw error; }
        } catch (SQLException error) { throw databaseError(error); }
    }
    private void upsert(Connection c, Table table, JsonArray rows) throws SQLException {
        List<String> columns=new ArrayList<>(table.columns()); columns.add("sort_order");
        String updates=String.join(",",columns.subList(1,columns.size()).stream().map(n->n+"=EXCLUDED."+n).toList());
        String sql="INSERT INTO "+table.name()+" ("+String.join(",",columns)+") VALUES ("+
                String.join(",",Collections.nCopies(columns.size(),"?"))+") ON CONFLICT ("+columns.getFirst()+") DO UPDATE SET "+updates;
        try (PreparedStatement query=c.prepareStatement(sql)) {
            long ordinal=0;
            for (JsonElement row:rows) {
                JsonObject record=row.getAsJsonObject();
                record.addProperty("sort_order",++ordinal);
                for (int i=0;i<columns.size();i++) {
                    String name=columns.get(i); JsonElement value=record.get(name);
                    if (value.isJsonNull()) query.setNull(i+1,name.endsWith("_date")?Types.DATE:name.endsWith("_quantity")?Types.NUMERIC:Types.VARCHAR);
                    else if (name.endsWith("_date")) query.setObject(i+1,LocalDate.parse(value.getAsString()));
                    else if (value.getAsJsonPrimitive().isNumber()) query.setBigDecimal(i+1,new BigDecimal(value.getAsBigInteger()));
                    else query.setString(i+1,value.getAsString());
                }
                query.addBatch();
            }
            query.executeBatch();
        }
        // Explicit order values do not advance an identity sequence automatically.
        // Keep subsequent direct SQL INSERTs consistent with the Java order.
        try (PreparedStatement sequence=c.prepareStatement("SELECT setval(pg_get_serial_sequence(?, 'sort_order'),"+
                "COALESCE((SELECT MAX(sort_order) FROM "+table.name()+"),1),EXISTS(SELECT FROM "+table.name()+"))")) {
            sequence.setString(1,table.name()); sequence.execute();
        }
    }
    private void rollback(Connection c, Exception cause) {
        try { c.rollback(); } catch (SQLException failure) { cause.addSuppressed(failure); }
    }
    private IOException databaseError(SQLException error) {
        // SQLState is useful for diagnosis without publishing URL, login or SQL values.
        return new IOException("Ошибка PostgreSQL (SQLState "+error.getSQLState()+"). Операция не сохранена.",error);
    }
}
