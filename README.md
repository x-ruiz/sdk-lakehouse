# Lakehouse SDK (`sdk.lakehouse`)

A multi-module **Java 17** SDK for declarative GitOps management of lakehouse namespaces and tables across Apache Iceberg catalogs. Designed for platform pipelines (Airflow, Argo, Spark, CI/CD) so a **single unified pipeline codebase** can deploy identical YAML definitions to local Docker REST + MinIO, AWS Iceberg REST, or Google Cloud BigLake Iceberg REST simply by swapping environment configuration and dropping in the target cloud SPI plugin JAR.

---

## Core Design Principles

- **Acyclic, Self-Validating Domain Models (`lakehouse-core`):** Composable immutable Java 17 `record`s (`CatalogModel` ← `NamespaceModel` ← `TableModel` → `ColumnModel`) with a closed canonical `ColumnType` enum and zero engine or serialization dependencies.
- **Encapsulated Template-Method Managers:** `TableManager` and `NamespaceManager` are `abstract` base classes whose `public final` `Path`-based methods own YAML parsing and validation via package-private `FileModelManager` / `YamlFileModelManager`—preventing calling libraries from bypassing validation or touching parsers directly.
- **Platform-Provisioned Catalogs & Strict Parent Checks:** Catalogs are provisioned externally by platform infrastructure (never via YAML). Managers enforce exact `catalog.name()` identity (`CatalogNotFoundException` on cross-environment mismatch) and never silently auto-create missing catalogs or namespaces (`NamespaceNotFoundException`).
- **Cloud-Isolated `ServiceLoader` SPI Plugins:** `lakehouse-iceberg` has zero AWS or GCP dependencies. Cloud-specific `FileIO` bundles and catalog providers live in thin sibling JARs (`lakehouse-iceberg-aws`, `lakehouse-iceberg-gcp`) discovered at runtime via `java.util.ServiceLoader`, keeping Spark/pipeline shaded fat JARs lean and conflict-free.

---

## Architecture Overview

### Multi-Module & SPI Plugin Architecture

