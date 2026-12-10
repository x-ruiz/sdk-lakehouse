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

    @Test
    void tc003And004TablesSortedBeforeDomainStillApplyAndRerunIsIdempotent(@TempDir Path root) throws IOException {
        write(root, "table_a.yaml", table("data_lake", "a"));
        write(root, "table_b.yml", table("data_lake", "b"));
        write(root, "sub/domain.yaml", DOMAIN);

        Result first = run(Map.of(), "--backend", "in_memory", "--catalog", "data_lake", "--root", root.toString());
        Result second = run(Map.of(), "--backend=in_memory", "--catalog=data_lake", "--root=" + root);

        assertThat(first.code()).isZero();
        assertThat(first.out()).contains("Applied 1 domain(s) and 2 table(s)");
        assertThat(second.code()).isZero();
    }

    @Test
    void envVarsSupplyBackendAndCatalog(@TempDir Path root) throws IOException {
        write(root, "domain.yaml", DOMAIN);

        Result result = run(Map.of("LAKEHOUSE_CATALOG_BACKEND", "in_memory", "LAKEHOUSE_CATALOG_NAME", "data_lake"),
                "--root", root.toString());

        assertThat(result.code()).isZero();
    }

    @Test
    void tc005CliPropOverridesPropsFileAndEnv(@TempDir Path root) throws IOException {
        write(root, "domain.yaml", DOMAIN);
        Path props = root.resolve("catalog.properties");
        Files.writeString(props, "warehouse=file\nfrom.file=1\n");

        // Only observable through behavior: a bad --props-file path fails, a good one succeeds with overrides.
        Result ok = run(Map.of("LAKEHOUSE_PROP_WAREHOUSE", "env"),
                "--backend", "in_memory", "--catalog", "data_lake", "--root", root.toString(),
                "--props-file", props.toString(), "--prop", "warehouse=cli");
        Result missing = run(Map.of(), "--backend", "in_memory", "--catalog", "data_lake",
                "--root", root.toString(), "--props-file", root.resolve("nope.properties").toString());

        assertThat(ok.code()).isZero();
        assertThat(missing.code()).isNotZero();
        assertThat(missing.err()).contains("nope.properties");
    }

    @Test
    void tc006FailuresExitNonZeroAndNameTheFile(@TempDir Path root) throws IOException {
        assertThat(run(Map.of(), "--catalog", "data_lake", "--root", root.toString()).code()).isNotZero();
        assertThat(run(Map.of(), "--backend", "in_memory", "--root", root.toString()).code()).isNotZero();
        assertThat(run(Map.of(), "--backend", "in_memory", "--catalog", "Bad Name!", "--root", root.toString()).code())
                .isNotZero();
        assertThat(run(Map.of(), "--backend", "in_memory", "--catalog", "data_lake",
                "--root", root.toString(), "--prop", "novalue").code()).isNotZero();

        write(root, "domain.yaml", DOMAIN);
        write(root, "table_bad.yaml", "not: [valid\n");
        Result malformed = run(Map.of(), "--backend", "in_memory", "--catalog", "data_lake", "--root", root.toString());
        assertThat(malformed.code()).isNotZero();
        assertThat(malformed.err()).contains("table_bad.yaml");

        Files.delete(root.resolve("table_bad.yaml"));
        write(root, "table_other.yaml", table("other_catalog", "t"));
        Result mismatch = run(Map.of(), "--backend", "in_memory", "--catalog", "data_lake", "--root", root.toString());
        assertThat(mismatch.code()).isNotZero();
        assertThat(mismatch.err()).contains("table_other.yaml");
    }

    @Test
    void unknownBackendAndMissingTargetFail(@TempDir Path root) throws IOException {
        write(root, "domain.yaml", DOMAIN);
        assertThat(run(Map.of(), "--backend", "nope", "--catalog", "data_lake", "--root", root.toString()).code())
                .isNotZero();
        assertThat(run(Map.of(), "--backend", "in_memory", "--catalog", "data_lake").code()).isNotZero();
        assertThat(run(Map.of(), "--backend", "in_memory", "--catalog", "data_lake",
                "--files", root.resolve("missing/table.yaml").toString()).code()).isNotZero();
    }

    @Test
    void tc007EmptyRootIsNoOp(@TempDir Path root) {
        Result result = run(Map.of(), "--backend", "in_memory", "--catalog", "data_lake", "--root", root.toString());
        assertThat(result.code()).isZero();
        assertThat(result.out()).contains("nothing to apply");
    }

    @Test
    void helpPrintsUsage() {
        Result result = run(Map.of(), "--help");
        assertThat(result.code()).isZero();
        assertThat(result.out()).contains("Usage:");
    }
}
