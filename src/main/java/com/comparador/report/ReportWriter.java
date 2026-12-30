package com.comparador.report;

import com.comparador.ComparatorException;
import com.comparador.compare.ComparisonResult;
import com.comparador.config.ComparisonConfig;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

/** Saves the detail (.csv), the summary (.txt) and, if asked for, the result in Excel. Never overwrites earlier evidence. */
public class ReportWriter {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    /** Lets Excel recognize the file as UTF-8 and show accents correctly. */
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    /** Returns the files written. */
    public List<Path> write(ComparisonConfig config, ComparisonResult result, String summary, LocalDateTime date) {
        Path directory = config.reportDirectory();
        String baseName = safeFileName(config.name()) + "_" + TIMESTAMP.format(date);
        Path detailFile = directory.resolve(baseName + ".csv");
        Path summaryFile = directory.resolve(baseName + ".txt");
        try {
            Files.createDirectories(directory);
            writeDetail(detailFile, new DetailReport().lines(result));
            Files.writeString(summaryFile, summary, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            List<Path> files = new ArrayList<>(List.of(detailFile, summaryFile));
            if (config.excelReport()) {
                Path excelFile = directory.resolve(baseName + ".xlsx");
                new ExcelReport().write(excelFile, config, result, summary);
                files.add(excelFile);
            }
            return files;
        } catch (FileAlreadyExistsException e) {
            throw new ComparatorException("No se guardó el reporte porque ya existe: " + e.getFile(), e);
        } catch (IOException e) {
            throw new ComparatorException("No se pudieron guardar los reportes en " + directory
                    + ". Revisa que la carpeta exista y que tengas permiso de escritura.", e);
        }
    }

    private void writeDetail(Path file, List<List<String>> lines) throws IOException {
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW)) {
            writer.write(BYTE_ORDER_MARK);
            CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT);
            printer.printRecord(DetailReport.HEADER);
            printer.printRecords(lines);
            printer.flush();
        }
    }

    /** Replaces spaces and the characters Windows does not allow in file names. */
    static String safeFileName(String name) {
        return name.replaceAll("[\\s<>:\"/\\\\|?*\\p{Cntrl}]+", "_");
    }
}
