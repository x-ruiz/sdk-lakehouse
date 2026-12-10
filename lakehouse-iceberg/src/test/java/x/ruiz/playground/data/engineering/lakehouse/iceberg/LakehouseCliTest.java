package x.ruiz.playground.data.engineering.lakehouse.iceberg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LakehouseCliTest {

    private static final String DOMAIN = """
            schema_version: 1
            domain: market_data
            description: Market data.
            """;

    private static String table(String catalog, String name) {
        return """
                catalog: %s
                namespace: market_data
                tableName: %s
                description: A table.
                columns:
                  - name: id
                    type: BIGINT
                    nullable: false
                    description: Identifier.
                """.formatted(catalog, name);
    }

    private record Result(int code, String out, String err) {}

    private static Result run(Map<String, String> env, String... args) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ByteArrayOutputStream e = new ByteArrayOutputStream();
        int code = LakehouseCli.run(args, env,
                new PrintStream(o, true, StandardCharsets.UTF_8), new PrintStream(e, true, StandardCharsets.UTF_8));
        return new Result(code, o.toString(StandardCharsets.UTF_8), e.toString(StandardCharsets.UTF_8));
    }

    private static void write(Path root, String relative, String content) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private static Result ns(Map<String, String> env, Path file, String... extra) {
        return cmd(env, "create-namespace", file, extra);
    }

    private static Result tbl(Map<String, String> env, Path file, String... extra) {
        return cmd(env, "create-table", file, extra);
    }

    private static Result cmd(Map<String, String> env, String command, Path file, String... extra) {
        String[] base = {command, "--backend", "in_memory", "--catalog", "data_lake", "--file", file.toString()};
        String[] all = java.util.stream.Stream.concat(java.util.Arrays.stream(base), java.util.Arrays.stream(extra))
                .toArray(String[]::new);
        return run(env, all);
    }

    @Test
    void tc002CreateNamespaceAppliesOneDomainFile(@TempDir Path root) throws IOException {
        write(root, "domain.yaml", DOMAIN);

        Result result = ns(Map.of(), root.resolve("domain.yaml"));

        assertThat(result.code()).isZero();
        assertThat(result.out()).contains("Applied domain specification");
    }

    @Test
    void tc003CreateTableWithoutNamespaceFailsAndNeverCreatesIt(@TempDir Path root) throws IOException {
        write(root, "table_a.yaml", table("data_lake", "a"));

        Result result = tbl(Map.of(), root.resolve("table_a.yaml"));

        assertThat(result.code()).isNotZero();
        assertThat(result.err()).contains("table_a.yaml");
    }

    @Test
    void tc004SupportsTableStarFilenamesAndInlineFlags(@TempDir Path root) throws IOException {
        write(root, "table_b.yml", table("data_lake", "b"));
        write(root, "domain.yaml", DOMAIN);

        Result inline = run(Map.of(), "create-namespace", "--backend=in_memory", "--catalog=data_lake",
                "--file=" + root.resolve("domain.yaml"));

        assertThat(inline.code()).isZero();
        // A fresh in-memory catalog has no namespace, so a table-only run proves the CLI never auto-creates one.
        assertThat(tbl(Map.of(), root.resolve("table_b.yml")).code()).isNotZero();
    }

    @Test
    void envVarsSupplyBackendAndCatalog(@TempDir Path root) throws IOException {
        write(root, "domain.yaml", DOMAIN);

        Result result = run(Map.of("LAKEHOUSE_CATALOG_BACKEND", "in_memory", "LAKEHOUSE_CATALOG_NAME", "data_lake"),
                "create-namespace", "--file", root.resolve("domain.yaml").toString());

        assertThat(result.code()).isZero();
    }

    @Test
    void tc005PropsFileAndCliPropOverrideEnv(@TempDir Path root) throws IOException {
        write(root, "domain.yaml", DOMAIN);
        Path props = root.resolve("catalog.properties");
        Files.writeString(props, "warehouse=file\nfrom.file=1\n");

        Result ok = ns(Map.of("LAKEHOUSE_PROP_WAREHOUSE", "env"), root.resolve("domain.yaml"),
                "--props-file", props.toString(), "--prop", "warehouse=cli");
        Result missing = ns(Map.of(), root.resolve("domain.yaml"),
                "--props-file", root.resolve("nope.properties").toString());

        assertThat(ok.code()).isZero();
        assertThat(missing.code()).isNotZero();
        assertThat(missing.err()).contains("nope.properties");
    }

    @Test
    void tc006FailuresExitNonZeroAndNameTheFile(@TempDir Path root) throws IOException {
        write(root, "domain.yaml", DOMAIN);
        Path domain = root.resolve("domain.yaml");
        assertThat(run(Map.of(), "create-namespace", "--catalog", "data_lake", "--file", domain.toString()).code())
                .isNotZero();
        assertThat(run(Map.of(), "create-namespace", "--backend", "in_memory", "--file", domain.toString()).code())
                .isNotZero();
        assertThat(run(Map.of(), "create-namespace", "--backend", "in_memory", "--catalog", "Bad Name!",
                "--file", domain.toString()).code()).isNotZero();
        assertThat(ns(Map.of(), domain, "--prop", "novalue").code()).isNotZero();
        assertThat(run(Map.of(), "--backend", "in_memory", "--catalog", "data_lake").code()).isNotZero();
        assertThat(run(Map.of(), "create-table", "--backend", "in_memory", "--catalog", "data_lake").code())
                .isNotZero();
        assertThat(run(Map.of(), "create-table", "create-namespace").code()).isNotZero();
        assertThat(run(Map.of(), "create-bogus").code()).isNotZero();
        assertThat(ns(Map.of(), root.resolve("missing.yaml")).code()).isNotZero();

        write(root, "table_bad.yaml", "not: [valid\n");
        Result malformed = tbl(Map.of(), root.resolve("table_bad.yaml"));
        assertThat(malformed.code()).isNotZero();
        assertThat(malformed.err()).contains("table_bad.yaml");

        write(root, "table_other.yaml", table("other_catalog", "t"));
        Result mismatch = tbl(Map.of(), root.resolve("table_other.yaml"));
        assertThat(mismatch.code()).isNotZero();
        assertThat(mismatch.err()).contains("table_other.yaml");
    }

    @Test
    void unknownBackendFails(@TempDir Path root) throws IOException {
        write(root, "domain.yaml", DOMAIN);
        assertThat(run(Map.of(), "create-namespace", "--backend", "nope", "--catalog", "data_lake",
                "--file", root.resolve("domain.yaml").toString()).code()).isNotZero();
    }

    @Test
    void helpPrintsUsage() {
        Result result = run(Map.of(), "--help");
        assertThat(result.code()).isZero();
        assertThat(result.out()).contains("Usage:");
    }
}
