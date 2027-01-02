package com.benjagest.backend.backup;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * BACKUP-LOCAL — backup semanal de la BD y los PDFs de facturas.
 *
 * <p>Decisiones Benjamin 2026-06-12: cron lunes 03:00, ruta default
 * {@code {userHome}/BENJAGEST-backup/}, incluye dump SQL + carpeta
 * {@code benjagest-facturas}, rotación de 12 archivos (3 meses
 * semanales).
 *
 * <p>El dump SQL se genera vía JDBC (no requiere {@code mysqldump} en
 * PATH): SHOW TABLES + SHOW CREATE TABLE + SELECT * → INSERT statements.
 * Para BD pequeña-media (BENJAGEST típica) tarda segundos.
 */
@Service
public class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final int ROTATION_KEEP = 12;
    /**
     * BACKUP-FALTAN — marca en el nombre de una copia a la que le falta alguna
     * carpeta de facturas. Va en el fichero (y no en memoria) para que se vea en
     * la lista y para que el reintento siga tras reiniciar el equipo.
     */
    static final String INCOMPLETE = "-incompleta";
    private static final String PART = ".part";
    /** Con un intento cada 15 minutos: avisar tras una hora sin encontrarla. */
    static final int ATTEMPTS_BEFORE_ALERT = 4;
    private int failedAttempts;

    private final DataSource dataSource;
    private final Path backupDir;
    private final Path facturasDir;

    public BackupService(DataSource dataSource,
                          @Value("${benjagest.backup.dir:}") String backupDirCfg,
                          @Value("${benjagest.invoices.storage-root:}") String facturasCfg) {
        this.dataSource = dataSource;
        this.backupDir = Paths.get(
                backupDirCfg == null || backupDirCfg.isBlank()
                        ? com.benjagest.backend.config.BenjagestHome.resolve("backup").toString()
                        : backupDirCfg);
        this.facturasDir = Paths.get(
                facturasCfg == null || facturasCfg.isBlank()
                        ? com.benjagest.backend.config.BenjagestHome.resolve("facturas").toString()
                        : facturasCfg);
    }

    /**
     * SUPERV — se inyecta por setter y no por constructor a proposito: el
     * constructor de este servicio lo usan tests y arranques que no tienen por
     * que montar la supervision, y añadir un parametro obligatorio los
     * romperia. Si no hay supervisor, el backup funciona igual que siempre.
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.benjagest.backend.supervision.JobSupervisor supervisor;

    private void supervise(String status, String message, long ms) {
        if (supervisor == null) return;
        supervisor.record(com.benjagest.backend.supervision.SupervisedJob.BACKUP,
                null, status, message, ms);
    }

    /** Lunes 03:00 (cron Spring: sec min hora dia-mes mes dia-semana). */
    @Scheduled(cron = "0 0 3 * * MON")
    public void runScheduled() {
        long t0 = System.currentTimeMillis();
        try {
            // SUPERV — la copia es lo unico irrecuperable: si falla y nadie se
            // entera, el daño se descubre el dia que hace falta la copia.
            // Si sale incompleta no se apunta nada aun: retryIfIncomplete()
            // sigue intentandolo y avisa si no lo consigue.
            if (run().complete()) supervise("OK", null, System.currentTimeMillis() - t0);
        } catch (Exception ex) {
            log.warn("BACKUP-LOCAL: fallo en backup semanal", ex);
            supervise("ERROR", ex.getClass().getSimpleName()
                    + (ex.getMessage() == null ? "" : ": " + ex.getMessage()),
                    System.currentTimeMillis() - t0);
        }
    }

    /**
     * Al arrancar el backend: si el último backup tiene más de 7 días (o no
     * existe), lanza uno en segundo plano para no bloquear el arranque.
     * Cubre el caso habitual: el PC estaba apagado el lunes a las 3:00.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void runOnStartupIfStale() {
        Thread.ofVirtual().name("backup-startup").start(() -> {
            try {
                List<BackupInfo> existing = list();
                if (!existing.isEmpty()) {
                    // El último backup es el primero de la lista (más reciente)
                    String lastModified = existing.get(0).lastModified();
                    if (lastModified != null) {
                        java.time.Instant last = java.time.Instant.parse(lastModified);
                        long daysSince = java.time.Duration.between(last, java.time.Instant.now()).toDays();
                        if (daysSince < 7 && isIncomplete(existing.get(0).filename())) {
                            log.info("BACKUP-LOCAL: la ultima copia esta incompleta, se reintentara");
                            return;
                        }
                        if (daysSince < 7) {
                            log.info("BACKUP-LOCAL: backup reciente ({} días), no se lanza al arrancar", daysSince);
                            // SKIPPED, no OK: corrio y decidio no hacer nada. Marcarlo
                            // como exito dejaria a la vigilancia por ausencia ciega
                            // (cada arranque "renovaria" el ultimo OK sin haber copia).
                            supervise("SKIPPED", "Backup reciente (" + daysSince + " dias)", 0);
                            return;
                        }
                    }
                }
                log.info("BACKUP-LOCAL: backup vencido o inexistente, lanzando al arrancar...");
                long t0 = System.currentTimeMillis();
                if (run().complete()) {
                    supervise("OK", "Backup de arranque", System.currentTimeMillis() - t0);
                }
            } catch (Exception ex) {
                log.warn("BACKUP-LOCAL: fallo en backup de arranque", ex);
                supervise("ERROR", ex.getClass().getSimpleName()
                        + (ex.getMessage() == null ? "" : ": " + ex.getMessage()), 0);
            }
        });
    }

    /**
     * BACKUP-FALTAN — si a la última copia le faltan facturas, mira cada 15
     * minutos si su carpeta ya está disponible y entonces la rehace entera.
     *
     * <p>Caso real (21 y 29-dic-2026): la copia salta en cuanto despierta el
     * equipo y la carpeta de Google Drive todavía no está. Se hacía sin las 80
     * facturas y se daba por buena. Se avisa al cabo de una hora, y no antes,
     * porque lo normal es que la carpeta aparezca enseguida.
     */
    @Scheduled(initialDelayString = "${benjagest.backup.retry.initial-ms:300000}",
            fixedDelayString = "${benjagest.backup.retry.every-ms:900000}")
    public synchronized void retryIfIncomplete() {
        try {
            List<BackupInfo> existing = list();
            if (existing.isEmpty() || !isIncomplete(existing.get(0).filename())) {
                failedAttempts = 0;
                return;
            }
            List<String> missing = new ArrayList<>();
            for (CustomRoot root : customRoots()) {
                if (!Files.isDirectory(root.path())) missing.add(root.path().toString());
            }
            if (missing.isEmpty()) {
                long t0 = System.currentTimeMillis();
                BackupResult result = run();
                if (result.complete()) {
                    supervise("OK", "Copia completada en un reintento", System.currentTimeMillis() - t0);
                    return;
                }
                missing = result.missingFolders();
            }
            failedAttempts++;
            log.warn("BACKUP-LOCAL: copia incompleta, intento {} sin encontrar {}", failedAttempts, missing);
            if (failedAttempts == ATTEMPTS_BEFORE_ALERT) {
                // El aviso de la campana admite 1000 caracteres: con rutas muy
                // largas no cabria y se perderia sin que nadie lo supiera.
                String folders = String.join(", ", missing);
                if (folders.length() > 400) folders = folders.substring(0, 400) + "...";
                supervise("ERROR", "la copia se ha guardado sin las facturas de "
                        + folders
                        + ", porque no se puede leer esa carpeta. Comprueba que existe y, si esta en la nube"
                        + " (Google Drive, OneDrive, iCloud), que el programa esta abierto."
                        + " BENJAGEST lo vuelve a intentar cada 15 minutos", 0);
            }
        } catch (Exception ex) {
            log.warn("BACKUP-LOCAL: fallo reintentando la copia incompleta", ex);
        }
    }

    /** Copia pedida a mano desde la UI: si sale entera, resuelve el aviso pendiente. */
    public BackupResult runManual() throws IOException {
        long t0 = System.currentTimeMillis();
        BackupResult result = run();
        if (result.complete()) supervise("OK", "Copia manual", System.currentTimeMillis() - t0);
        return result;
    }

    /** Copia generada y carpetas de facturas que no se pudieron incluir. */
    public record BackupResult(Path file, List<String> missingFolders) {
        public boolean complete() { return missingFolders.isEmpty(); }
    }

    static boolean isIncomplete(String filename) {
        return filename.contains(INCOMPLETE);
    }

    /**
     * Genera la copia. Se escribe con nombre provisional y solo al terminar
     * recibe el definitivo: una copia a medias no puede pasar por buena.
     */
    public synchronized BackupResult run() throws IOException {
        Files.createDirectories(backupDir);
        String stamp = LocalDate.now().format(STAMP);
        List<BackupInfo> previous = list();
        Path part = backupDir.resolve(stamp + ".zip" + PART);
        List<String> missing = new ArrayList<>();
        Path zip;
        log.info("BACKUP-LOCAL: generando copia {}", stamp);
        try {
            try (OutputStream fos = Files.newOutputStream(part);
                 ZipOutputStream zos = new ZipOutputStream(fos)) {
                // 1) Dump SQL
                zos.putNextEntry(new ZipEntry("benjagest-" + stamp + ".sql"));
                try (BufferedWriter w = new BufferedWriter(
                        new OutputStreamWriter(zos, StandardCharsets.UTF_8) {
                            @Override public void close() throws IOException { /* no cerrar zip */ }
                        })) {
                    writeSqlDump(w);
                    w.flush();
                }
                zos.closeEntry();
                // 2) Carpeta facturas si existe
                if (Files.isDirectory(facturasDir)) {
                    addDirectoryToZip(facturasDir, "facturas/", zos);
                }
                // 3) Carpetas invoice_storage_root personalizadas de cada empresa
                //    (pueden estar fuera de facturasDir, p.ej. Google Drive o NAS)
                addCustomInvoiceRoots(zos, missing);
            }
            zip = freeName(stamp + (missing.isEmpty() ? "" : INCOMPLETE));
            Files.move(part, zip);
        } finally {
            Files.deleteIfExists(part);
        }
        // La copia entera sustituye a la incompleta que se estaba reintentando.
        if (missing.isEmpty() && !previous.isEmpty() && isIncomplete(previous.get(0).filename())) {
            Files.deleteIfExists(Paths.get(previous.get(0).fullPath()));
        }
        rotate();
        if (missing.isEmpty()) {
            log.info("BACKUP-LOCAL: backup completado {}", zip);
        } else {
            log.warn("BACKUP-LOCAL: backup INCOMPLETO {} — faltan {}", zip, missing);
        }
        return new BackupResult(zip, List.copyOf(missing));
    }

    /** Si ya existe del mismo día (re-ejecución), sufijo con índice. */
    private Path freeName(String base) {
        Path zip = backupDir.resolve(base + ".zip");
        for (int suffix = 1; Files.exists(zip); suffix++) {
            zip = backupDir.resolve(base + "-" + suffix + ".zip");
        }
        return zip;
    }

    /**
     * Borra TODOS los ficheros en disco de una empresa ({root}/{companyId}).
     * Primitivo reutilizable para cuando se elimine/purgue una empresa: así
     * sus PDFs/logos no quedan huérfanos (causa de basura en los backups).
     * Seguridad: solo acepta un UUID y verifica que la ruta resuelta cae
     * DENTRO de la carpeta de ficheros (no traversal con ..).
     */
    public void deleteCompanyFiles(String companyId) throws IOException {
        if (companyId == null || !companyId.matches("[0-9a-fA-F-]{36}")) return;
        Path dir = facturasDir.resolve(companyId).normalize();
        if (!dir.startsWith(facturasDir.normalize())) return;
        if (Files.isDirectory(dir)) {
            deleteRecursively(dir);
            log.info("BACKUP-LOCAL: borrados ficheros de empresa {}", companyId);
        }
    }

    /**
     * Purga las carpetas de empresa en disco cuyo id ya NO existe en la BD
     * (huérfanas, p. ej. empresas de prueba purgadas). Seguro: nunca toca una
     * empresa que siga en la tabla {@code companies}. Devuelve cuántas borró.
     */
    public int purgeOrphanedCompanyFiles() throws IOException {
        if (!Files.isDirectory(facturasDir)) return 0;
        java.util.Set<String> alive = new java.util.HashSet<>();
        try (var conn = dataSource.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT id FROM companies")) {
            while (rs.next()) alive.add(rs.getString(1));
        } catch (java.sql.SQLException ex) {
            throw new IOException("No se pudieron leer las empresas vivas", ex);
        }
        int deleted = 0;
        try (var stream = Files.list(facturasDir)) {
            for (Path dir : (Iterable<Path>) stream::iterator) {
                if (!Files.isDirectory(dir)) continue;
                String name = dir.getFileName().toString();
                if (!alive.contains(name)) {
                    deleteRecursively(dir);
                    deleted++;
                    log.info("BACKUP-LOCAL: purgada carpeta huerfana {}", name);
                }
            }
        }
        return deleted;
    }

    private void deleteRecursively(Path dir) throws IOException {
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(p -> {
                        try { Files.deleteIfExists(p); }
                        catch (IOException ex) { log.warn("BACKUP-LOCAL: no se pudo borrar {}", p); }
                    });
        }
    }

    /** Lista los backups existentes ordenados de más reciente a más antiguo. */
    public List<BackupInfo> list() throws IOException {
        if (!Files.isDirectory(backupDir)) return List.of();
        try (var stream = Files.list(backupDir)) {
            return stream.filter(p -> p.toString().endsWith(".zip"))
                    .sorted(Comparator.comparing((Path p) -> {
                        try { return Files.getLastModifiedTime(p); }
                        catch (IOException ex) { return null; }
                    }).reversed())
                    .map(p -> {
                        try {
                            return new BackupInfo(
                                    p.getFileName().toString(),
                                    p.toAbsolutePath().toString(),
                                    Files.size(p),
                                    Files.getLastModifiedTime(p).toInstant().toString());
                        } catch (IOException ex) {
                            return new BackupInfo(p.getFileName().toString(),
                                    p.toAbsolutePath().toString(), 0, null);
                        }
                    })
                    .toList();
        }
    }

    /**
     * Conserva las últimas 12 completas y, aparte, las últimas 12 incompletas:
     * las incompletas nunca empujan fuera a las que sí llevan las facturas.
     */
    private void rotate() throws IOException {
        List<BackupInfo> all = list();
        for (boolean incomplete : new boolean[] {false, true}) {
            all.stream()
                    .filter(b -> isIncomplete(b.filename()) == incomplete)
                    .skip(ROTATION_KEEP)
                    .forEach(b -> {
                        try { Files.deleteIfExists(Paths.get(b.fullPath())); }
                        catch (IOException ex) { log.warn("BACKUP-LOCAL: no se pudo borrar {}", b.filename()); }
                    });
        }
    }

    private void writeSqlDump(BufferedWriter w) throws IOException {
        w.write("-- BENJAGEST backup " + LocalDate.now() + "\n");
        w.write("-- Generado por BackupService (JDBC dump)\n");
        w.write("SET FOREIGN_KEY_CHECKS = 0;\n\n");
        try (var conn = dataSource.getConnection();
             Statement st = conn.createStatement()) {
            List<String> tables = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("SHOW TABLES")) {
                while (rs.next()) tables.add(rs.getString(1));
            }
            for (String table : tables) {
                if ("flyway_schema_history".equalsIgnoreCase(table)) continue;
                w.write("-- ----- " + table + " -----\n");
                w.write("DROP TABLE IF EXISTS `" + table + "`;\n");
                try (Statement st2 = conn.createStatement();
                     ResultSet rs = st2.executeQuery("SHOW CREATE TABLE `" + table + "`")) {
                    if (rs.next()) {
                        w.write(rs.getString(2));
                        w.write(";\n\n");
                    }
                }
                dumpTableData(conn, table, w);
                w.write("\n");
            }
            w.write("SET FOREIGN_KEY_CHECKS = 1;\n");
        } catch (java.sql.SQLException ex) {
            throw new IOException("Error generando dump SQL", ex);
        }
    }

    private void dumpTableData(java.sql.Connection conn, String table, BufferedWriter w)
            throws java.sql.SQLException, IOException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM `" + table + "`")) {
            ResultSetMetaData meta = rs.getMetaData();
            int cols = meta.getColumnCount();
            StringBuilder colList = new StringBuilder();
            for (int i = 1; i <= cols; i++) {
                if (i > 1) colList.append(", ");
                colList.append("`").append(meta.getColumnName(i)).append("`");
            }
            boolean first = true;
            int batched = 0;
            StringBuilder buf = new StringBuilder();
            while (rs.next()) {
                if (first) {
                    buf.append("INSERT INTO `").append(table).append("` (")
                            .append(colList).append(") VALUES\n");
                    first = false;
                } else {
                    buf.append(",\n");
                }
                buf.append("(");
                for (int i = 1; i <= cols; i++) {
                    if (i > 1) buf.append(", ");
                    Object v = rs.getObject(i);
                    buf.append(sqlLiteral(v));
                }
                buf.append(")");
                batched++;
                if (batched >= 200) {
                    buf.append(";\n");
                    w.write(buf.toString());
                    buf.setLength(0);
                    first = true;
                    batched = 0;
                }
            }
            if (batched > 0) {
                buf.append(";\n");
                w.write(buf.toString());
            }
        }
    }

    private static String sqlLiteral(Object v) {
        if (v == null) return "NULL";
        if (v instanceof Number n) return n.toString();
        if (v instanceof Boolean b) return b ? "1" : "0";
        if (v instanceof byte[] b) {
            StringBuilder hex = new StringBuilder("0x");
            for (byte by : b) hex.append(String.format("%02x", by));
            return hex.toString();
        }
        String s = v.toString();
        return "'" + s.replace("\\", "\\\\").replace("'", "''")
                .replace("\n", "\\n").replace("\r", "\\r") + "'";
    }

    /**
     * Para cada empresa con un invoice_storage_root propio (distinto de
     * facturasDir), añade sus PDFs al zip bajo
     * "facturas-custom/{companyId}/…". Así los backups capturan facturas
     * almacenadas en Google Drive, NAS u otras rutas externas.
     */
    private void addCustomInvoiceRoots(ZipOutputStream zos, List<String> missing) throws IOException {
        for (CustomRoot root : customRoots()) {
            if (!Files.isDirectory(root.path())) {
                log.warn("BACKUP-LOCAL: invoice_storage_root no encontrado para empresa {}: {}",
                        root.companyId(), root.path());
                missing.add(root.path().toString());
                continue;
            }
            log.info("BACKUP-LOCAL: añadiendo carpeta personalizada de empresa {} → {}",
                    root.companyId(), root.path());
            try {
                addDirectoryToZip(root.path(), "facturas-custom/" + root.companyId() + "/", zos);
            } catch (IOException | java.io.UncheckedIOException ex) {
                log.warn("BACKUP-LOCAL: no se pudo leer entera la carpeta {}", root.path(), ex);
                missing.add(root.path().toString());
            }
        }
    }

    private record CustomRoot(String companyId, Path path) {}

    /** Carpetas de facturas que cada empresa tiene fuera de {@code facturasDir}. */
    private List<CustomRoot> customRoots() throws IOException {
        List<CustomRoot> roots = new ArrayList<>();
        try (var conn = dataSource.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT id, invoice_storage_root FROM companies" +
                     " WHERE invoice_storage_root IS NOT NULL AND invoice_storage_root <> ''")) {
            while (rs.next()) {
                Path path = Paths.get(rs.getString(2)).normalize();
                // Si la ruta ya está dentro de facturasDir la cubrimos en el paso 2
                if (!path.startsWith(facturasDir.normalize())) {
                    roots.add(new CustomRoot(rs.getString(1), path));
                }
            }
        } catch (java.sql.SQLException ex) {
            throw new IOException("No se pudieron leer las carpetas de facturas", ex);
        }
        return roots;
    }

    private void addDirectoryToZip(Path root, String prefix, ZipOutputStream zos) throws IOException {
        try (var walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                if (Files.isDirectory(p)) continue;
                String entry = prefix + root.relativize(p).toString().replace('\\', '/');
                zos.putNextEntry(new ZipEntry(entry));
                Files.copy(p, zos);
                zos.closeEntry();
            }
        }
    }

    public record BackupInfo(String filename, String fullPath, long sizeBytes, String lastModified) {}
}
