package ru.mirea.warehouse;

import com.google.gson.*;
import java.io.*;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import ru.mirea.warehouse.application.*;
import ru.mirea.warehouse.domain.*;
import ru.mirea.warehouse.infrastructure.*;

/** Воспроизводимые интеграционные проверки. Сброс разрешён только в *_test. */
public final class DatabaseVerificationMain {
    @FunctionalInterface private interface Check { String run() throws Exception; }
    private final JsonWarehouseRepository codec=new JsonWarehouseRepository();
    private final DatabaseConfig config=DatabaseConfig.fromEnvironment();
    private final JdbcWarehouseRepository repository=new JdbcWarehouseRepository(config,codec);
    private final List<Map<String,Object>> results=new ArrayList<>();
    private final LocalDate date=LocalDate.of(2026,12,9);
    public static void main(String[] args) throws Exception {
        if (args.length!=1 || !args[0].equals("--reset-test-database") || System.getenv("DB_URL")==null
                || !System.getenv("DB_URL").matches("jdbc:postgresql://[^/?]+/[^/?]+_test"))
            throw new IllegalArgumentException("Нужны --reset-test-database и отдельная DB_URL с именем БД *_test.");
        DatabaseVerificationMain tests=new DatabaseVerificationMain();tests.run();
        Path output=Path.of("build/database-results.json");Files.createDirectories(output.getParent());
        Files.writeString(output,tests.codec.encode(tests.results)+"\n",StandardCharsets.UTF_8);
        long failed=tests.results.stream().filter(r->!Boolean.TRUE.equals(r.get("passed"))).count();
        System.out.println("DATABASE TESTS: "+(tests.results.size()-failed)+"/"+tests.results.size()+" passed; "+output);
        if (failed>0) System.exit(1);
    }
    private void reset() throws Exception {
        try (Connection c=config.open();Statement q=c.createStatement()) {
            q.execute("TRUNCATE placement,discrepancy,batch,delivery_item,delivery,product,storage_cell,client RESTART IDENTITY");
        }
        repository.save(new Warehouse(),codec.load(Path.of("data/warehouse.json")));
    }
    private ReceivingService service(Warehouse data) { return new ReceivingService(data,codec.getValidator()); }
    private DeliveryItem expected(String p,int n) { return new DeliveryItem(null,null,p,BigInteger.valueOf(n),null); }
    private DeliveryItem actual(String p,int n) { return new DeliveryItem(null,null,p,null,BigInteger.valueOf(n)); }
    private void equal(Object expected,Object actual) {
        if (!Objects.equals(expected,actual)) throw new AssertionError("Expected "+expected+", actual "+actual);
    }
    private void rejects(Check action) throws Exception {
        try { action.run(); } catch (IllegalArgumentException | IOException error) { return; }
        throw new AssertionError("Expected rejection");
    }
    private String snapshot() throws Exception { return codec.encode(repository.load()); }
    private void test(String id,String category,String input,String expected,Check action) throws Exception {
        reset();Map<String,Object> row=new LinkedHashMap<>();row.put("id",id);row.put("category",category);
        row.put("initial","db/seed.sql; перед каждым сценарием восстановлен исходный JSON КТ3");
        row.put("action",input);row.put("expected",expected);
        try { row.put("actual",action.run());row.put("passed",true); }
        catch (Exception | AssertionError error) { row.put("actual",error.toString());row.put("passed",false); }
        results.add(row);System.out.println(id+" "+row.get("passed")+" "+row.get("actual"));
    }
    private void receive(String id,List<DeliveryItem> items) throws Exception {
        Warehouse before=repository.load(),after=codec.copy(before);service(after).recordActualReceipt(id,items,date);repository.save(before,after);
    }
    private void accept(String id) throws Exception {
        Warehouse before=repository.load(),after=codec.copy(before);ReceivingService s=service(after);
        s.registerDiscrepancies(id,s.receiptDiscrepancies(id));
        Map<String,Batch> details=new LinkedHashMap<>();
        for (DeliveryItem i:s.deliveryItems(id)) if (i.getActualQuantity().signum()>0)
            details.put(i.getDeliveryItemId(),new Batch(null,i.getDeliveryItemId(),"TEST-"+i.getDeliveryItemId(),null,i.getActualQuantity()));
        s.acceptDelivery(id,details,true);repository.save(before,after);
    }
    private String place(String id) throws Exception {
        Warehouse before=repository.load(),after=codec.copy(before);ReceivingService s=service(after);
        StorageCell cell=s.selectForBatch(id).orElseThrow();String pid=s.newId(after.getPlacements(),Placement::getPlacementId,"PL");
        s.registerPlacement(new Placement(pid,id,cell.getCellId(),s.batchRemaining(id),date),null);repository.save(before,after);return pid;
    }
    private void run() throws Exception {
        test("T01","integration","Загрузить восемь коллекций из PostgreSQL","Полное совпадение с JSON КТ3",()->{
            equal(codec.encode(codec.load(Path.of("data/warehouse.json"))),snapshot());return "8 коллекций совпали, S001: остаток 10";});
        test("T02","positive","C001, 2026-12-09, P001:10; registerExpectedDelivery","D008 и I008 сохранены",()->{
            Warehouse b=repository.load(),a=codec.copy(b);Delivery d=service(a).registerExpectedDelivery("C001",date,List.of(expected("P001",10)));repository.save(b,a);
            Warehouse loaded=repository.load();equal("D008",d.getDeliveryId());equal(8,loaded.getDeliveries().size());equal(BigInteger.TEN,loaded.findDeliveryItem("I008").getExpectedQuantity());return "D008, I008, поставок 8";});
        test("T03","negative","Клиент UNKNOWN; registerExpectedDelivery","Отказ, БД без изменений",()->{
            String b=snapshot();Warehouse a=repository.load();rejects(()->{service(a).registerExpectedDelivery("UNKNOWN",date,List.of(expected("P001",1)));return "";});equal(b,snapshot());return "Клиент не найден; поставок 7";});
        test("T04","boundary","Ожидаемая поставка без позиций","Отказ, БД без изменений",()->{
            String b=snapshot();rejects(()->{service(repository.load()).registerExpectedDelivery("C001",date,List.of());return "";});equal(b,snapshot());return "Нужен список позиций; поставок 7";});
        test("T05","negative","Ожидаемое количество 0","Отказ",()->{
            String b=snapshot();rejects(()->{service(repository.load()).registerExpectedDelivery("C001",date,List.of(expected("P001",0)));return "";});equal(b,snapshot());return "Нулевое количество отклонено";});
        for (int n:new int[]{10,8,12}) {
            String id="T"+(n==10?"06":n==8?"07":"08");
            test(id,n==10?"positive":"boundary","D001: ожидание 10, факт "+n,"Разность "+(n-10)+"; запись факта",()->{
                receive("D001",List.of(actual("P001",n)));List<Map<String,Object>> r=service(repository.load()).receiptDiscrepancies("D001");
                equal(n==10?0:1,r.size());if (n!=10) equal(BigInteger.valueOf(n-10),r.getFirst().get("quantity_difference"));
                equal(BigInteger.valueOf(n),repository.load().findDeliveryItem("I001").getActualQuantity());return codec.encode(r);});
        }
        test("T09","boundary","D004: P001:10 и незаявленный P002:3","Позиция I008 с ожиданием 0; неожиданный товар +3",()->{
            receive("D004",List.of(actual("P001",10),actual("P002",3)));Warehouse a=repository.load();
            equal(BigInteger.ZERO,a.findDeliveryItem("I008").getExpectedQuantity());List<Map<String,Object>> r=service(a).receiptDiscrepancies("D004");
            equal("неожиданный товар",r.getFirst().get("discrepancy_type"));equal(BigInteger.valueOf(3),r.getFirst().get("quantity_difference"));return codec.encode(r);});
        test("T10","boundary","D001: пустой факт; два пустых списка алгоритма","Недостача -10; для двух пустых списков []",()->{
            receive("D001",List.of());var r=service(repository.load()).receiptDiscrepancies("D001");equal(BigInteger.TEN.negate(),r.getFirst().get("quantity_difference"));
            equal(List.of(),new DeliveryComparator().compareDeliveryItems(List.of(),List.of()));return "D001: недостача -10; compare([],[]): []";});
        test("T11","negative","Повторно recordActualReceipt D001","Отказ, прежний факт 10",()->{
            receive("D001",List.of(actual("P001",10)));String b=snapshot();rejects(()->{receive("D001",List.of(actual("P001",8)));return "";});equal(b,snapshot());return "Повторный ввод факта запрещён; actual_quantity=10";});
        test("T12","positive","D001: факт 8; registerDiscrepancies","R002, недостача -2, требует согласования",()->{
            receive("D001",List.of(actual("P001",8)));Warehouse b=repository.load(),a=codec.copy(b);ReceivingService s=service(a);s.registerDiscrepancies("D001",s.receiptDiscrepancies("D001"));repository.save(b,a);
            equal(BigInteger.valueOf(-2),repository.load().findDiscrepancy("R002").getQuantityDifference());equal("требует согласования",repository.load().findDelivery("D001").getStatus());return "R002: -2; статус требует согласования";});
        test("T13","negative","D001: факт 8; вручную передать [] расхождений","Отказ, БД без изменений",()->{
            receive("D001",List.of(actual("P001",8)));String b=snapshot();rejects(()->{service(repository.load()).registerDiscrepancies("D001",List.of());return "";});equal(b,snapshot());return "Неполные расхождения отклонены";});
        test("T14","positive","D001: факт 10; качество, description=Повреждена упаковка","Разность качества 0; описание сохранено",()->{
            receive("D001",List.of(actual("P001",10)));Warehouse b=repository.load(),a=codec.copy(b);
            service(a).registerDiscrepancies("D001",List.of(Map.of("product_id","P001","discrepancy_type","качество","quantity_difference",BigInteger.ZERO,"description","Повреждена упаковка")));repository.save(b,a);
            Discrepancy r=repository.load().findDiscrepancy("R002");equal(BigInteger.ZERO,r.getQuantityDifference());equal("Повреждена упаковка",r.getDescription());return "R002: качество, 0, Повреждена упаковка";});
        test("T15","positive","D007: повторная регистрация расхождений после появления R002","Порядок списков сохранён, повторов нет",()->{
            receive("D001",List.of(actual("P001",8)));accept("D001");Warehouse b=repository.load(),a=codec.copy(b);ReceivingService s=service(a);s.registerDiscrepancies("D007",s.receiptDiscrepancies("D007"));repository.save(b,a);equal(codec.encode(a),snapshot());return "2 расхождения, порядок совпал";});
        test("T16","boundary","P001, quantity=10; остаток S001=10","Best fit S001, остаток 0; БД не изменена",()->{
            String b=snapshot();Warehouse a=repository.load();equal("S001",new StorageSelector().selectStorageCell(a.findProduct("P001"),BigInteger.TEN,a.getStorageCells()).orElseThrow().getCellId());equal(b,snapshot());return "S001; остаток после размещения 0";});
        test("T17","negative","P004:5, свободных морозильных ячеек нет","Optional.empty; без изменений",()->{
            String b=snapshot();Warehouse a=repository.load();equal(Optional.empty(),new StorageSelector().selectStorageCell(a.findProduct("P004"),BigInteger.valueOf(5),a.getStorageCells()));equal(b,snapshot());return "Подходящей ячейки нет";});
        test("T18","boundary","Две одинаковые ячейки, первая Z-FIRST, вторая A-SECOND","Выбрана первая по sort_order, не по ID",()->{
            Warehouse b=repository.load(),a=codec.copy(b);a.add(new StorageCell("Z-FIRST","C",BigInteger.valueOf(5),BigInteger.valueOf(5),"заморозка","доступна"));a.add(new StorageCell("A-SECOND","C",BigInteger.valueOf(5),BigInteger.valueOf(5),"заморозка","доступна"));repository.save(b,a);
            Warehouse r=repository.load();equal("Z-FIRST",new StorageSelector().selectStorageCell(r.findProduct("P004"),BigInteger.valueOf(5),r.getStorageCells()).orElseThrow().getCellId());return "Z-FIRST";});
        test("T19","negative","Несовместимые режим, зона, заблокированная ячейка и недостаточная вместимость","Все четыре кандидата отклонены",()->{
            Product p=repository.load().findProduct("P001");List<StorageCell> cells=List.of(new StorageCell("a","A",BigInteger.TEN,BigInteger.TEN,"охлаждение","доступна"),new StorageCell("b","B",BigInteger.TEN,BigInteger.TEN,"сухое","доступна"),new StorageCell("c","A",BigInteger.TEN,BigInteger.TEN,"сухое","заблокирована"),new StorageCell("d","A",BigInteger.ONE,BigInteger.ONE,"сухое","доступна"));
            equal(Optional.empty(),new StorageSelector().selectStorageCell(p,BigInteger.TEN,cells));return "4 кандидата отклонены";});
        test("T20","integration","D001: факт 10, приёмка, партия B002, размещение PL002","D001 размещена; S001 свободно 0; PL002=10 после нового подключения",()->{
            receive("D001",List.of(actual("P001",10)));accept("D001");equal("PL002",place("B002"));Warehouse r=new JdbcWarehouseRepository(config,codec).load();
            equal("размещена",r.findDelivery("D001").getStatus());equal(BigInteger.ZERO,r.findStorageCell("S001").getAvailableCapacity());equal(BigInteger.TEN,r.findPlacement("PL002").getQuantity());
            try (Connection c=config.open();Statement q=c.createStatement();ResultSet rs=q.executeQuery("SELECT quantity FROM placement WHERE placement_id='PL002'")) { rs.next();equal(BigInteger.TEN,rs.getBigDecimal(1).toBigIntegerExact()); }
            return "D001=размещена; S001=0; PL002=10, подтверждено SQL и новым подключением";});
        test("T21","negative","Повторно разместить B002","Отказ; PL002 остаётся единственной новой записью",()->{
            receive("D001",List.of(actual("P001",10)));accept("D001");place("B002");String b=snapshot();rejects(()->place("B002"));equal(b,snapshot());return "Партия уже размещена; размещений 2";});
        test("T22","negative","Кандидат с противоречивым available_capacity S001=999","Отказ до SQL, БД прежняя",()->{
            String b=snapshot();Warehouse original=repository.load();String broken=codec.encode(original).replace("\"available_capacity\": 10","\"available_capacity\": 999");rejects(()->{codec.decode(broken);return "";});equal(b,snapshot());return "Производная вместимость не согласована; БД прежняя";});
        test("T23","integration","Добавить C002 и товар P005 с повторным SKU DRY-001","SQLState 23505; откат в том числе C002",()->{
            String before=snapshot();Warehouse b=repository.load(),a=codec.copy(b);a.add(new Client("C002","Клиент","example.org"));a.add(new Product("P005","Товар","DRY-001","сухое",null));
            try { repository.save(b,a);throw new AssertionError("Expected unique failure"); } catch (IOException error) { if (!error.getMessage().contains("23505")) throw error; }
            equal(before,snapshot());return "23505; C002 и P005 отсутствуют, все таблицы прежние";});
        test("T24","integration","Два снимка; первый сохраняет D008, второй ожидает старое состояние","Вторая запись отклонена, чужие изменения сохранены",()->{
            Warehouse b=repository.load(),a=codec.copy(b),stale=codec.copy(b);service(a).registerExpectedDelivery("C001",date,List.of(expected("P001",1)));repository.save(b,a);
            service(stale).registerExpectedDelivery("C001",date,List.of(expected("P002",1)));rejects(()->{repository.save(b,stale);return "";});equal(codec.encode(a),snapshot());return "Устаревший снимок отклонён; D008 содержит P001";});
        test("T25","integration","Два потока одновременно сохраняют разные D008 из одного снимка","Ровно один COMMIT; второй отклонён; поставок 8",()->{
            Warehouse b=repository.load();ExecutorService pool=Executors.newFixedThreadPool(2);
            try {
                CountDownLatch start=new CountDownLatch(1);List<Future<Boolean>> futures=new ArrayList<>();
                for (String p:List.of("P001","P002")) futures.add(pool.submit(()->{Warehouse a=codec.copy(b);service(a).registerExpectedDelivery("C001",date,List.of(expected(p,1)));start.await();try { repository.save(b,a);return true; } catch (IllegalArgumentException error) { return false; }}));
                start.countDown();int successes=0;for (Future<Boolean> f:futures) if (f.get(15,TimeUnit.SECONDS)) successes++;
                equal(1,successes);equal(8,repository.load().getDeliveries().size());return "1 COMMIT, 1 отказ; поставок 8";
            } finally { pool.shutdownNow(); }
        });
        test("T26","negative","SQL INSERT delivery с неизвестным клиентом","SQLState 23503; БД прежняя",()->sqlReject("INSERT INTO delivery(delivery_id,client_id,expected_date,status) VALUES ('DX','UNKNOWN','2026-12-09','ожидается')","23503"));
        test("T27","negative","SQL UPDATE expected_quantity=-1","SQLState 23514; БД прежняя",()->sqlReject("UPDATE delivery_item SET expected_quantity=-1 WHERE delivery_item_id='I001'","23514"));
        test("T28","boundary","SQL UPDATE expected_quantity=1.5","SQLState 23514; дробь не округляется",()->sqlReject("UPDATE delivery_item SET expected_quantity=1.5 WHERE delivery_item_id='I001'","23514"));
        test("T29","integration","SQL: сначала допустимый C002, затем capacity S001=1 при занятых 2","Ошибка при COMMIT; обе записи отменены",()->sqlReject("INSERT INTO client(client_id,name,contact_info) VALUES ('C002','Клиент','example.org'); UPDATE storage_cell SET capacity=1 WHERE cell_id='S001'","23514"));
        test("T30","negative","SQL DELETE клиента C001 с поставками","SQLState 23001; каскадного удаления нет",()->sqlReject("DELETE FROM client WHERE client_id='C001'","23001"));
        test("T31","negative","SQL изменить actual_quantity I007 так, чтобы недостача стала излишком","SQLState 23514; тип расхождения сохранён",()->sqlReject("UPDATE delivery_item SET actual_quantity=5 WHERE delivery_item_id='I007'","23514"));
        test("T32","negative","SQL изменить зону S001 при существующем размещении","SQLState 23514; зона прежняя",()->sqlReject("UPDATE storage_cell SET zone='B' WHERE cell_id='S001'","23514"));
        test("T33","boundary","SQL: новая поставка без позиции до COMMIT","SQLState 23514; поставок 7",()->sqlReject("INSERT INTO delivery(delivery_id,client_id,expected_date,status) VALUES ('DX','C001','2026-12-09','ожидается')","23514"));
        test("T34","negative","Качественное отклонение с пустым описанием","Отказ, БД прежняя",()->{
            receive("D001",List.of(actual("P001",10)));String b=snapshot();rejects(()->{service(repository.load()).registerDiscrepancies("D001",List.of(Map.of("product_id","P001","discrepancy_type","качество","quantity_difference",BigInteger.ZERO,"description","")));return "";});equal(b,snapshot());return "Пустое описание отклонено";});
        test("T35","negative","SQL quantity='NaN'","SQLState 23514; NaN отклонён",()->sqlReject("UPDATE batch SET quantity='NaN' WHERE batch_id='B001'","23514"));
        test("T36","boundary","SQL дата с годом 10000","SQLState 23514; дата отклонена",()->sqlReject("UPDATE delivery SET expected_date=DATE '10000-01-01' WHERE delivery_id='D001'","23514"));
        test("T37","concurrency","Два снимка REPEATABLE READ до записи в S001","Обе записи отклонены 0A000, остаток 10",()->{
            setupBatches();String before=snapshot();
            try (Connection a=config.open();Connection b=config.open()) {
                for (Connection c:List.of(a,b)) { c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);c.setAutoCommit(false);equal("10",value(c,"SELECT available_capacity FROM storage_cell_state WHERE cell_id='S001'")); }
                for (Connection c:List.of(a,b)) {
                    boolean rejected=false;
                    try { execute(c,placementSql(c==a?"PA":"PB",c==a?"B002":"B003",6));c.commit(); }
                    catch (SQLException e) { equal("0A000",e.getSQLState());c.rollback();rejected=true; }
                    equal(true,rejected);
                }
            }
            equal(before,snapshot());return "2 отказа 0A000, S001=10, полное состояние прежнее";});
        test("T38","concurrency","Два READ COMMITTED, оба сначала видят 10, затем размещают по 6","Первый COMMIT, второй 23514, остаток 4",()->{
            setupBatches();
            try (Connection a=config.open();Connection b=config.open()) {
                for (Connection c:List.of(a,b)) { c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);c.setAutoCommit(false);equal("10",value(c,"SELECT available_capacity FROM storage_cell_state WHERE cell_id='S001'")); }
                execute(a,placementSql("PA","B002",6));a.commit();String afterFirst=snapshot();boolean rejected=false;
                try { execute(b,placementSql("PB","B003",6));b.commit(); }
                catch (SQLException e) { equal("23514",e.getSQLState());b.rollback();rejected=true; }
                equal(true,rejected);equal(afterFirst,snapshot());
            }
            equal(BigInteger.valueOf(4),repository.load().findStorageCell("S001").getAvailableCapacity());
            return "1 COMMIT, 1 отказ 23514, S001=4, вторая запись полностью отменена";});
        test("T39","negative","SQL INSERT в заблокированную S003","23514, БД прежняя",()->{
            setupBatches();return sqlReject(placementSql("P_BLOCK","B002",10).replace("'S001'","'S003'"),"23514");});
        test("T40","negative","SQL переместить PL001 в заблокированную S003","23514, БД прежняя",()->
            sqlReject("UPDATE placement SET cell_id='S003' WHERE placement_id='PL001'","23514"));
        test("T41","negative","Блокировать занятую S001, затем изменить PL001.quantity","23514, прежнее размещение сохранено",()->{
            blockOccupiedCell();return sqlReject("UPDATE placement SET quantity=1 WHERE placement_id='PL001'","23514");});
        test("T42","integration","Заблокировать занятую S001, сохранить новую поставку через JDBC","Историческое PL001 сохранено, новая поставка добавлена",()->{
            blockOccupiedCell();Warehouse before=repository.load(),after=codec.copy(before);
            service(after).registerExpectedDelivery("C001",date,List.of(expected("P001",1)));repository.save(before,after);
            equal(codec.encode(after),snapshot());equal("заблокирована",repository.load().findStorageCell("S001").getStatus());
            equal(BigInteger.valueOf(2),repository.load().findPlacement("PL001").getQuantity());return "S001 заблокирована, PL001=2, D008 сохранена без изменения истории";});
        test("T43","positive","Блокировать S001, исправить только дату прежнего PL001","Изменение даты допустимо, количество и ячейка прежние",()->{
            blockOccupiedCell();try (Connection c=config.open()) { execute(c,"UPDATE placement SET placement_date='2026-10-28' WHERE placement_id='PL001'"); }
            Warehouse data=repository.load();equal(LocalDate.of(2026,10,28),data.findPlacement("PL001").getPlacementDate());
            equal(BigInteger.valueOf(2),data.findPlacement("PL001").getQuantity());equal("S001",data.findPlacement("PL001").getCellId());return "Дата исправлена, S001 и количество 2 сохранены";});
        test("T44","negative","UPSERT изменяет количество PL001 в заблокированной S001","23514, БД прежняя",()->{
            blockOccupiedCell();return sqlReject("INSERT INTO placement(placement_id,batch_id,cell_id,quantity,placement_date) VALUES ('PL001','B001','S001',1,'2026-10-27') ON CONFLICT(placement_id) DO UPDATE SET quantity=EXCLUDED.quantity","23514");});
        // Leave the dedicated test database in the documented seed state.
        reset();
    }
    private void execute(Connection c,String sql) throws SQLException {
        try (Statement q=c.createStatement()) { q.execute(sql); }
    }
    private String value(Connection c,String sql) throws SQLException {
        try (Statement q=c.createStatement();ResultSet r=q.executeQuery(sql)) { if (!r.next()) throw new AssertionError("Missing SQL result");return r.getString(1); }
    }
    private String placementSql(String id,String batch,int quantity) {
        // Only fixed internal test identifiers, never user input.
        return "INSERT INTO placement(placement_id,batch_id,cell_id,quantity,placement_date) VALUES ('"+id+"','"+batch+"','S001',"+quantity+",'2026-12-09')";
    }
    private void setupBatches() throws Exception {
        receive("D001",List.of(actual("P001",10)));accept("D001");
        receive("D002",List.of(actual("P001",10)));accept("D002");
    }
    private void blockOccupiedCell() throws Exception {
        try (Connection c=config.open()) { execute(c,"UPDATE storage_cell SET status='заблокирована' WHERE cell_id='S001'"); }
        Warehouse data=repository.load();equal("заблокирована",data.findStorageCell("S001").getStatus());
        equal(BigInteger.valueOf(2),data.findPlacement("PL001").getQuantity());
    }
    private String sqlReject(String sql,String state) throws Exception {
        String before=snapshot();boolean rejected=false;
        try (Connection c=config.open();Statement q=c.createStatement()) {
            c.setAutoCommit(false);
            try { q.execute(sql);c.commit(); }
            catch (SQLException error) { equal(state,error.getSQLState());c.rollback();rejected=true; }
        }
        equal(true,rejected);equal(before,snapshot());return "SQLState "+state+"; полное состояние БД не изменилось";
    }
}
