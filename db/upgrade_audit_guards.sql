-- Apply once to an existing KT4 schema, with no reset or data deletion.
SET client_encoding = 'UTF8';
BEGIN;
CREATE OR REPLACE FUNCTION lock_warehouse_write() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    -- An advisory lock does not refresh a REPEATABLE READ snapshot.
    -- Writes require a fresh statement snapshot after waiting for the lock.
    IF current_setting('transaction_isolation') <> 'read committed' THEN
        RAISE EXCEPTION 'Запись склада поддерживает только READ COMMITTED'
            USING ERRCODE='0A000';
    END IF;
    PERFORM pg_advisory_xact_lock(20261209, 4);
    RETURN NULL;
END $$;

-- Check the cell at the time goods are placed, not on every historical row.
-- A later block of an occupied cell must remain possible. JDBC upserts unchanged
-- placements, so BEFORE INSERT must distinguish these from a new placement.
CREATE OR REPLACE FUNCTION check_placement_cell_available() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE existing placement%ROWTYPE;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF (NEW.batch_id, NEW.cell_id, NEW.quantity)
            IS NOT DISTINCT FROM (OLD.batch_id, OLD.cell_id, OLD.quantity) THEN
            RETURN NEW;
        END IF;
    ELSE
        SELECT * INTO existing FROM placement WHERE placement_id = NEW.placement_id;
        IF FOUND AND (NEW.batch_id, NEW.cell_id, NEW.quantity)
            IS NOT DISTINCT FROM (existing.batch_id, existing.cell_id, existing.quantity) THEN
            RETURN NEW;
        END IF;
    END IF;
    IF EXISTS (SELECT FROM storage_cell WHERE cell_id = NEW.cell_id AND status <> 'доступна') THEN
        RAISE EXCEPTION 'Новое или изменённое размещение требует доступной ячейки'
            USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
DROP TRIGGER IF EXISTS placement_cell_available ON placement;
CREATE TRIGGER placement_cell_available BEFORE INSERT OR UPDATE ON placement
FOR EACH ROW EXECUTE FUNCTION check_placement_cell_available();

COMMIT;
