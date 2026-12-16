package io.github.oussamasghaer.labs.l01;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.yaml.snakeyaml.Yaml;

/** Locates and reads the CI files the exercise asks for, relative to the repository root. */
final class LabFiles {

    static final Path LAB = Path.of("").toAbsolutePath();
    static final Path ROOT = findRoot(LAB);

    private LabFiles() {
    }

    static Path findRoot(Path start) {
        for (Path p = start; p != null; p = p.getParent()) {
            if (Files.exists(p.resolve("settings.gradle.kts"))) {
                return p;
            }
        }
        throw new IllegalStateException("repository root not found from " + start);
    }

    static String text(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException("missing " + ROOT.relativize(file) + " (see EXERCISE.md)", e);
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> yaml(Path file) {
        return (Map<String, Object>) new Yaml().load(text(file));
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> steps(Map<String, Object> job) {
        return (List<Map<String, Object>>) job.getOrDefault("steps", List.of());
    }
}
