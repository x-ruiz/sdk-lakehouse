package x.ruiz.playground.data.engineering.lakehouse.core.manager;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidCatalogModelException;
import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidNamespaceModelException;
import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidTableModelException;
import x.ruiz.playground.data.engineering.lakehouse.core.exception.ModelParseException;
import x.ruiz.playground.data.engineering.lakehouse.core.model.CatalogModel;
import x.ruiz.playground.data.engineering.lakehouse.core.model.ColumnModel;
import x.ruiz.playground.data.engineering.lakehouse.core.model.DataType;
import x.ruiz.playground.data.engineering.lakehouse.core.model.NamespaceModel;
import x.ruiz.playground.data.engineering.lakehouse.core.model.TableModel;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class YamlFileModelManagerTest {

    private static final CatalogModel DATA_LAKE = new CatalogModel("data_lake");
    private final FileModelManager fileModelManager = YamlFileModelManager.INSTANCE;

    @Test
    void tc001ParsesValidTableYamlFixture() throws URISyntaxException {
        Path fixture = resourcePath("/table.yaml");

        TableModel spec = fileModelManager.parseTable(fixture);

        assertThat(spec.fullyQualifiedName()).isEqualTo("data_lake.market_data.transactions");
        assertThat(spec.catalog()).isEqualTo(new CatalogModel("data_lake"));
        assertThat(spec.catalog().fullyQualifiedName()).isEqualTo("data_lake");
        assertThat(spec.namespace()).isEqualTo(new NamespaceModel(new CatalogModel("data_lake"), "market_data"));
        assertThat(spec.namespace().fullyQualifiedName()).isEqualTo("data_lake.market_data");
        assertThat(spec.name()).isEqualTo("transactions");
        assertThat(spec.isPartitioned()).isTrue();
        assertThat(spec.partitionColumn()).isEqualTo("date");
        assertThat(spec.partitionColumnOptional()).contains("date");
        assertThat(spec.columns()).containsExactly(
                new ColumnModel("date", DataType.parse("DATE"), false, "Test column."),
                new ColumnModel("id", DataType.parse("BIGINT"), false, "Test column."),
                new ColumnModel("amount", DataType.parse("DECIMAL(38,9)"), true, "Test column.")
        );
    }

    @Test
    void tc002SupportsUnpartitionedTableAndDefaultsOmittedNullableToTrue(@TempDir Path tempDir) throws IOException {
        Path yaml = tempDir.resolve("unpartitioned.yaml");
        Files.writeString(yaml, """
                catalog: data_lake
                namespace: market_data
                tableName: quotes
                description: Test table.
                columns:
                  - name: symbol
                    description: Test column.
                    type: STRING
                  - name: price
                    description: Test column.
                    type: DOUBLE
                    nullable: false
                """);

        TableModel spec = fileModelManager.parseTable(yaml);

        assertThat(spec.isPartitioned()).isFalse();
        assertThat(spec.partitionColumnOptional()).isEmpty();
        assertThat(spec.columns()).containsExactly(
                new ColumnModel("symbol", DataType.parse("STRING"), true, "Test column."),
                new ColumnModel("price", DataType.parse("DOUBLE"), false, "Test column.")
        );
    }

    @Test
    void tc003ParsesCaseInsensitiveAndWhitespaceTrimmedColumnTypesFromYaml(@TempDir Path tempDir) throws IOException {
        Path yaml = tempDir.resolve("case_types.yaml");
        Files.writeString(yaml, """
                catalog: data_lake
                namespace: market_data
                tableName: events
                description: Test table.
                columns:
                  - name: event_date
                    description: Test column.
                    type: " date "
                  - name: event_id
                    description: Test column.
                    type: bigint
                """);

        TableModel spec = fileModelManager.parseTable(yaml);

        assertThat(spec.columns()).containsExactly(
                new ColumnModel("event_date", DataType.parse("DATE"), true, "Test column."),
                new ColumnModel("event_id", DataType.parse("BIGINT"), true, "Test column.")
        );
    }

    @Test
    void tc004RejectsInvalidColumnTypeInYaml(@TempDir Path tempDir) throws IOException {
        Path yaml = tempDir.resolve("bad_type.yaml");
        Files.writeString(yaml, """
                catalog: data_lake
                namespace: market_data
                tableName: bad_types
                description: Test table.
                columns:
                  - name: col1
                    description: Test column.
                    type: VARCHR
                """);

        assertThatThrownBy(() -> fileModelManager.parseTable(yaml))
                .isInstanceOf(InvalidTableModelException.class)
                .hasMessageContaining("VARCHR");
    }

    @Test
    void tc005PropagatesSemanticValidationErrorsForInvalidCatalogAndNamespace(@TempDir Path tempDir) throws IOException {
        Path badCatalog = tempDir.resolve("bad_catalog.yaml");
        Files.writeString(badCatalog, """
                catalog: bad.catalog
                namespace: market_data
                tableName: transactions
                description: Test table.
                columns:
                  - name: id
                    description: Test column.
                    type: BIGINT
                """);
        assertThatThrownBy(() -> fileModelManager.parseTable(badCatalog))
                .isInstanceOf(InvalidCatalogModelException.class);

        Path badNamespace = tempDir.resolve("bad_namespace.yaml");
        Files.writeString(badNamespace, """
                catalog: data_lake
                namespace: bad namespace
                tableName: transactions
                description: Test table.
                columns:
                  - name: id
                    description: Test column.
                    type: BIGINT
                """);
        assertThatThrownBy(() -> fileModelManager.parseTable(badNamespace))
                .isInstanceOf(InvalidNamespaceModelException.class);
    }

    @Test
    void tc007AndTc008RejectsNullColumnEntriesAndInvalidPartitionColumnInYaml(@TempDir Path tempDir) throws IOException {
        Path nullColumnEntry = tempDir.resolve("null_col.yaml");
        Files.writeString(nullColumnEntry, """
                catalog: data_lake
                namespace: market_data
                tableName: transactions
                description: Test table.
                columns:
                  - name: id
                    description: Test column.
                    type: BIGINT
                  - null
                """);
        assertThatThrownBy(() -> fileModelManager.parseTable(nullColumnEntry))
                .isInstanceOf(InvalidTableModelException.class);

        Path badPartition = tempDir.resolve("bad_partition.yaml");
        Files.writeString(badPartition, """
                catalog: data_lake
                namespace: market_data
                tableName: transactions
                description: Test table.
                columns:
                  - name: id
                    description: Test column.
                    type: BIGINT
                partitionColumn: missing_col
                """);
        assertThatThrownBy(() -> fileModelManager.parseTable(badPartition))
                .isInstanceOf(InvalidTableModelException.class)
                .hasMessageContaining("missing_col");
    }

    @Test
    void tc009RejectsUnknownYamlPropertyWithJacksonCause(@TempDir Path tempDir) throws IOException {
        Path typoYaml = tempDir.resolve("typo.yaml");
        Files.writeString(typoYaml, """
                catalog: data_lake
                namespace: market_data
                tableName: transactions
                description: Test table.
                columns:
                  - name: date
                    description: Test column.
                    type: DATE
                partitonColumn: date
                """);

        assertThatThrownBy(() -> fileModelManager.parseTable(typoYaml))
                .isInstanceOf(ModelParseException.class)
                .hasCauseInstanceOf(JsonProcessingException.class);
    }

    @Test
    void tc010RejectsNullMissingEmptyCommentOnlyAndMalformedYaml(@TempDir Path tempDir) throws IOException {
        Path missing = tempDir.resolve("does_not_exist.yaml");
        Path empty = tempDir.resolve("empty.yaml");
        Files.writeString(empty, "");
        Path commentOnly = tempDir.resolve("comments.yaml");
        Files.writeString(commentOnly, "# only a comment\n---\n");
        Path malformed = tempDir.resolve("malformed.yaml");
        Files.writeString(malformed, "catalog: [unclosed\nnamespace: : :");

        assertThatThrownBy(() -> fileModelManager.parseTable(null)).isInstanceOf(ModelParseException.class);
        assertThatThrownBy(() -> fileModelManager.parseTable(missing))
                .isInstanceOf(ModelParseException.class)
                .hasCauseInstanceOf(IOException.class);
        assertThatThrownBy(() -> fileModelManager.parseTable(empty)).isInstanceOf(ModelParseException.class);
        assertThatThrownBy(() -> fileModelManager.parseTable(commentOnly)).isInstanceOf(ModelParseException.class);
        assertThatThrownBy(() -> fileModelManager.parseTable(malformed))
                .isInstanceOf(ModelParseException.class)
                .hasCauseInstanceOf(JsonProcessingException.class);

        assertThatThrownBy(() -> fileModelManager.parseNamespace(null, missing))
                .isInstanceOf(InvalidCatalogModelException.class);
        assertThatThrownBy(() -> fileModelManager.parseNamespace(DATA_LAKE, null))
                .isInstanceOf(ModelParseException.class);
        assertThatThrownBy(() -> fileModelManager.parseNamespace(DATA_LAKE, missing))
                .isInstanceOf(ModelParseException.class)
                .hasCauseInstanceOf(IOException.class);
        assertThatThrownBy(() -> fileModelManager.parseNamespace(DATA_LAKE, empty))
                .isInstanceOf(ModelParseException.class);
        assertThatThrownBy(() -> fileModelManager.parseNamespace(DATA_LAKE, commentOnly))
                .isInstanceOf(ModelParseException.class);
        assertThatThrownBy(() -> fileModelManager.parseNamespace(DATA_LAKE, malformed))
                .isInstanceOf(ModelParseException.class)
                .hasCauseInstanceOf(JsonProcessingException.class);
    }

    @Test
    void tc011ParsesValidDomainYamlFixtureAndIgnoresMetadataFields(@TempDir Path tempDir)
            throws URISyntaxException, IOException {
        Path fixture = resourcePath("/domain.yaml");

        NamespaceModel spec = fileModelManager.parseNamespace(DATA_LAKE, fixture);

        assertThat(spec.catalog()).isEqualTo(DATA_LAKE);
        assertThat(spec.catalog().fullyQualifiedName()).isEqualTo("data_lake");
        assertThat(spec.name()).isEqualTo("market_data");
        assertThat(spec.fullyQualifiedName()).isEqualTo("data_lake.market_data");

        Path richDomainYaml = tempDir.resolve("domain.yaml");
        Files.writeString(richDomainYaml, """
                schema_version: 1
                domain: financial_market_data
                business_function: "Financial market performance analytics"
                owner_group: tbd@example.com
                description: "Single stock, ETF, and mutual fund performance data (price, shares sold, market cap, etc.)"
                ingestion:
                  enable_streaming: true
                custom_extra_block:
                  nested: value
                """);

        NamespaceModel richSpec = fileModelManager.parseNamespace(new CatalogModel("prod_lake"), richDomainYaml);
        assertThat(richSpec.catalog()).isEqualTo(new CatalogModel("prod_lake"));
        assertThat(richSpec.name()).isEqualTo("financial_market_data");
        assertThat(richSpec.fullyQualifiedName()).isEqualTo("prod_lake.financial_market_data");
    }

    @Test
    void tc012RejectsMissingDomainBadIdentifierAndLegacyNamespaceYaml(@TempDir Path tempDir) throws IOException {
        Path missingDomain = tempDir.resolve("missing_domain.yaml");
        Files.writeString(missingDomain, """
                schema_version: 1
                owner_group: tbd@example.com
                """);
        assertThatThrownBy(() -> fileModelManager.parseNamespace(DATA_LAKE, missingDomain))
                .isInstanceOf(InvalidNamespaceModelException.class);

        Path legacyNamespaceYaml = tempDir.resolve("namespace.yaml");
        Files.writeString(legacyNamespaceYaml, """
                catalog: data_lake
                namespace: market_data
                """);
        assertThatThrownBy(() -> fileModelManager.parseNamespace(DATA_LAKE, legacyNamespaceYaml))
                .isInstanceOf(InvalidNamespaceModelException.class);

        Path badIdentifier = tempDir.resolve("bad_id.yaml");
        Files.writeString(badIdentifier, """
                domain: market.data
                """);
        assertThatThrownBy(() -> fileModelManager.parseNamespace(DATA_LAKE, badIdentifier))
                .isInstanceOf(InvalidNamespaceModelException.class);
    }

    @Test
    void tc016SupportsConcurrentParsingAcrossMultipleThreads() throws Exception {
        Path fixture = resourcePath("/table.yaml");
        TableModel expected = fileModelManager.parseTable(fixture);

        int threads = 8;
        int invocations = 40;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<TableModel>> tasks = new ArrayList<>(invocations);
            for (int i = 0; i < invocations; i++) {
                tasks.add(() -> fileModelManager.parseTable(fixture));
            }
            List<Future<TableModel>> futures = executor.invokeAll(tasks);
            for (Future<TableModel> future : futures) {
                assertThat(future.get()).isEqualTo(expected);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void tc004ParsesTypedColumnsAndDescriptions(@TempDir Path tempDir) throws IOException {
        Path yaml = tempDir.resolve("described.yaml");
        Files.writeString(yaml, """
                catalog: bronze
                namespace: financial_market_data
                tableName: daily_prices
                description: End-of-day price and volume per listed security.
                columns:
                  - name: ticker
                    type: STRING
                    nullable: false
                    description: Exchange ticker symbol.
                  - name: close_price
                    description: Test column.
                    type: DECIMAL(18,4)
                  - name: market_open_local
                    description: Test column.
                    type: TIMESTAMP_NTZ
                """);

        TableModel spec = fileModelManager.parseTable(yaml);

        assertThat(spec.description()).isEqualTo("End-of-day price and volume per listed security.");
        assertThat(spec.columns()).containsExactly(
                new ColumnModel("ticker", DataType.parse("STRING"), false, "Exchange ticker symbol."),
                new ColumnModel("close_price", DataType.parse("DECIMAL(18,4)"), true, "Test column."),
                new ColumnModel("market_open_local", DataType.parse("TIMESTAMP_NTZ"), true, "Test column.")
        );
    }

    @Test
    void tc002RejectsBareDecimalNamingTheColumn(@TempDir Path tempDir) throws IOException {
        Path yaml = tempDir.resolve("bare_decimal.yaml");
        Files.writeString(yaml, """
                catalog: bronze
                namespace: ns
                tableName: t
                description: Test table.
                columns:
                  - name: amount
                    description: Test column.
                    type: DECIMAL
                """);

        assertThatThrownBy(() -> fileModelManager.parseTable(yaml))
                .isInstanceOf(InvalidTableModelException.class)
                .hasMessageContaining("amount");
    }

    @Test
    void tc005RejectsBlankTableDescription(@TempDir Path tempDir) throws IOException {
        Path yaml = tempDir.resolve("blank_description.yaml");
        Files.writeString(yaml, """
                catalog: bronze
                namespace: ns
                tableName: t
                description: "   "
                columns:
                  - name: id
                    description: Test column.
                    type: INT
                """);

        assertThatThrownBy(() -> fileModelManager.parseTable(yaml))
                .isInstanceOf(InvalidTableModelException.class);
    }

    @Test
    void tc001RejectsColumnWithoutDescriptionNamingTheColumn(@TempDir Path tempDir) throws IOException {
        Path yaml = tempDir.resolve("no_column_description.yaml");
        Files.writeString(yaml, """
                catalog: bronze
                namespace: ns
                tableName: t
                description: Test table.
                columns:
                  - name: amount
                    type: INT
                """);

        assertThatThrownBy(() -> fileModelManager.parseTable(yaml))
                .isInstanceOf(InvalidTableModelException.class)
                .hasMessageContaining("amount");
    }

    @Test
    void tc002RejectsTableWithoutDescription(@TempDir Path tempDir) throws IOException {
        Path yaml = tempDir.resolve("no_table_description.yaml");
        Files.writeString(yaml, """
                catalog: bronze
                namespace: ns
                tableName: orders
                columns:
                  - name: id
                    type: INT
                    description: Test column.
                """);

        assertThatThrownBy(() -> fileModelManager.parseTable(yaml))
                .isInstanceOf(InvalidTableModelException.class)
                .hasMessageContaining("orders");
    }

    @Test
    void spec09Tc001ParsesAnyTableFilenameIdentically(@TempDir Path tempDir) throws IOException {
        String yaml = """
                catalog: data_lake
                namespace: market_data
                tableName: quotes
                description: Quotes.
                columns:
                  - name: id
                    type: BIGINT
                    description: Identifier.
                """;
        for (String name : new String[]{"table.yaml", "table_transactions.yaml", "table_quotes.yml"}) {
            Path file = tempDir.resolve(name);
            Files.writeString(file, yaml);
            assertThat(fileModelManager.parseTable(file).fullyQualifiedName())
                    .isEqualTo("data_lake.market_data.quotes");
        }

        Path unknownKey = tempDir.resolve("table_bad.yaml");
        Files.writeString(unknownKey, yaml + "bogus: 1\n");
        assertThatThrownBy(() -> fileModelManager.parseTable(unknownKey))
                .isInstanceOf(ModelParseException.class);
    }

    private static Path resourcePath(String resource) throws URISyntaxException {
        return Path.of(Objects.requireNonNull(
                YamlFileModelManagerTest.class.getResource(resource),
                "Missing test resource: " + resource
        ).toURI());
    }
}