```mermaid
%%{init: {"theme": "base", "themeCSS": "svg { background-color: #09090B !important; border-radius: 8px; }", "themeVariables": {"darkMode": true, "background": "#09090B", "mainBkg": "#18181B", "textColor": "#F4F4F5", "primaryColor": "#18181B", "primaryTextColor": "#F4F4F5", "primaryBorderColor": "#7C3AED", "lineColor": "#A855F7", "secondaryColor": "#16141F", "tertiaryColor": "#0F0F14", "edgeLabelBackground": "#18181B", "clusterBkg": "#0F0F14", "clusterBorder": "#52525B", "titleColor": "#D8B4FE", "fontFamily": "Inter, ui-sans-serif, system-ui, -apple-system, sans-serif", "fontSize": "13px"}, "flowchart": {"curve": "basis", "nodeSpacing": 42, "rankSpacing": 56, "padding": 14}}}%%
flowchart TB
    subgraph Pipeline["1. Unified Platform Pipeline (Airflow / Argo / Spark)"]
        ENV(["Environment Config\nCATALOG_BACKEND · CATALOG_NAME\nlocal_minio | aws_rest | gcp_biglake | in_memory"])
        YAML[("User GitOps Files\ndomain.yaml & table.yaml")]
    end

    subgraph Core["2. lakehouse-core (Pure Java 17 — Engine-Agnostic)"]
        MOD["core.model\nLakehouseModel sealed · ColumnType\nCatalog -> Namespace -> Table -> Column"]
        MGR["core.manager\nTableManager · NamespaceManager · abstract\nYamlFileModelManager · pkg-private"]
        EXC["core.exception\nLakehouseException Hierarchy\nCatalogNotFound · NamespaceNotFound\nModelParse · CatalogOperation"]
    end

    subgraph Iceberg["3. lakehouse-iceberg (Cloud-Agnostic — iceberg-core 1.10.1)"]
        FAC["iceberg.catalog · ServiceLoader SPI\nIcebergCatalogFactory · Provider SPI\nBuilt-in: in_memory · generic"]
        ITM["iceberg Adapters\nIcebergTableManager · IcebergNamespaceManager\nIcebergTypeMapper · pkg-private"]
    end

    subgraph AwsPlugin["4a. lakehouse-iceberg-aws (Local / AWS Jobs Only)"]
        AWS["iceberg.aws + iceberg-aws · S3FileIO\nLocalMinioCatalogProvider · local_minio\nAwsRestCatalogProvider · aws_rest\nMETA-INF/services SPI"]
    end

    subgraph GcpPlugin["4b. lakehouse-iceberg-gcp (GCP BigLake Jobs Only)"]
        GCP["iceberg.gcp + iceberg-gcp · GCSFileIO\nGcpBigLakeCatalogProvider · gcp_biglake\nNative GoogleAuthManager\nMETA-INF/services SPI"]
    end

    ENV ==>|"backend + props"| FAC
    YAML ==>|"Path inputs"| ITM

    FAC -.->|"ServiceLoader classpath scan"| AWS
    FAC -.->|"ServiceLoader classpath scan"| GCP
    FAC ==>|"org.apache.iceberg.catalog.Catalog"| ITM

    ITM -->|"extends template managers"| MGR
    MGR -->|"parses & validates"| MOD
    MGR -.->|"deterministic failures"| EXC
    MOD -.->|"invariant violations"| EXC

    classDef core fill:#2E1065,stroke:#A855F7,stroke-width:2px,color:#F5F3FF
    classDef service fill:#18181B,stroke:#7C3AED,stroke-width:1.5px,color:#F4F4F5
    classDef store fill:#09090B,stroke:#C084FC,stroke-width:1.5px,color:#EDE9FE
    classDef external fill:#27272A,stroke:#71717A,stroke-width:1.5px,color:#E4E4E7
    classDef async fill:#1E1B2E,stroke:#6B7280,stroke-width:1.25px,stroke-dasharray:4 3,color:#D4D4D8
    classDef guard fill:#3B0764,stroke:#E879F9,stroke-width:2px,stroke-dasharray:5 3,color:#FAF5FF

    class ENV external
    class YAML store
    class FAC,MGR core
    class ITM,MOD service
    class EXC guard
    class AWS,GCP async

    style Pipeline fill:#18181B,stroke:#52525B,stroke-width:1.25px,stroke-dasharray:5 4,color:#A1A1AA
    style Core fill:#0F0F14,stroke:#52525B,stroke-width:1.5px,color:#D8B4FE
    style Iceberg fill:#16141F,stroke:#6D28D9,stroke-width:1.25px,stroke-dasharray:4 3,color:#C4B5FD
    style AwsPlugin fill:#0F0F14,stroke:#52525B,stroke-width:1.5px,color:#D8B4FE
    style GcpPlugin fill:#0F0F14,stroke:#52525B,stroke-width:1.5px,color:#D8B4FE
```

### Runtime Execution Flow (Template Method + SPI)

```mermaid
%%{init: {"theme": "base", "themeCSS": "svg { background-color: #09090B !important; border-radius: 8px; }", "themeVariables": {"darkMode": true, "background": "#09090B", "mainBkg": "#18181B", "textColor": "#F4F4F5", "primaryColor": "#18181B", "primaryTextColor": "#F4F4F5", "primaryBorderColor": "#7C3AED", "lineColor": "#A855F7", "actorBkg": "#18181B", "actorBorder": "#7C3AED", "actorTextColor": "#F4F4F5", "actorLineColor": "#52525B", "signalColor": "#A855F7", "signalTextColor": "#E4E4E7", "labelBoxBkgColor": "#2E1065", "labelBoxBorderColor": "#A855F7", "labelTextColor": "#F5F3FF", "loopTextColor": "#D8B4FE", "noteBkgColor": "#1E1B2E", "noteBorderColor": "#6D28D9", "noteTextColor": "#EDE9FE", "activationBkgColor": "#4C1D95", "activationBorderColor": "#C084FC", "sequenceNumberColor": "#FAF5FF", "fontFamily": "Inter, ui-sans-serif, system-ui, -apple-system, sans-serif", "fontSize": "13px"}}}%%
sequenceDiagram
    autonumber
    participant Pipe as Pipeline (Airflow / Argo)
    participant Fac as IcebergCatalogFactory
    participant SL as Java ServiceLoader
    participant Prov as Cloud CatalogProvider (AWS / MinIO / GCP)
    participant Mgr as IcebergTableManager (extends TableManager)
    participant Cat as Iceberg RESTCatalog

    Pipe->>+Fac: loadCatalog(backend, CatalogModel("data_lake"), envProps)
    Fac->>SL: ServiceLoader.load(IcebergCatalogProvider.class)
    SL-->>Fac: Providers discovered from deployed plugin JARs
    Fac->>+Prov: loadCatalog(CatalogModel("data_lake"), envProps)
    Prov->>Prov: Validate required keys & apply cloud defaults (FileIO / Auth)
    Prov->>Cat: CatalogUtil.buildIcebergCatalog("data_lake", resolvedProps, null)
    deactivate Prov
    deactivate Fac
    Cat-->>Pipe: Initialized Catalog

    Pipe->>Mgr: new IcebergTableManager(catalog)
    Pipe->>+Mgr: createTable(Path.of("table.yaml"))
    Note over Mgr: TableManager.createTable (final) parses & validates YAML via package-private YamlFileModelManager
    Mgr->>Mgr: Verify catalog.name().equals(model.catalog().name())
    Mgr->>Cat: Check namespaceExists -> tableExists -> createTable(Schema, PartitionSpec)
    Cat-->>-Pipe: Idempotent success (or CatalogNotFound / NamespaceNotFound)
```

