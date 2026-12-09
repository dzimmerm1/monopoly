package com.landlord;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec §9.1: com.landlord.rules may import nothing outside the JDK. */
class RulesPurityTest {

    private static final Path RULES = Path.of("src/main/java/com/landlord/rules");

    @Test
    void rulesPackageImportsOnlyJdk() throws IOException {
        assertThat(RULES).isDirectory();
        List<String> offending;
        try (Stream<Path> files = Files.walk(RULES)) {
            offending = files.filter(p -> p.toString().endsWith(".java"))
                    .flatMap(RulesPurityTest::importLines)
                    .filter(line -> !line.startsWith("import java.") && !line.startsWith("import static java."))
                    .toList();
        }
        assertThat(offending).as("non-JDK imports in rules package").isEmpty();
    }

    private static Stream<String> importLines(Path file) {
        try {
            return Files.readAllLines(file).stream().map(String::strip).filter(l -> l.startsWith("import "))
                    .map(l -> file.getFileName() + ": " + l).map(l -> l.substring(l.indexOf("import ")));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
