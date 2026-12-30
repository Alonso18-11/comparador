package com.comparador;

import com.comparador.compare.ComparisonResult;
import com.comparador.config.ComparisonConfig;
import com.comparador.config.ConfigReader;
import com.comparador.draft.DraftGenerator;
import com.comparador.report.ReportWriter;
import com.comparador.report.SummaryReport;
import java.io.PrintStream;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;

/** Command line entry point. */
public final class Main {

    static final int MATCH = 0;
    static final int NO_MATCH = 1;
    static final int ERROR = 2;

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err, Clock.systemDefaultZone()));
    }

    static int run(String[] args, PrintStream out, PrintStream err, Clock clock) {
        boolean draft = args.length > 0 && args[0].equals("init");
        if (args.length != (draft ? 4 : 1)) {
            err.println("Uso: java -jar comparador.jar <configuración.yml>");
            err.println("     java -jar comparador.jar init <izquierda> <derecha> <salida.yml>");
            return ERROR;
        }
        try {
            if (draft) {
                writeDraft(args[1], args[2], configPath(args[3]), out);
                return MATCH;
            }
            return compare(configPath(args[0]), out, LocalDateTime.now(clock)) ? MATCH : NO_MATCH;
        } catch (ComparatorException e) {
            err.println("ERROR: " + e.getMessage());
            return ERROR;
        } catch (RuntimeException | OutOfMemoryError e) {
            // Java would exit with 1 here, which for this tool means NO CUADRA.
            err.println("ERROR inesperado. " + (draft ? "No se creó el borrador." : "La comparación no terminó."));
            e.printStackTrace(err);
            return ERROR;
        }
    }

    private static boolean compare(Path configFile, PrintStream out, LocalDateTime date) {
        ComparisonConfig config = new ConfigReader().read(configFile);
        ComparisonResult result = new FileComparison().run(config);
        String summary = new SummaryReport().create(config, result, date);

        // Printed before saving, so the result is not lost if the reports cannot be written.
        out.println(summary);
        new ReportWriter().write(config, result, summary, date).forEach(file -> out.println("Reporte: " + file));
        if (config.excelReport()) {
            out.println("Aviso: el archivo .xlsx contiene datos de todos los registros, no solo de los que tienen"
                    + " problemas.");
        }
        return result.matches();
    }

    private static void writeDraft(String left, String right, Path output, PrintStream out) {
        boolean keyFound = new DraftGenerator().generate(left, right, output);
        out.println("Borrador: " + output);
        out.println(keyFound
                ? "Revísalo antes de comparar, sobre todo la clave."
                : "No se encontró una clave confiable. Complétala en 'key' antes de comparar.");
    }

    private static Path configPath(String text) {
        try {
            return Path.of(text);
        } catch (InvalidPathException e) {
            throw new ComparatorException("La ruta de la configuración no es válida: " + text, e);
        }
    }
}
