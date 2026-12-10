package x.ruiz.playground.data.engineering.lakehouse.iceberg;

import org.apache.iceberg.catalog.Catalog;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import x.ruiz.playground.data.engineering.lakehouse.core.model.CatalogModel;
import x.ruiz.playground.data.engineering.lakehouse.iceberg.catalog.IcebergCatalogFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/**
 * Cloud-agnostic CLI runner bridging CI/CD pipeline configuration and repository YAML specs
 * ({@code domain.yaml}, {@code table.yaml}, {@code table_*.yaml}) to {@link IcebergCatalogFactory},
 * {@link IcebergNamespaceManager}, and {@link IcebergTableManager}.
 *
 * <p>Applies specs in two phases: all {@code domain.yaml} namespaces are created before any
 * {@code table.yaml} or {@code table_*.yaml} tables.
 */
public final class LakehouseCli {

    static final String ENV_BACKEND = "LAKEHOUSE_CATALOG_BACKEND";
    static final String ENV_CATALOG = "LAKEHOUSE_CATALOG_NAME";
    static final String ENV_PROP_PREFIX = "LAKEHOUSE_PROP_";

    private static final Logger LOGGER = LogManager.getLogger(LakehouseCli.class);

    private LakehouseCli() {
    }

    /**
     * CLI entrypoint that executes {@link #run(String...)} and exits with a non-zero status code
     * if execution fails.
     *
     * @param args CLI flags ({@code --backend}, {@code --catalog}, {@code --prop}, {@code --props-file},
     *             {@code --root}, {@code --files})
     */
    public static void main(String[] args) {
        int exitCode = run(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    /**
     * Executes the CLI using {@link System#getenv()}, {@link System#out}, and {@link System#err}.
     *
     * @param args CLI flags
     * @return {@code 0} on success, non-zero on validation, parse, or catalog failure
     */
    public static int run(String... args) {
        return run(args, System.getenv(), System.out, System.err);
    }

    static int run(String[] args, Map<String, String> env, PrintStream out, PrintStream err) {
        Objects.requireNonNull(out, "out stream must not be null");
        Objects.requireNonNull(err, "err stream must not be null");
        Map<String, String> safeEnv = env == null ? Map.of() : env;

        ParsedArgs parsed;
        try {
            parsed = parseArgs(args == null ? new String[0] : args);
        } catch (IllegalArgumentException e) {
            err.println("Error: " + e.getMessage());
            printUsage(err);
            return 1;
        }

        if (parsed.help()) {
            printUsage(out);
            return 0;
        }

        String backend = firstNonBlank(parsed.backend(), safeEnv.get(ENV_BACKEND));
        if (backend == null) {
            err.println("Error: Catalog backend is required (--backend or " + ENV_BACKEND + ")");
            return 1;
        }

        String catalogName = firstNonBlank(parsed.catalog(), safeEnv.get(ENV_CATALOG));
        if (catalogName == null) {
            err.println("Error: Catalog name is required (--catalog or " + ENV_CATALOG + ")");
            return 1;
        }

        CatalogModel catalogModel;
        try {
            catalogModel = new CatalogModel(catalogName);
        } catch (RuntimeException e) {
            err.println("Error: Invalid catalog name '" + catalogName + "': " + e.getMessage());
            return 1;
        }

        Map<String, String> catalogProps;
        try {
            catalogProps = resolveCatalogProperties(safeEnv, parsed.propsFile(), parsed.cliProps());
        } catch (IOException | IllegalArgumentException e) {
            err.println("Error loading catalog properties: " + e.getMessage());
            return 1;
        }

        SpecFileDiscovery.DiscoveryResult discovery;
        try {
            discovery = SpecFileDiscovery.discover(parsed.root(), parsed.files());
        } catch (IOException | IllegalArgumentException e) {
            err.println("Error discovering specification files: " + e.getMessage());
            return 1;
        }

        if (discovery.isEmpty()) {
            LOGGER.info("No domain.yaml or table YAML specifications found; nothing to apply.");
            out.println("No domain.yaml or table YAML specifications found; nothing to apply.");
            return 0;
        }

        Catalog catalog;
        try {
            catalog = IcebergCatalogFactory.loadCatalog(backend, catalogModel, catalogProps);
        } catch (RuntimeException e) {
            err.println("Error initializing Iceberg catalog '" + catalogModel.name()
                    + "' for backend '" + backend + "': " + e.getMessage());
            return 1;
        }

        try {
            IcebergNamespaceManager namespaceManager = new IcebergNamespaceManager(catalog);
            IcebergTableManager tableManager = new IcebergTableManager(catalog);

            for (Path domainFile : discovery.domainFiles()) {
                if (!applyFile(domainFile, "domain", () -> namespaceManager.createNamespace(catalogModel, domainFile), out, err)) {
                    return 1;
                }
            }
            for (Path tableFile : discovery.tableFiles()) {
                if (!applyFile(tableFile, "table", () -> tableManager.createTable(tableFile), out, err)) {
                    return 1;
                }
            }

            out.printf("Applied %d domain(s) and %d table(s) to catalog '%s'.%n",
                    discovery.domainFiles().size(), discovery.tableFiles().size(), catalogModel.name());
            return 0;
        } finally {
            closeQuietly(catalog, err);
        }
    }

    private static boolean applyFile(
            Path file,
            String kind,
            Runnable operation,
            PrintStream out,
            PrintStream err) {
        try {
            LOGGER.info("Applying {} specification: {}", kind, file);
            operation.run();
            out.println("Applied " + kind + " specification: " + file);
            return true;
        } catch (RuntimeException e) {
            LOGGER.error("Failed applying {} specification '{}': {}", kind, file, e.getMessage(), e);
            err.println("Error applying " + kind + " specification '" + file + "': " + e.getMessage());
            return false;
        }
    }

    private static Map<String, String> resolveCatalogProperties(
            Map<String, String> env,
            Path propsFile,
            Map<String, String> cliProps) throws IOException {
        Map<String, String> merged = new LinkedHashMap<>();

        for (Map.Entry<String, String> entry : env.entrySet()) {
            String key = entry.getKey();
            if (key != null && key.startsWith(ENV_PROP_PREFIX) && entry.getValue() != null) {
                String suffix = key.substring(ENV_PROP_PREFIX.length());
                if (!suffix.isEmpty()) {
                    String propKey = suffix.toLowerCase(Locale.ROOT).replace('_', '.');
                    merged.put(propKey, entry.getValue());
                }
            }
        }

        if (propsFile != null) {
            if (!Files.isRegularFile(propsFile)) {
                throw new IllegalArgumentException("Properties file does not exist: " + propsFile);
            }
            Properties loaded = new Properties();
            try (InputStream in = Files.newInputStream(propsFile)) {
                loaded.load(in);
            }
            for (String name : loaded.stringPropertyNames()) {
                merged.put(name, loaded.getProperty(name));
            }
        }

        merged.putAll(cliProps);
        return Map.copyOf(merged);
    }

    private static ParsedArgs parseArgs(String[] args) {
        String backend = null;
        String catalog = null;
        Path propsFile = null;
        Path root = null;
        List<Path> files = new ArrayList<>();
        Map<String, String> cliProps = new LinkedHashMap<>();
        boolean help = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--help".equals(arg) || "-h".equals(arg)) {
                help = true;
            } else if ("--backend".equals(arg)) {
                backend = requireValue(args, ++i, "--backend");
            } else if (arg.startsWith("--backend=")) {
                backend = requireInlineValue(arg, "--backend=");
            } else if ("--catalog".equals(arg)) {
                catalog = requireValue(args, ++i, "--catalog");
            } else if (arg.startsWith("--catalog=")) {
                catalog = requireInlineValue(arg, "--catalog=");
            } else if ("--props-file".equals(arg)) {
                propsFile = Path.of(requireValue(args, ++i, "--props-file"));
            } else if (arg.startsWith("--props-file=")) {
                propsFile = Path.of(requireInlineValue(arg, "--props-file="));
            } else if ("--root".equals(arg)) {
                root = Path.of(requireValue(args, ++i, "--root"));
            } else if (arg.startsWith("--root=")) {
                root = Path.of(requireInlineValue(arg, "--root="));
            } else if ("--prop".equals(arg)) {
                putProperty(cliProps, requireValue(args, ++i, "--prop"));
            } else if (arg.startsWith("--prop=")) {
                putProperty(cliProps, requireInlineValue(arg, "--prop="));
            } else if ("--files".equals(arg)) {
                int start = i + 1;
                while (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                    files.add(Path.of(args[++i]));
                }
                if (i < start) {
                    throw new IllegalArgumentException("Missing value for --files");
                }
            } else if (arg.startsWith("--files=")) {
                files.add(Path.of(requireInlineValue(arg, "--files=")));
            } else {
                throw new IllegalArgumentException("Unknown or unexpected argument: " + arg);
            }
        }

        return new ParsedArgs(backend, catalog, propsFile, root, List.copyOf(files), Map.copyOf(cliProps), help);
    }

