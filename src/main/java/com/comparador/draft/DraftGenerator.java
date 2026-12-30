package com.comparador.draft;

import com.comparador.ComparatorException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Writes a draft of the configuration to compare two files. It does not compare them. */
public class DraftGenerator {

    public void generate(String left, String right, Path output) {
        if (Files.exists(output)) {
            throw alreadyExists(output, null);
        }
        LayoutDetector detector = new LayoutDetector();
        String draft = new DraftText().create(detector.detect(left), detector.detect(right));
        try {
            Files.writeString(output, draft, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException e) {
            throw alreadyExists(output, e);
        } catch (IOException e) {
            throw new ComparatorException("No se pudo guardar el borrador en " + output
                    + ". Revisa que la carpeta exista y que tengas permiso de escritura.", e);
        }
    }

    private ComparatorException alreadyExists(Path output, Exception cause) {
        return new ComparatorException("No se guardó el borrador porque ya existe: " + output, cause);
    }
}
