package ru.mirea.warehouse.infrastructure;

import java.io.IOException;
import java.nio.file.Path;
import ru.mirea.warehouse.domain.Warehouse;

/** Сохраняет режим КТ3 для регрессионного сравнения; КТ4 использует JDBC. */
public final class JsonWarehouseStorage implements WarehouseStorage {
    private final Path path;
    private final JsonWarehouseRepository codec;
    public JsonWarehouseStorage(Path path, JsonWarehouseRepository codec) { this.path=path; this.codec=codec; }
    @Override public Warehouse load() throws IOException { return codec.load(path); }
    @Override public void save(Warehouse expected, Warehouse candidate) throws IOException { codec.save(candidate,path); }
    @Override public String description() { return "JSON"; }
}
