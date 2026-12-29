package com.comparador.config;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.representer.Representer;
import org.yaml.snakeyaml.resolver.Resolver;

/** YAML parser that keeps every value as text, so 0.01 never becomes a double nor 01 the number 1. */
final class TextOnlyYaml {

    private TextOnlyYaml() {
    }

    static Object parse(String content) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        DumperOptions dumperOptions = new DumperOptions();
        return new Yaml(new SafeConstructor(options), new Representer(dumperOptions), dumperOptions, options,
                new NoTypeGuessing()).load(content);
    }

    private static class NoTypeGuessing extends Resolver {
        @Override
        protected void addImplicitResolvers() {
            // No rules: without them every plain value is text.
        }
    }
}
