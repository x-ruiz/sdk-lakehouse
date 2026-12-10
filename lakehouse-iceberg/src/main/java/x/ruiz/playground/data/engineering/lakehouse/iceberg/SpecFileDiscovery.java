package x.ruiz.playground.data.engineering.lakehouse.iceberg;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Package-private utility that discovers and classifies declarative {@code domain.yaml} and table
 * YAML ({@code table.yaml}, {@code table_*.yaml}) specification files for pipeline execution.
 */
final class SpecFileDiscovery {

    private SpecFileDiscovery() {
    }

    /**
     * Discovers domain and table specification files from {@code root} and/or {@code explicitFiles},
     * deduplicated and sorted deterministically by normalized path.
     *
     * @param root          optional repository or domain root directory to walk when {@code explicitFiles} is empty,
     *                      or base directory for resolving relative {@code explicitFiles}
     * @param explicitFiles optional explicit file paths (for example from {@code git diff})
     * @return discovered domain and table file lists
     * @throws IOException              if walking {@code root} fails
     * @throws IllegalArgumentException if neither {@code root} nor {@code explicitFiles} is supplied,
     *                                  or a supplied path is invalid
     */
    static DiscoveryResult discover(Path root, List<Path> explicitFiles) throws IOException {
        boolean hasExplicit = explicitFiles != null && !explicitFiles.isEmpty();
        if (root == null && !hasExplicit) {
            throw new IllegalArgumentException("At least one of --root or --files must be specified");
        }
        if (root != null && !Files.isDirectory(root)) {
            throw new IllegalArgumentException("Root path must be an existing directory: " + root);
        }

        Set<Path> domainPaths = new LinkedHashSet<>();
        Set<Path> tablePaths = new LinkedHashSet<>();

        if (hasExplicit) {
            for (Path candidate : explicitFiles) {
                if (candidate == null) {
                    throw new IllegalArgumentException("Explicit file path must not be null");
                }
                Path resolved = resolveExplicit(root, candidate);
                if (!Files.isRegularFile(resolved)) {
                    throw new IllegalArgumentException(
                            "Specified file does not exist or is not a regular file: " + resolved);
                }
                classify(resolved, domainPaths, tablePaths);
            }
        } else {
            walkTree(root, domainPaths, tablePaths);
        }

        Comparator<Path> pathOrder = Comparator.comparing(path -> sortKey(root, path));
        List<Path> sortedDomains = new ArrayList<>(domainPaths);
        sortedDomains.sort(pathOrder);
        List<Path> sortedTables = new ArrayList<>(tablePaths);
        sortedTables.sort(pathOrder);
        return new DiscoveryResult(List.copyOf(sortedDomains), List.copyOf(sortedTables));
    }

    static boolean isDomainSpecFile(Path path) {
        String name = fileName(path);
        return "domain.yaml".equals(name) || "domain.yml".equals(name);
    }

    static boolean isTableSpecFile(Path path) {
        String name = fileName(path);
        if ("table.yaml".equals(name) || "table.yml".equals(name)) {
            return true;
        }
        return name.startsWith("table_") && (name.endsWith(".yaml") || name.endsWith(".yml"));
    }

    private static void walkTree(Path root, Set<Path> domainPaths, Set<Path> tablePaths) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (".git".equals(fileName(dir))) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile()) {
                    classify(file.normalize(), domainPaths, tablePaths);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void classify(Path file, Set<Path> domainPaths, Set<Path> tablePaths) {
        if (isDomainSpecFile(file)) {
            domainPaths.add(file);
        } else if (isTableSpecFile(file)) {
            tablePaths.add(file);
        }
    }

    private static Path resolveExplicit(Path root, Path candidate) {
        if (root != null && !candidate.isAbsolute()) {
            return root.resolve(candidate).normalize();
        }
        return candidate.normalize();
    }

    private static String fileName(Path path) {
        Path fileName = path.getFileName();
        return fileName == null ? "" : fileName.toString();
    }

    private static String sortKey(Path root, Path path) {
        Path normalized = path.normalize();
        if (root != null) {
            Path normalizedRoot = root.normalize();
            if (normalized.isAbsolute() == normalizedRoot.isAbsolute()) {
                return normalizedRoot.relativize(normalized).toString().replace('\\', '/');
            }
        }
        return normalized.toString().replace('\\', '/');
    }

    record DiscoveryResult(List<Path> domainFiles, List<Path> tableFiles) {
        boolean isEmpty() {
            return domainFiles.isEmpty() && tableFiles.isEmpty();
        }
    }
}