---

## Module Layout

| Module | Artifact ID | Dependencies | Responsibilities |
| :--- | :--- | :--- | :--- |
| **Root Reactor** | `sdk.lakehouse` (`pom`) | Centralizes `<iceberg.version>` (`1.10.1`), Jackson, JUnit 5, AssertJ | Multi-module build & dependency management |
| **Core Contracts** | `lakehouse-core` | Jackson YAML, Log4j2 *(zero Iceberg/Spark/cloud deps)* | Immutable models (`core.model`), Template-Method managers + package-private YAML file manager (`core.manager`), exception hierarchy (`core.exception`) |
| **Iceberg Adapter** | `lakehouse-iceberg` | `lakehouse-core`, `iceberg-core` *(zero AWS/GCP deps)* | `IcebergTableManager`, `IcebergNamespaceManager`, package-private `IcebergTypeMapper`, `IcebergCatalogProvider` SPI, `IcebergCatalogFactory`, built-in `in_memory` & `generic` providers |
| **AWS / MinIO Plugin** | `lakehouse-iceberg-aws` | `lakehouse-iceberg`, `iceberg-aws`, `iceberg-aws-bundle` | `LocalMinioCatalogProvider` (`local_minio`), `AwsRestCatalogProvider` (`aws_rest`), opt-in Docker REST + MinIO IT |
| **GCP BigLake Plugin** | `lakehouse-iceberg-gcp` | `lakehouse-iceberg`, `iceberg-gcp`, `iceberg-gcp-bundle` | `GcpBigLakeCatalogProvider` (`gcp_biglake` with `GCSFileIO` + native `GoogleAuthManager`), opt-in BigLake REST IT |

---

## Declarative YAML Formats

**Domain YAML (`domain.yaml`):**
```yaml
schema_version: 1
domain: financial_market_data
business_function: "Financial market performance analytics"
owner_group: tbd@example.com
description: "Single stock, ETF, and mutual fund performance data (price, shares sold, market cap, etc.)"
ingestion:
  enable_streaming: true
```

*Namespace binding:* `NamespaceManager.createNamespace(CatalogModel, Path)` and `namespaceExists(CatalogModel, Path)` take the target `CatalogModel` from your pipeline/environment config, read `domain` as the namespace name, and ignore other domain metadata fields.

**Table YAML (`table.yaml`):**
```yaml
catalog: data_lake
namespace: market_data
tableName: transactions
description: Settled transactions.
columns:
  - name: date
    type: DATE
    nullable: false
    description: Settlement date.
  - name: id
    type: BIGINT
    nullable: false
    description: Unique transaction id.
  - name: amount
    type: DECIMAL(18,4)
    nullable: true
    description: Settled amount in account currency.
partitionColumn: date
```

*Supported types:* `STRING`, `INT`, `BIGINT`, `FLOAT`, `DOUBLE`, `DECIMAL(p,s)` (required, `1 ≤ p ≤ 38`, `0 ≤ s ≤ p`), `BOOLEAN`, `DATE`, `TIME`, `TIMESTAMP` (Iceberg `timestamptz`), `TIMESTAMP_NTZ` (Iceberg `timestamp`), `BINARY`, `UUID`. Required table and column `description` (1–1024 characters, every table and every column) become the Iceberg `comment` table property and field doc. Omitted `nullable` defaults to `true`; omitted `partitionColumn` creates an unpartitioned table.

---

## Calling the SDK

### From a pipeline / GitHub Actions (CLI)