    private static String requireValue(String[] args, int index, String flag) {
        if (index >= args.length || args[index].startsWith("--")) {
            throw new IllegalArgumentException("Missing value for " + flag);
        }
        return args[index];
    }

    private static String requireInlineValue(String arg, String prefix) {
        String value = arg.substring(prefix.length());
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Missing value for " + prefix.substring(0, prefix.length() - 1));
        }
        return value;
    }

    private static void putProperty(Map<String, String> target, String keyValue) {
        int eq = keyValue.indexOf('=');
        if (eq <= 0) {
            throw new IllegalArgumentException("Invalid --prop value (expected key=value): " + keyValue);
        }
        String key = keyValue.substring(0, eq).trim();
        if (key.isEmpty()) {
            throw new IllegalArgumentException("Property key must not be blank in --prop: " + keyValue);
        }
        target.put(key, keyValue.substring(eq + 1));
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        if (fallback != null && !fallback.isBlank()) {
            return fallback.trim();
        }
        return null;
    }

    private static void closeQuietly(Catalog catalog, PrintStream err) {
        if (catalog instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception e) {
                err.println("Warning: Failed closing Iceberg catalog: " + e.getMessage());
            }
        }
    }

    private static void printUsage(PrintStream out) {
        out.println("Usage: LakehouseCli --backend <id> --catalog <name> [--root <dir>] [--files <path...>] [--props-file <path>] [--prop <key=value>]...");
    }

    private record ParsedArgs(
            String backend,
            String catalog,
            Path propsFile,
            Path root,
            List<Path> files,
            Map<String, String> cliProps,
            boolean help
    ) {}
}
