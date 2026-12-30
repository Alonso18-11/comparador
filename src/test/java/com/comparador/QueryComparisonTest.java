package com.comparador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Compares a CSV file with a query from the YAML configuration to the reports. */
class QueryComparisonTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-05T14:07:09Z"), ZoneOffset.UTC);
    private static final String REPORT_NAME = "Reporte_contra_query_20260305_140709";
    private static final String CSV = """
            No,DNI,MONTO
            1,04172893,493.25
            2,31860427,974.27
            3,00718294,120
            """;

    private final String databaseName = UUID.randomUUID().toString();
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();
    /** The in-memory database exists while this connection is open. */
    private Connection database;

    @TempDir
    Path tempDir;

    @BeforeEach
    void createDatabase() throws SQLException {
        database = DriverManager.getConnection(url(), "qa", "");
        execute("CREATE TABLE CUOTAS (DOCUMENTO VARCHAR(8), IMPORTE DECIMAL(12, 2))");
        execute("INSERT INTO CUOTAS VALUES ('00718294', 120), ('04172893', 493.25), ('31860427', 974.27)");
    }

    @AfterEach
    void closeDatabase() throws SQLException {
        database.close();
    }

    @Test
    @DisplayName("SPEC 28: a CSV and a query with the same data match")
    void sameDataMatches() throws IOException {
        assertEquals(0, compare(CSV), text(err));

        // 493.25 + 974.27 + 120.00 = 1587.52
        assertTrue(summary().matches("(?s).*Registros +3 +3\\R.*"), summary());
        assertTrue(summary().matches("(?s).*Suma de montos +1587\\.52 +1587\\.52\\R.*"), summary());
        assertTrue(summary().contains("Resultado: CUADRA"), summary());
    }

    @Test
    @DisplayName("SPEC 29: a different amount is reported with both values")
    void differentAmountIsReported() throws Exception {
        execute("UPDATE CUOTAS SET IMPORTE = 947.27 WHERE DOCUMENTO = '31860427'");

        assertEquals(1, compare(CSV), text(err));

        assertEquals(List.of(
                "tipo,clave,fila,columna,valor_izquierdo,valor_derecho",
                "Diferencia,31860427,,MONTO / IMPORTE,974.27,947.27"), detail());
    }

    @Test
    void everyKindOfProblemIsReported() throws Exception {
        execute("DELETE FROM CUOTAS WHERE DOCUMENTO = '00718294'");
        execute("INSERT INTO CUOTAS VALUES ('02468135', 150.25), ('31860427', 1), (NULL, 5)");

        assertEquals(1, compare(CSV), text(err));

        List<String> detail = detail();
        assertTrue(detail.contains("Solo en izquierda,00718294,4,,,"), detail.toString());
        assertTrue(detail.stream().anyMatch(line -> line.startsWith("Solo en derecha,02468135,")), detail.toString());
        assertTrue(detail.stream().anyMatch(line -> line.startsWith("Clave duplicada en derecha,31860427,")),
                detail.toString());
        assertTrue(detail.stream().anyMatch(line -> line.startsWith("Clave vacía en derecha,,")), detail.toString());
        assertEquals(5, detail.size(), detail.toString());
    }

    @Test
    @DisplayName("SPEC 38: a query without records does not match a CSV with records")
    void emptyQueryDoesNotMatchCsvWithRecords() throws Exception {
        execute("DELETE FROM CUOTAS");

        assertEquals(1, compare(CSV), text(err));

        assertTrue(summary().matches("(?s).*Registros +3 +0\\R.*"), summary());
        assertTrue(summary().contains("Resultado: NO CUADRA"), summary());
    }

    @Test
    @DisplayName("SPEC 38: a query and a CSV without records are an error")
    void emptyQueryAndEmptyCsvAreAnError() throws Exception {
        execute("DELETE FROM CUOTAS");

        assertEquals(2, compare("No,DNI,MONTO\n"));

        assertTrue(text(err).startsWith("ERROR: No hay registros para comparar"), text(err));
        assertFalse(Files.exists(tempDir.resolve("reports")));
    }

    @Test
    void summaryNamesTheQueryFileAndHidesTheUrl() throws IOException {
        assertEquals(0, compare(CSV), text(err));

        assertTrue(summary().contains("cuotas.sql"), summary());
        assertFalse((summary() + text(out)).contains(databaseName), summary());
    }

    private int compare(String csv) throws IOException {
        write("left.csv", csv);
        write("cuotas.sql", "SELECT DOCUMENTO, IMPORTE FROM CUOTAS;");
        Path config = write("config.yml", """
                name: "Reporte contra query"
                left:
                  path: "%1$s/left.csv"
                right:
                  type: query
                  url: "%2$s"
                  user: "qa"
                  queryFile: "%1$s/cuotas.sql"
                key:
                  left: ["DNI"]
                  right: ["DOCUMENTO"]
                compare:
                  - left: "MONTO"
                    right: "IMPORTE"
                    type: amount
                totals:
                  left: "MONTO"
                  right: "IMPORTE"
                report:
                  path: "%1$s/reports"
                """.formatted(tempDir.toString().replace('\\', '/'), url()));
        return Main.run(new String[] {config.toString()}, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), CLOCK);
    }

    private String url() {
        return "jdbc:h2:mem:" + databaseName + ";MODE=DB2";
    }

    private void execute(String sql) throws SQLException {
        try (Statement statement = database.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<String> detail() throws IOException {
        return Files.readString(tempDir.resolve("reports/" + REPORT_NAME + ".csv")).substring(1).lines().toList();
    }

    private String summary() throws IOException {
        return Files.readString(tempDir.resolve("reports/" + REPORT_NAME + ".txt"));
    }

    private Path write(String name, String content) throws IOException {
        return Files.writeString(tempDir.resolve(name), content);
    }

    private static String text(ByteArrayOutputStream stream) {
        return stream.toString(StandardCharsets.UTF_8);
    }
}
