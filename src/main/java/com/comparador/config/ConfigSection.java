package com.comparador.config;

import com.comparador.ComparatorException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** One block of the configuration file. Knows its location, so errors say exactly which option is wrong. */
class ConfigSection {

    private final Path file;
    private final String location;
    private final Map<?, ?> values;

    ConfigSection(Path file, String location, Object content) {
        this.file = file;
        this.location = location;
        if (!(content instanceof Map<?, ?> map)) {
            throw new ComparatorException("Error en la configuración " + file + ": "
                    + (location.isEmpty() ? "el archivo" : "'" + location + "'")
                    + " debe contener opciones con la forma 'nombre: valor'.");
        }
        this.values = map;
    }

    /** Fails if there is any other option: ignoring a misspelled one would hide the mistake. */
    ConfigSection allowOnly(Set<String> allowedOptions) {
        for (Object option : values.keySet()) {
            if (!allowedOptions.contains(String.valueOf(option))) {
                throw error(String.valueOf(option), "no es una opción válida. Opciones: "
                        + String.join(", ", allowedOptions.stream().sorted().toList()));
            }
        }
        return this;
    }

    boolean has(String option) {
        return values.containsKey(option);
    }

    /** The value exactly as written, or empty if the option is missing or blank. */
    Optional<String> rawText(String option) {
        Object value = values.get(option);
        if (value == null || value.equals("")) {
            return Optional.empty();
        }
        if (!(value instanceof String text)) {
            throw error(option, "debe tener un solo valor.");
        }
        return Optional.of(text);
    }

    Optional<String> text(String option) {
        return rawText(option).map(String::strip).filter(text -> !text.isEmpty());
    }

    String requiredText(String option) {
        return text(option).orElseThrow(() -> error(option, "es obligatorio."));
    }

    List<String> requiredTextList(String option) {
        List<String> texts = new ArrayList<>();
        for (Object item : list(option)) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw error(option, "contiene un nombre de columna vacío o inválido.");
            }
            texts.add(text.strip());
        }
        if (texts.isEmpty()) {
            throw error(option, "es obligatorio y debe tener al menos una columna, por ejemplo [\"DNI\"].");
        }
        return List.copyOf(texts);
    }

    /** Empty list if the option is missing. */
    List<String> textList(String option) {
        List<String> texts = new ArrayList<>();
        for (Object item : list(option)) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw error(option, "contiene un texto vacío o inválido.");
            }
            texts.add(text.strip());
        }
        return List.copyOf(texts);
    }

    /** Empty list if the option is missing. */
    List<List<String>> textGroups(String option) {
        List<List<String>> groups = new ArrayList<>();
        for (Object item : list(option)) {
            if (!(item instanceof List<?> values)) {
                throw error(option, "debe ser una lista de grupos, por ejemplo [[\"VIGENTE\", \"VIG\"]].");
            }
            List<String> group = new ArrayList<>();
            for (Object value : values) {
                if (!(value instanceof String text) || text.isBlank()) {
                    throw error(option, "contiene un texto vacío o inválido.");
                }
                group.add(text.strip());
            }
            groups.add(group);
        }
        return groups;
    }

    /** For an option that can have one text or a list of them. */
    List<String> oneOrMoreTexts(String option) {
        return values.get(option) instanceof List<?> ? textList(option) : text(option).stream().toList();
    }

    ConfigSection requiredSection(String option, Set<String> allowedOptions) {
        return requiredSection(option).allowOnly(allowedOptions);
    }

    /** For a section whose options depend on its content. The caller must use allowOnly. */
    ConfigSection requiredSection(String option) {
        return section(option).orElseThrow(() -> error(option, "es obligatorio."));
    }

    Optional<ConfigSection> section(String option, Set<String> allowedOptions) {
        return section(option).map(section -> section.allowOnly(allowedOptions));
    }

    private Optional<ConfigSection> section(String option) {
        return isMissing(option)
                ? Optional.empty()
                : Optional.of(new ConfigSection(file, locate(option), values.get(option)));
    }

    List<ConfigSection> sections(String option, Set<String> allowedOptions) {
        List<ConfigSection> sections = new ArrayList<>();
        for (Object item : list(option)) {
            String itemLocation = locate(option) + "[" + (sections.size() + 1) + "]";
            sections.add(new ConfigSection(file, itemLocation, item).allowOnly(allowedOptions));
        }
        return sections;
    }

    /** For an option that can have one block or a list of them. */
    List<ConfigSection> oneOrMoreSections(String option, Set<String> allowedOptions) {
        return values.get(option) instanceof List<?>
                ? sections(option, allowedOptions)
                : section(option, allowedOptions).stream().toList();
    }

    ComparatorException error(String option, String problem) {
        return new ComparatorException("Error en la configuración " + file + ": '" + locate(option) + "' " + problem);
    }

    private List<?> list(String option) {
        if (isMissing(option)) {
            return List.of();
        }
        if (!(values.get(option) instanceof List<?> list)) {
            throw error(option, "debe ser una lista.");
        }
        return list;
    }

    private boolean isMissing(String option) {
        return values.get(option) == null || values.get(option).equals("");
    }

    private String locate(String option) {
        return location.isEmpty() ? option : location + "." + option;
    }
}
