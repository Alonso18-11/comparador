package com.comparador.draft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.comparador.compare.ColumnRule;
import com.comparador.data.DataTable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ComparisonProposalTest {

    @TempDir
    Path tempDir;

    @Test
    void givesTheSameProposalAsInit() {
        ComparisonProposal proposal = ComparisonProposal.create(
                SourceFile.read(Path.of("examples", "collections-report.csv")), List.of(),
                SourceFile.read(Path.of("examples", "collections.csv")), List.of());

        assertEquals("collections-report contra collections", proposal.name());
        assertEquals(List.of("DNI/RUC=DOCUMENTO TEXT", "FECHA PAGO=FEC_PAGO DATE"),
                proposal.key().stream().map(this::text).toList());
        assertEquals(List.of("MONTO=IMPORTE AMOUNT"),
                proposal.matches().stream().map(match -> text(match.columns())).toList());
        assertTrue(proposal.matches().get(0).byValues());
        // The rows of the report, in its order and with the values of each side.
        assertEquals(List.of("06051236, 05/01/2026 | 6051236, 2026 - 01 - 05",
                        "06051236, 05/02/2026 | 6051236, 2026 - 02 - 05", "00718294, 15/01/2026 | 718294, 2026 - 01 - 15"),
                proposal.lostZeros().stream().map(record -> record.left() + " | " + record.right()).toList());
        assertEquals(List.of(), proposal.suggestions());
        assertEquals(7, proposal.left().source(List.of(), false).read().rows().size());
    }

    @Test
    @DisplayName("SPEC 128: suggests columns whose values correspond, with their equivalents")
    void suggestsColumnsByTheirValues() throws IOException {
        ComparisonProposal proposal = propose(
                List.of("DNI,SITUACION,CLIENTE", "107,PAGADO,ANA", "112,PENDIENTE,LUIS", "125,PAGADO,EVA",
                        "131,PENDIENTE,RAUL"),
                List.of("DOC,COD,ZONA", "107,PAG,N1", "112,PEN,N2", "125,PAG,N2", "131,PEN,N1"));

        assertEquals(1, proposal.suggestions().size());
        assertEquals("SITUACION=COD TEXT", text(proposal.suggestions().get(0).columns()));
        assertEquals(Map.of("PAGADO", "PAG", "PENDIENTE", "PEN"), proposal.suggestions().get(0).equivalents());
        assertEquals(List.of(), proposal.matches());
    }

    @Test
    @DisplayName("SPEC 128: a similar name is enough, but the equivalents need values that correspond")
    void suggestsColumnsByTheirName() throws IOException {
        ComparisonProposal proposal = propose(
                List.of("DNI,ESTADO,TI", "107,A,X", "112,A,Y", "125,B,X", "131,B,Y"),
                List.of("DNI,EST,TIPO", "107,1,5", "112,2,5", "125,1,6", "131,2,6"));

        // "TI" is too short to say anything.
        assertEquals(List.of("ESTADO=EST TEXT"),
                proposal.suggestions().stream().map(suggestion -> text(suggestion.columns())).toList());
        assertEquals(Map.of(), proposal.suggestions().get(0).equivalents());
    }

    @Test
    @DisplayName("SPEC 128: accepts up to 5 % of exceptions, which can be the error to find")
    void toleratesSomeExceptions() throws IOException {
        assertEquals(1, withExceptions(1).suggestions().size());
        assertEquals(Map.of("PAGADO", "PAG", "PENDIENTE", "PEN"), withExceptions(1).suggestions().get(0).equivalents());
        assertEquals(0, withExceptions(2).suggestions().size());
    }

    @Test
    @DisplayName("SPEC 128: columns that only seem related by chance are not suggested")
    void ignoresCoincidences() throws IOException {
        // Every value is different, so any two columns would correspond.
        assertEquals(List.of(), propose(
                List.of("DNI,CLIENTE", "107,ANA", "112,LUIS", "125,EVA"),
                List.of("DNI,CORREO", "107,a@x.pe", "112,l@x.pe", "125,e@x.pe")).suggestions());
        // A single value says nothing.
        assertEquals(List.of(), propose(
                List.of("DNI,MONEDA", "107,SOL", "112,SOL", "125,SOL"),
                List.of("DNI,CANAL", "107,WEB", "112,WEB", "125,WEB")).suggestions());
    }

    @Test
    void neverJoinsCrossedValues() throws IOException {
        ComparisonProposal proposal = propose(
                List.of("DNI,ESTADO", "107,A", "112,B", "125,A", "131,B"),
                List.of("DNI,EST", "107,B", "112,A", "125,B", "131,A"));

        // Otherwise A and B would always be accepted as the same.
        assertEquals(Map.of(), proposal.suggestions().get(0).equivalents());
    }

    @Test
    @DisplayName("SPEC 129: doubtful rows are grouped by the text that would ignore them")
    void groupsDoubtfulRows() throws IOException {
        ComparisonProposal proposal = propose(
                List.of("COD,CLIENTE,MONTO", "A1,ANA,10.00", "Elaborado por QA,,", "A2,LUIS,20.00",
                        "ELABORADO POR QA el lunes,,", "A3,EVA,30.00", "A,,", "Nota,,"),
                List.of("COD,CLIENTE,MONTO", "A1,ANA,10.00", "A2,LUIS,20.00", "A3,EVA,30.00"));

        assertEquals(List.of(
                new ProposedSide.DoubtfulRows("A", List.of("7"), false),
                new ProposedSide.DoubtfulRows("Elaborado por QA", List.of("3", "5"), true),
                new ProposedSide.DoubtfulRows("Nota", List.of("8"), true)), proposal.left().doubtfulRows());

        // What it announces is what the comparison ignores.
        DataTable table = proposal.left().source(List.of("Elaborado por QA"), false).read();
        assertEquals(2, table.skippedRows().orElseThrow());
        assertEquals(5, table.rows().size());
    }

    @Test
    void ignoresTotalsAndTellsWhere() throws IOException {
        ComparisonProposal proposal = propose(
                List.of("DNI,MONTO", "107,10.00", "SUBTOTAL,10.00", "112,20.00", "SUBTOTAL,20.00", "TOTAL,30.00"),
                List.of("DNI,MONTO", "107,10.00", "112,20.00"));

        assertEquals(List.of(new ProposedSide.Totals("SUBTOTAL", List.of("3", "5")),
                new ProposedSide.Totals("TOTAL", List.of("6"))), proposal.left().totals());
        assertEquals(2, proposal.left().source(List.of(), false).read().rows().size());
        assertEquals(List.of(), proposal.right().totals());
    }

    @Test
    @DisplayName("SPEC 131: ambiguous dates are read as day/month unless told otherwise")
    void readsAmbiguousDatesAsTold() throws IOException {
        ComparisonProposal proposal = propose(
                List.of("DNI,FECHA", "107,05/03/2026", "112,06/03/2026"),
                List.of("DNI,FECHA", "107,05/03/2026", "112,06/03/2026"));

        assertTrue(proposal.left().ambiguousDates());
        assertFalse(proposal.left().monthFirstByTheOtherSide());
        assertEquals("dd/MM/yyyy", proposal.left().source(List.of(), false).read().format().dateFormat());
        assertEquals("MM/dd/yyyy", proposal.left().source(List.of(), true).read().format().dateFormat());
    }

    @Test
    void theOtherSideCanDecideTheOrderOfTheDates() throws IOException {
        ComparisonProposal proposal = propose(
                List.of("DNI,FECHA", "107,05/03/2026", "112,06/04/2026"),
                List.of("DNI,FECHA", "107,2026-05-03", "112,2026-06-04"));

        assertFalse(proposal.left().ambiguousDates());
        assertTrue(proposal.left().monthFirstByTheOtherSide());
        // Nobody was asked, so nobody can change it by accident.
        assertEquals("MM/dd/yyyy", proposal.left().source(List.of(), true).read().format().dateFormat());
    }

    @Test
    @DisplayName("SPEC 125: several sheets make a single proposal")
    void joinsSheets() throws IOException {
        Path file = tempDir.resolve("report.xlsx");
        try (XSSFWorkbook workbook = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            sheet(workbook, "Enero", "DNI|MONTO|CLIENTE", "107|10.00|ANA", "112|20.00|EVA", "Nota", "TOTAL|30.00");
            sheet(workbook, "Febrero", "MONTO|CLIENTE|DNI", "30.00|LUIS|125", "40.00|RAUL|131", "Nota");
            workbook.write(out);
        }
        SourceFile months = SourceFile.read(file);
        SourceFile other = SourceFile.read(csv("other.csv",
                List.of("DNI,MONTO,CLIENTE", "107,10.00,ANA", "112,20.00,EVA", "125,30.00,LUIS", "131,40.00,RAUL")));

        ComparisonProposal both = ComparisonProposal.create(months, List.of("Enero", "Febrero"), other, List.of());
        assertEquals(List.of("DNI=DNI TEXT"), both.key().stream().map(this::text).toList());
        assertEquals(List.of("MONTO=MONTO AMOUNT", "CLIENTE=CLIENTE TEXT"),
                both.matches().stream().map(match -> text(match.columns())).toList());
        assertEquals(List.of(new ProposedSide.DoubtfulRows("Nota", List.of("Enero!4", "Febrero!4"), true)),
                both.left().doubtfulRows());
        assertEquals(List.of(new ProposedSide.Totals("TOTAL", List.of("Enero!5"))), both.left().totals());
        assertEquals(4, both.left().source(List.of("Nota"), false).read().rows().size());

        ComparisonProposal one = ComparisonProposal.create(months, List.of("Febrero"), other, List.of());
        assertEquals(List.of("3", "4"), one.left().source(List.of(), false).read().rows().stream()
                .skip(1).map(row -> String.valueOf(row.number())).toList());
    }

    @Test
    @DisplayName("SPEC 137: a column of amounts with another value is text, and the value is told")
    void tellsWhatIsNotAnAmount() throws IOException {
        assertEquals("TEXT | 4 abc | ", notAmounts(amounts(8, "abc"), amounts(8)));
        assertEquals("TEXT |  | 4 N/A, 5 -", notAmounts(amounts(8), amounts(8, "N/A", "-")));
        // It is enough if one side has decimals.
        assertEquals("TEXT | 4 abc | ", notAmounts(List.of("DNI,MONTO", "107,5", "112,8", "125,abc", "131,14"), amounts(4)));
        // The same column can have another name.
        assertEquals("TEXT | 4 abc | ", notAmounts(amounts(8, "abc"), renamed(amounts(8))));
    }

    @Test
    @DisplayName("SPEC 141: with very few it is still an amount, and they are told too")
    void tellsWhatIsNotAnAmountAmongMany() throws IOException {
        assertEquals("AMOUNT | 4 abc | ", notAmounts(amounts(30, "abc"), amounts(30)));
        // As an amount, the comparison reads it.
        assertEquals("AMOUNT", notAmounts(amounts(30, "0012"), amounts(30)));
        assertEquals("AMOUNT", notAmounts(amounts(8), amounts(8)));
    }

    @Test
    @DisplayName("SPEC 143: texts, codes and empty cells are not told")
    void saysNothingAboutOtherColumns() throws IOException {
        List<String> good = List.of("DNI,MONTO,X", "107,1.5,a", "112,2.5,b", "125,3.5,c", "131,4.5,d");
        assertEquals("AMOUNT", notAmounts(List.of("DNI,MONTO,X", "107,1.5,a", "112,,b", "125,3.5,c", "131,,d"), good));
        assertEquals("TEXT | 4 abc | ",
                notAmounts(List.of("DNI,MONTO,X", "107,1.5,a", "112,,b", "125,abc,c", "131,4.5,d"), good));
        assertEquals("TEXT", notAmounts(List.of("DNI,MONTO", "107,ANA", "112,1.5", "125,EVA"),
                List.of("DNI,MONTO", "107,ANA", "112,1.5", "125,EVA")));
        // The dot of a text is not a decimal.
        List<String> codes = List.of("DNI,MONTO", "107,12", "112,15", "125,N.A.", "131,18");
        assertEquals("TEXT", notAmounts(codes, codes));
        List<String> empty = List.of("DNI,MONTO,X", "107,,a", "112,,b", "125,,c");
        assertEquals("TEXT", notAmounts(empty, List.of("DNI,MONTO,X", "107,1.5,a", "112,x,b", "125,2.5,c")));
        // A number with leading zeros is a code.
        assertEquals("TEXT | 4 0012 | ", notAmounts(amounts(8, "0012"), amounts(8)));
    }

    @Test
    @DisplayName("SPEC 144: at least half of the values of each side have to be amounts")
    void needsHalfOfTheValues() throws IOException {
        assertEquals("TEXT | 4 a, 5 b, 6 c, 7 d | ", notAmounts(amounts(8, "a", "b", "c", "d"), amounts(8)));
        assertEquals("TEXT", notAmounts(amounts(8, "a", "b", "c", "d", "e"), amounts(8)));
        assertEquals("TEXT", notAmounts(amounts(8), amounts(8, "a", "b", "c", "d", "e")));
    }

    @Test
    @DisplayName("SPEC 147: the row tells the sheet if several were joined")
    void tellsTheSheetOfWhatIsNotAnAmount() throws IOException {
        Path file = tempDir.resolve("report.xlsx");
        try (XSSFWorkbook workbook = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            sheet(workbook, "Enero", "DNI|MONTO", "107|10.50", "112|20.50", "125|abc");
            // The columns are in another order.
            sheet(workbook, "Febrero", "MONTO|DNI", "30.50|131", "x|144");
            workbook.write(out);
        }
        ComparisonProposal proposal = ComparisonProposal.create(SourceFile.read(file), List.of("Enero", "Febrero"),
                SourceFile.read(csv("other.csv", List.of("DNI,MONTO", "107,10.50", "112,20.50", "125,1.50",
                        "131,30.50", "144,2.50"))), List.of());

        assertEquals("TEXT | Enero!4 abc, Febrero!3 x | ", notAmounts(proposal));
    }

    @Test
    @DisplayName("SPEC 148: amounts with a thousands separator are amounts, even if it was not detected")
    void knowsThatTheSeparatorIsMissing() throws IOException {
        List<String> left = List.of("DNI,MONTO", "107,\"1,234.50\"", "112,850.00", "125,abc", "131,20.10");
        ComparisonProposal proposal = propose(left, amounts(4));

        assertEquals("TEXT | 4 abc | ", notAmounts(proposal));
        assertFalse(proposal.left().source(List.of(), false).read().format().thousandsSeparator());
        ComparisonProposal.NotAmounts found = proposal.matches().get(0).notAmounts().orElseThrow();
        assertTrue(found.left().needsThousands());
        assertFalse(found.right().needsThousands());
    }

    /** The other values replace the amounts from the row 4 on. */
    private List<String> amounts(int records, String... others) {
        List<String> lines = new ArrayList<>(List.of("DNI,MONTO"));
        for (int i = 0; i < records; i++) {
            int other = i - 2;
            lines.add((107 + i * 7 + i * i) + ","
                    + (other >= 0 && other < others.length ? others[other] : (i * 3 + 5) + ".50"));
        }
        return lines;
    }

    private List<String> renamed(List<String> lines) {
        List<String> renamed = new ArrayList<>(lines);
        renamed.set(0, "DNI,IMPORTE");
        return renamed;
    }

    private String notAmounts(List<String> left, List<String> right) throws IOException {
        return notAmounts(propose(left, right));
    }

    /** Type of the first column and, if there are any, the values of each side that are not amounts. */
    private String notAmounts(ComparisonProposal proposal) {
        ComparisonProposal.Match match = proposal.matches().get(0);
        return match.columns().type() + match.notAmounts()
                .map(found -> " | " + text(found.left()) + " | " + text(found.right())).orElse("");
    }

    private String text(ComparisonProposal.OddValues found) {
        return String.join(", ", found.values().stream().map(odd -> odd.row() + " " + odd.value()).toList());
    }

    private ComparisonProposal withExceptions(int exceptions) throws IOException {
        List<String> left = new ArrayList<>(List.of("DNI,ESTADO DEL PAGO"));
        List<String> right = new ArrayList<>(List.of("DNI,SITUACION"));
        for (int i = 0; i < 20; i++) {
            left.add((100 + i * 7) + (i % 2 == 0 ? ",PAGADO" : ",PENDIENTE"));
            right.add((100 + i * 7) + (i % 2 == 0 == i >= exceptions ? ",PAG" : ",PEN"));
        }
        return propose(left, right);
    }

    private String text(ComparisonProposal.Columns columns) {
        ColumnRule.Type type = columns.type();
        return columns.left() + "=" + columns.right() + " " + type;
    }

    private ComparisonProposal propose(List<String> left, List<String> right) throws IOException {
        return ComparisonProposal.create(
                SourceFile.read(csv("left.csv", left)), List.of(), SourceFile.read(csv("right.csv", right)), List.of());
    }

    private Path csv(String name, List<String> lines) throws IOException {
        return Files.write(tempDir.resolve(name), lines);
    }

    private void sheet(XSSFWorkbook workbook, String name, String... rows) {
        Sheet sheet = workbook.createSheet(name);
        for (int i = 0; i < rows.length; i++) {
            Row row = sheet.createRow(i);
            String[] cells = rows[i].split("\\|");
            for (int column = 0; column < cells.length; column++) {
                row.createCell(column).setCellValue(cells[column]);
            }
        }
    }
}
