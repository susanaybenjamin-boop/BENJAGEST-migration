package com.benjagest.backend.backup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.vorburger.mariadb4j.DB;
import ch.vorburger.mariadb4j.DBConfigurationBuilder;
import com.benjagest.backend.advisory.notifications.AdvisoryNotificationService;
import com.benjagest.backend.notifications.BusinessNotificationService;
import com.benjagest.backend.supervision.JobSupervisor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.zip.ZipFile;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * BACKUP-FALTAN — las copias del 21 y 29-dic-2026 salieron sin las facturas de
 * Google Drive y constaron como correctas. Aquí se fija que eso no se repita.
 */
class BackupMissingFolderIntegrationTest {

    private static final String EMPRESA = "5b000000-0000-0000-0000-00000000b001";

    private static DB db;
    private static DriverManagerDataSource ds;
    private static JdbcTemplate jdbc;

    @TempDir Path tmp;
    private Path copias;
    private Path nube;
    private BackupService service;

    @BeforeAll
    static void boot() throws Exception {
        DBConfigurationBuilder cfg = DBConfigurationBuilder.newBuilder();
        cfg.setPort(0);
        db = DB.newEmbeddedDB(cfg.build());
        db.start();
        db.createDB("benjagestbackup");
        ds = new DriverManagerDataSource(cfg.getURL("benjagestbackup"), "root", "");
        Flyway.configure().dataSource(ds).locations("classpath:db/migration")
                .outOfOrder(true).load().migrate();
        jdbc = new JdbcTemplate(ds);
        jdbc.update("INSERT INTO companies (id, legal_name, company_type) VALUES (?, ?, 'CLIENT')",
                EMPRESA, "Empresa Copia SL");
    }

    @AfterAll
    static void stop() throws Exception {
        if (db != null) db.stop();
    }

    @BeforeEach
    void preparar() {
        for (String t : List.of("job_runs", "job_supervision", "business_notifications",
                "advisory_notifications")) jdbc.update("DELETE FROM " + t);
        copias = tmp.resolve("copias");
        nube = tmp.resolve("Mi unidad").resolve("EMITIDAS");
        jdbc.update("UPDATE companies SET invoice_storage_root = ? WHERE id = ?", nube.toString(), EMPRESA);
        service = arrancar();
    }

    @Test
    void conLaCarpetaEnSuSitioLaCopiaLlevaLasFacturas() throws Exception {
        aparece();
        service.runScheduled();

        assertEquals(1, nombres().size());
        assertFalse(nombres().get(0).contains("incompleta"));
        assertTrue(llevaLaFactura(nombres().get(0)));
        assertEquals(1, ejecuciones("OK"));
    }

    @Test
    void sinLaCarpetaNoConstaComoBuenaYQuedaMarcada() throws Exception {
        service.runScheduled();

        assertTrue(nombres().get(0).contains("incompleta"), "fue: " + nombres());
        assertEquals(0, ejecuciones("OK"), "no puede constar como correcta");
        assertEquals(0, avisos(), "todavia no se molesta: lo normal es que aparezca enseguida");
    }

    @Test
    void siLaCarpetaApareceSeRehaceEnteraSinMolestar() throws Exception {
        service.runScheduled();
        service.retryIfIncomplete();
        aparece();
        service.retryIfIncomplete();

        assertEquals(1, nombres().size(), "la entera sustituye a la incompleta: " + nombres());
        assertTrue(llevaLaFactura(nombres().get(0)));
        assertEquals(1, ejecuciones("OK"));
        assertEquals(0, avisos());
    }

    @Test
    void siNoApareceAvisaUnaVezYLuegoDiceQueEstaResuelto() throws Exception {
        service.runScheduled();
        for (int i = 0; i < 3; i++) service.retryIfIncomplete();
        assertEquals(0, avisos());
        for (int i = 0; i < 6; i++) service.retryIfIncomplete();

        assertEquals(1, avisos(), "un aviso, no uno cada 15 minutos");
        String texto = jdbc.queryForObject("SELECT message FROM business_notifications WHERE business_company_id = ?",
                String.class, EMPRESA);
        assertTrue(texto.contains(nube.toString()), "tiene que decir que carpeta falta: " + texto);

        // Al reiniciar el equipo sigue pendiente y no repite el aviso.
        service = arrancar();
        for (int i = 0; i < 6; i++) service.retryIfIncomplete();
        assertEquals(1, avisos());

        aparece();
        service.retryIfIncomplete();
        assertEquals(2, avisos(), "y avisa de que ya esta resuelto");
        assertEquals(1, nombres().size());
        assertTrue(llevaLaFactura(nombres().get(0)));
    }

    @Test
    void lasIncompletasNoEchanALasQueLlevanFacturas() throws Exception {
        Files.createDirectories(copias);
        for (int i = 1; i <= 12; i++) antigua(String.format("2026-01-%02d.zip", i), 100 - i);
        for (int i = 1; i <= 12; i++) antigua(String.format("2026-02-%02d-incompleta.zip", i), 50 - i);
        service.run();

        assertEquals(12, nombres().stream().filter(n -> !n.contains("incompleta")).count());
        assertEquals(12, nombres().stream().filter(n -> n.contains("incompleta")).count());
    }

    @Test
    void siLaCopiaSeRompeAMediasNoDejaUnFicheroQueParezcaBueno() {
        BackupService roto = new BackupService(
                new DriverManagerDataSource("jdbc:mariadb://localhost:1/nada?connectTimeout=300", "x", "x"),
                copias.toString(), tmp.resolve("facturas").toString());
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, roto::run);
        assertEquals(List.of(), nombres());
    }

    // ------------------------------------------------------------------

    private BackupService arrancar() {
        BackupService s = new BackupService(ds, copias.toString(), tmp.resolve("facturas").toString());
        ReflectionTestUtils.setField(s, "supervisor", new JobSupervisor(jdbc,
                new AdvisoryNotificationService(jdbc, null), new BusinessNotificationService(jdbc, null)));
        return s;
    }

    private void aparece() throws IOException {
        Files.createDirectories(nube);
        Files.writeString(nube.resolve("FRA-PRUEBA-0001.pdf"), "factura inventada");
    }

    private void antigua(String nombre, int dias) throws IOException {
        Path p = Files.writeString(copias.resolve(nombre), "x");
        Files.setLastModifiedTime(p, FileTime.from(Instant.now().minusSeconds(dias * 86400L)));
    }

    private List<String> nombres() {
        if (!Files.isDirectory(copias)) return List.of();
        try (var s = Files.list(copias)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        } catch (IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    private boolean llevaLaFactura(String nombre) throws IOException {
        try (ZipFile zip = new ZipFile(copias.resolve(nombre).toFile())) {
            return zip.getEntry("facturas-custom/" + EMPRESA + "/FRA-PRUEBA-0001.pdf") != null;
        }
    }

    private int ejecuciones(String estado) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM job_runs WHERE job_name='backup' AND status=?",
                Integer.class, estado);
    }

    private int avisos() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM business_notifications WHERE business_company_id = ?",
                Integer.class, EMPRESA);
    }
}
