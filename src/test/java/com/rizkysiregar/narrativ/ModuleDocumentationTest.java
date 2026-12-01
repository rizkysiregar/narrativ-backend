package com.rizkysiregar.narrativ;

import org.junit.jupiter.api.Test;
import com.rizkysiregar.narrativ.support.ModulithModel;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Generates the documentation of the module structure from the code (docs/modulith-migration.md, step 4e): a C4
 * component diagram of all modules, a diagram and a module canvas per module (PlantUML and AsciiDoc), and an index with
 * a Mermaid dependency graph, which GitHub renders.
 *
 * <p>Everything is written to {@code target/spring-modulith-docs} on every run (the PlantUML there is not
 * deterministic, so it is not committed). The stable part, the index with the Mermaid graph and the module canvases,
 * is committed in {@code docs/modules}, and this test fails when that copy is out of date (line order is ignored). To
 * refresh it, run
 * {@code ./mvnw test -Dtest=ModuleDocumentationTest -Dmodulith.docs.output=docs/modules}.
 */
class ModuleDocumentationTest {

    private static final String OUTPUT = "target/spring-modulith-docs";
    private static final String PUBLISH = System.getProperty("modulith.docs.output");
    private static final Path COMMITTED = Path.of("docs/modules");

    @Test
    void writesTheDiagramsAndCanvasesOfEveryModule() throws Exception {
        ApplicationModules modules = ModulithModel.load();

        new Documenter(modules, Documenter.Options.defaults().withOutputFolder(OUTPUT))
                .writeModulesAsPlantUml()
                .writeIndividualModulesAsPlantUml()
                .writeModuleCanvases();

        writeIndex(modules);

        try (Stream<Path> files = Files.list(Path.of(OUTPUT))) {
            assertThat(files.map(path -> path.getFileName().toString()))
                    .contains("README.md", "components.puml", "module-post.puml", "module-post.adoc",
                            "module-notification.puml");
        }

        if (PUBLISH != null) {
            Files.createDirectories(Path.of(PUBLISH));
            for (Path file : publishedFiles()) {
                Files.copy(file, Path.of(PUBLISH, file.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
            }
        } else {
            for (Path file : publishedFiles()) {
                Path committed = COMMITTED.resolve(file.getFileName().toString());
                assertThat(committed).as("docs/modules is out of date: run ./mvnw test -Dtest=ModuleDocumentationTest "
                        + "-Dmodulith.docs.output=docs/modules and commit the result (%s)", committed).exists();
                assertThat(lines(committed)).as("%s is out of date; refresh it as the previous message says", committed)
                        .containsExactlyInAnyOrderElementsOf(lines(file));
            }
            // the project README shows the same graph
            String generated = Files.readString(Path.of(OUTPUT, "README.md"));
            String graph = generated.substring(generated.indexOf("```mermaid"), generated.indexOf("```\n\n| Module") + 3);
            assertThat(Files.readString(Path.of("README.md")))
                    .as("the module graph in README.md is out of date: copy the mermaid block of docs/modules/README.md")
                    .contains(graph);
            try (Stream<Path> files = Files.list(COMMITTED)) {
                assertThat(files.map(path -> path.getFileName().toString()).filter(name -> !name.equals("README.md")))
                        .as("a committed canvas of a module that no longer exists")
                        .allMatch(name -> Files.exists(Path.of(OUTPUT, name)));
            }
        }
    }

    /**
     * The lines of a file. Compared without their order: the order of the entries in the lists of a canvas depends on
     * hashing and differs between operating systems (found by running the pipeline's container), the content does not.
     */
    private static List<String> lines(Path file) throws IOException {
        return Files.readAllLines(file);
    }

    /** The files whose content is stable, so they can be committed and compared. */
    private static List<Path> publishedFiles() throws IOException {
        try (Stream<Path> files = Files.list(Path.of(OUTPUT))) {
            return files.filter(path -> path.getFileName().toString().equals("README.md")
                    || path.getFileName().toString().endsWith(".adoc")).sorted().toList();
        }
    }

    /** The modules a module uses (calls, listens to, references an entity of), without the open common module. */
    private static Map<String, Set<String>> dependenciesOf(ApplicationModules modules) {
        Map<String, Set<String>> result = new TreeMap<>();
        modules.forEach(module -> {
            String id = module.getIdentifier().toString();
            if (id.equals("common")) {
                return;
            }
            Set<String> targets = new TreeSet<>();
            module.getDirectDependencies(modules).uniqueModules()
                    .map(target -> target.getIdentifier().toString())
                    .filter(target -> !target.equals("common") && !target.equals(id))
                    .forEach(targets::add);
            result.put(id, targets);
        });
        return result;
    }

    private static void writeIndex(ApplicationModules modules) throws IOException {
        Map<String, Set<String>> uses = dependenciesOf(modules);
        Map<String, Set<String>> usedBy = new TreeMap<>();
        uses.keySet().forEach(id -> usedBy.put(id, new TreeSet<>()));
        uses.forEach((id, targets) -> targets.forEach(target -> usedBy.get(target).add(id)));

        StringBuilder md = new StringBuilder();
        md.append("# Modules\n\n")
                .append("Generated from the code by `ModuleDocumentationTest`; do not edit. Refresh with\n")
                .append("`./mvnw test -Dtest=ModuleDocumentationTest -Dmodulith.docs.output=docs/modules`.\n")
                .append("The rules behind it are in [the migration plan](../modulith-migration.md) and\n")
                .append("[ADR 0002](../adr/0002-modular-monolith-spring-modulith.md); every module may also use `common`.\n\n")
                .append("```mermaid\nflowchart TD\n");
        uses.forEach((id, targets) -> {
            if (targets.isEmpty() && usedBy.get(id).isEmpty()) {
                md.append("    ").append(id).append("\n");
            }
            targets.forEach(target -> md.append("    ").append(id).append(" --> ").append(target).append("\n"));
        });
        md.append("```\n\n| Module | Uses | Used by | Details |\n|---|---|---|---|\n");
        modules.forEach(module -> {
            String id = module.getIdentifier().toString();
            if (id.equals("common")) {
                return;
            }
            md.append("| ").append(module.getDisplayName()).append(" (`").append(id).append("`) | ")
                    .append(list(uses.get(id))).append(" | ").append(list(usedBy.get(id)))
                    .append(" | [canvas](module-").append(id).append(".adoc) |\n");
        });
        Files.writeString(Path.of(OUTPUT, "README.md"), sorted(md.toString()));
    }

    private static String list(Set<String> ids) {
        return ids.isEmpty() ? "-" : ids.stream().map(id -> "`" + id + "`").collect(Collectors.joining(", "));
    }

    /** The table rows in module order, whatever order the model iterates in. */
    private static String sorted(String markdown) {
        List<String> lines = markdown.lines().toList();
        int first = lines.indexOf("|---|---|---|---|") + 1;
        List<String> rows = lines.subList(first, lines.size()).stream().sorted().toList();
        return String.join("\n", lines.subList(0, first)) + "\n" + String.join("\n", rows) + "\n";
    }
}