`lakehouse-iceberg` ships a cloud-agnostic CLI (`LakehouseCli`; `Main` delegates to it). Each invocation does **one operation on one file**: `create-namespace` applies a `domain.yaml`, `create-table` applies a single table YAML (`table.yaml`, `table_*.yaml`, any name). Discovery and ordering (namespaces before tables) are owned by your platform repo's workflow. Both commands are idempotent, and `create-table` never creates a missing namespace.

**Releases:** pushing a tag `vX.Y.Z` runs `.github/workflows/release.yml`, which tests the build and attaches the two shaded jars (`lakehouse-iceberg-*.jar` and `lakehouse-iceberg-gcp-*.jar`) to a GitHub Release. Put both on the classpath and run `x.ruiz.playground.data.engineering.lakehouse.iceberg.LakehouseCli`; pin the tag in your pipeline.

| Flag | Env fallback | Required | Notes |
| :--- | :--- | :--- | :--- |
| `create-namespace` \| `create-table` | — | Yes | First argument |
| `--backend <id>` | `LAKEHOUSE_CATALOG_BACKEND` | Yes | `in_memory`, `generic`, `local_minio`, `aws_rest`, `gcp_biglake` |
| `--catalog <name>` | `LAKEHOUSE_CATALOG_NAME` | Yes | Must equal the `catalog` in the table YAML |
| `--file <path>` | — | Yes | The one YAML file to apply |
| `--prop key=value` (repeatable) | `LAKEHOUSE_PROP_<KEY>` (`_` becomes `.`, lowercased) | Backend-dependent | Overrides `--props-file`, which overrides env |
| `--props-file <path>` | — | No | Java `.properties` file |

Exit code is `0` on success and non-zero on bad arguments, a missing file, parse or validation errors, or catalog errors; the offending file path is printed to stderr.

```bash
mvn -q package -DskipTests
# Cloud plugin JARs (aws / gcp) go on the classpath next to lakehouse-iceberg to enable their backends.
CLI="java -cp lakehouse-iceberg/target/lakehouse-iceberg-1.0-SNAPSHOT.jar x.ruiz.playground.data.engineering.lakehouse.iceberg.LakehouseCli"
$CLI create-namespace --backend in_memory --catalog data_lake --file data-repo/market_data/domain.yaml
$CLI create-table     --backend in_memory --catalog data_lake --file data-repo/market_data/table_transactions.yaml
```

Example workflow steps (BigLake; cloud auth handled by `google-github-actions/auth`). The workflow orders the steps:

```yaml
env:
  CLI: >-
    java -cp lakehouse-iceberg-1.0-SNAPSHOT.jar:lakehouse-iceberg-gcp-1.0-SNAPSHOT.jar
    x.ruiz.playground.data.engineering.lakehouse.iceberg.LakehouseCli
  LAKEHOUSE_CATALOG_BACKEND: gcp_biglake
  LAKEHOUSE_CATALOG_NAME: ${{ vars.CATALOG_NAME }}
  LAKEHOUSE_PROP_WAREHOUSE: ${{ vars.WAREHOUSE }}
  LAKEHOUSE_PROP_GCP_PROJECT: ${{ vars.GCP_PROJECT }}
steps:
  - run: $CLI create-namespace --file data-repo/market_data/domain.yaml
  - run: $CLI create-table --file data-repo/market_data/table_transactions.yaml
```

Check each backend's provider for its required property keys.

### From Java

```java
CatalogModel catalog = new CatalogModel("data_lake");
Catalog iceberg = IcebergCatalogFactory.loadCatalog("in_memory", catalog, Map.of());
new IcebergNamespaceManager(iceberg).createNamespace(catalog, Path.of("domain.yaml"));
new IcebergTableManager(iceberg).createTable(Path.of("table_transactions.yaml"));
```

---

## Build, Test & Local Sandbox

### 1. Run All Unit Tests & Strict Javadoc Validation (No Docker / Cloud Creds Needed)
```bash
mvn clean test
mvn test javadoc:javadoc -Ddoclint=all
```

