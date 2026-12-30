package com.comparador.ui;

import com.comparador.ComparatorException;
import com.comparador.config.ComparisonConfig;
import com.comparador.config.ConfigReader;
import java.nio.file.Path;

/** A configuration that the user opened, with its two files. */
record OpenedConfig(Path file, ComparisonConfig config) {

    /** Fails with a message for the user if it cannot be used here. */
    static OpenedConfig read(Path file) {
        ComparisonConfig config = ConfigReader.withoutPasswords().read(file);
        boolean left = ConfiguredFile.isFile(config.left());
        if (!left || !ConfiguredFile.isFile(config.right())) {
            throw new ComparatorException("La configuración " + file.getFileName() + " usa una query en la "
                    + (left ? "derecha" : "izquierda") + ". Esta ventana solo compara archivos."
                    + " Ejecútala por línea de comandos:\n\njava -jar comparador.jar \"" + file + "\"");
        }
        // Relative paths start in the folder where the program was opened, as in the console.
        return new OpenedConfig(file, new ComparisonConfig(config.name(),
                ConfiguredFile.withCompletePath(config.left()), ConfiguredFile.withCompletePath(config.right()),
                config.leftKey(), config.rightKey(), config.keyTypes(), config.rules(), config.totals(),
                config.reportDirectory().toAbsolutePath(), config.excelReport()));
    }
}
