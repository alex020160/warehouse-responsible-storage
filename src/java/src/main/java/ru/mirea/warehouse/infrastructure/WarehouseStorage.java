package ru.mirea.warehouse.infrastructure;

import java.io.IOException;
import ru.mirea.warehouse.domain.Warehouse;

/** Постоянное хранилище; expected защищает от перезаписи чужого изменения. */
public interface WarehouseStorage {
    Warehouse load() throws IOException;
    void save(Warehouse expected, Warehouse candidate) throws IOException;
    String description();
}