### 2. Run Opt-In Local Docker REST + MinIO Integration Test
Start the local sandbox (`iceberg-rest` on `:8181`, MinIO on `:9000` / `:9001`, Spark Iceberg):
```bash
docker compose up -d
mvn test -pl lakehouse-iceberg-aws -am \
  -Dtest=IcebergRestCatalogIT \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Inspect created namespaces and tables via Spark SQL:
```bash
docker exec -it spark-iceberg spark-sql
```
```sql
SHOW NAMESPACES;
SHOW TABLES IN demo.market_data;
DESCRIBE TABLE EXTENDED demo.market_data.transactions;
```

### 3. Run Opt-In Live GCP BigLake REST Integration Test
Requires active Google Application Default Credentials (`gcloud auth application-default login` or workload identity):
```bash
mvn test -pl lakehouse-iceberg-gcp -am \
  -Dtest=BigLakeRestCatalogIT \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dbiglake.warehouse=gs://your-bucket/ \
  -Dbiglake.project=your-gcp-project-id
```

---

## Specifications (Spec-Driven Development)

- [specs/00_project_structure_and_organization.md](specs/00_project_structure_and_organization.md) — Multi-module layout, package roles, visibility, and naming governance.
- [specs/01_lakehouse_core_domain_models.md](specs/01_lakehouse_core_domain_models.md) — Composable immutable domain models, canonical `ColumnType`, and exception hierarchy.
- [specs/02_lakehouse_core_managers_and_yaml.md](specs/02_lakehouse_core_managers_and_yaml.md) — Engine-agnostic Template-Method managers and encapsulated YAML parsing.
- [specs/03_iceberg_core_adapter_and_spi.md](specs/03_iceberg_core_adapter_and_spi.md) — Cloud-agnostic Iceberg adapter, `ServiceLoader` catalog SPI, and built-in providers.
- [specs/04_iceberg_aws_plugin.md](specs/04_iceberg_aws_plugin.md) — Thin `lakehouse-iceberg-aws` SPI plugin (`local_minio`, `aws_rest`) and opt-in Docker IT.
- [specs/05_iceberg_gcp_biglake_plugin.md](specs/05_iceberg_gcp_biglake_plugin.md) — Thin `lakehouse-iceberg-gcp` BigLake REST SPI plugin (`GCSFileIO` + `GoogleAuthManager`) and Iceberg `1.10.1` upgrade.
- [specs/06_column_types_and_documentation.md](specs/06_column_types_and_documentation.md) — Parameterized column types (`DECIMAL(p,s)`, `FLOAT`, `TIME`, `TIMESTAMP_NTZ`, `BINARY`, `UUID`) and documentation.
- [specs/07_required_descriptions.md](specs/07_required_descriptions.md) — Mandatory table and column descriptions.
- [specs/08_domain_yaml_namespace_manager.md](specs/08_domain_yaml_namespace_manager.md) — `domain.yaml` namespace parsing and pipeline-supplied `CatalogModel` binding.
- [specs/09_pipeline_cli_and_github_actions_bridge.md](specs/09_pipeline_cli_and_github_actions_bridge.md) — Single-operation pipeline CLI (`create-namespace` / `create-table`).

---

## Changelog

| Date | Change | Scope / Details |
| :--- | :--- | :--- |
| `2026-12-11` | **Tagged releases of the CLI jars** | Added `.github/workflows/release.yml`: a `vX.Y.Z` tag runs `mvn verify` and publishes the shaded `lakehouse-iceberg` and `lakehouse-iceberg-gcp` jars as GitHub Release assets for pipelines to pin. |
| `2026-12-09` | **Pipeline CLI** | Added `LakehouseCli` in `lakehouse-iceberg` with single-operation `create-namespace` and `create-table` subcommands (flags/env/props config, CI exit codes); ordering is left to the calling workflow; `Main` delegates to it; `Spec 09`. |
| `2026-12-09` | **`domain.yaml` namespace parsing** | Replaced `namespace.yaml` with `domain.yaml` in `NamespaceManager` (`createNamespace(CatalogModel, Path)` / `namespaceExists(CatalogModel, Path)`); `domain` maps to the namespace name, `CatalogModel` comes from the pipeline, and extra domain metadata keys are ignored (breaking); `Spec 08`. |
| `2026-12-07` | **Required descriptions** | Table and column `description` are now mandatory and enforced in `TableModel`/`ColumnModel`; the description-less constructors are removed (breaking); `Spec 07`. |
| `2026-12-07` | **Parameterized column types and descriptions** | Added `FLOAT`, `TIME`, `TIMESTAMP_NTZ`, `BINARY`, `UUID`, required `DECIMAL(p,s)` (bare `DECIMAL` is now rejected, breaking), and optional table/column descriptions mapped to Iceberg; `Spec 06`. |
