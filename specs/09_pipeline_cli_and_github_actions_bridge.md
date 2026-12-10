# Spec 09: Single-Operation Pipeline CLI

| Field | Value |
| :--- | :--- |
| **Status** | `Implemented` |
| **Owner** | Xavier Ruiz |
| **Component** | `lakehouse-iceberg` (CLI Runner) · `lakehouse-core` (Path-agnostic Table Parsing) · Java 17 |
| **Archetype / Tier** | Software Library & CLI Contract · Mini-Spec (`5 REQs`, `6 TCs`) |
| **Footprint (est.)** | ~3 files · ~200 lines (CLI runner, unit tests, docs) |
| **Depends On** | `02`, `03`, `04`, `05`, `07`, `08` |
| **Supersedes** | — |

---

## 1. Overview & Design

### TL;DR
Data repositories store environment-agnostic `domain.yaml` files and table definitions (`table.yaml`, `table_*.yaml`), while CI/CD pipelines supply the target catalog name, backend type, and cloud credentials per environment. This spec defines a cloud-agnostic CLI in `lakehouse-iceberg` that executes **one operation on one file per invocation**: `create-namespace` for a `domain.yaml`, `create-table` for a single table YAML. File discovery and ordering (namespaces before tables) belong to the calling pipeline, not the SDK.

### Architecture

```mermaid
%%{init: {"theme": "base", "themeCSS": "svg { background-color: #09090B !important; border-radius: 8px; }", "themeVariables": {"darkMode": true, "background": "#09090B", "mainBkg": "#18181B", "textColor": "#F4F4F5", "primaryColor": "#18181B", "primaryTextColor": "#F4F4F5", "primaryBorderColor": "#7C3AED", "lineColor": "#A855F7", "secondaryColor": "#16141F", "tertiaryColor": "#0F0F14", "edgeLabelBackground": "#18181B", "clusterBkg": "#0F0F14", "clusterBorder": "#52525B", "titleColor": "#D8B4FE", "fontFamily": "Inter, ui-sans-serif, system-ui, -apple-system, sans-serif", "fontSize": "13px"}, "flowchart": {"curve": "basis", "nodeSpacing": 42, "rankSpacing": 56, "padding": 14}}}%%
flowchart TB
    GHA(["GitHub Actions Pipeline\nowns discovery + ordering\nBackend · Catalog · Cloud OIDC"]) ==>|"create-namespace --file domain.yaml"| CLI["Lakehouse CLI\nlakehouse-iceberg"]
    GHA ==>|"create-table --file table_*.yaml"| CLI

    CLI ==>|"ServiceLoader + CatalogModel"| FAC["IcebergCatalogFactory\n+ Cloud Plugin JAR"]
    FAC ==>|"Catalog"| CLI

    CLI ==>|"create-namespace"| NS["IcebergNamespaceManager\ncreateNamespace(CatalogModel, Path)"]
    CLI ==>|"create-table"| TBL["IcebergTableManager\ncreateTable(Path)"]

    CLI -.->|"missing / invalid spec\nor catalog failure"| ERR{"Exit Non-Zero\nLog Offending File"}

    classDef core fill:#2E1065,stroke:#A855F7,stroke-width:2px,color:#F5F3FF
    classDef service fill:#18181B,stroke:#7C3AED,stroke-width:1.5px,color:#F4F4F5
    classDef external fill:#27272A,stroke:#71717A,stroke-width:1.5px,color:#E4E4E7
    classDef guard fill:#3B0764,stroke:#E879F9,stroke-width:2px,stroke-dasharray:5 3,color:#FAF5FF

    class CLI,FAC core
    class NS,TBL service
    class GHA external
    class ERR guard
```

### Key Design Decisions
- **One operation per invocation:** The SDK exposes primitives; the platform repo's workflow decides which files to apply and in what order (for example a matrix or sequential steps). This keeps the SDK free of repository-layout opinions.
- **Cloud-agnostic CLI in `lakehouse-iceberg`:** The entrypoint lives in a module with zero AWS/GCP dependencies; GitHub Actions pairs one CLI JAR with whichever cloud SPI plugin (`lakehouse-iceberg-aws`, `lakehouse-iceberg-gcp`, or built-in `in_memory`) is on the runtime classpath.
- **Filename-agnostic table parsing:** `TableManager` and `YamlFileModelManager` take any `Path`, so `table.yaml` and `table_<name>.yaml` (multiple tables per domain directory) parse identically.
- **No implicit creation:** `create-table` never creates a missing namespace (Spec 02/03); the pipeline must run `create-namespace` first.
- **Pipeline-owned catalog & credentials:** Backend, catalog name, and connection/auth settings come from flags or environment variables, never from `domain.yaml`.
- **Fail fast with file attribution:** Every parse, validation, or catalog failure prints the offending file path and exits non-zero.

### Done Looks Like
- `mvn clean test` and `mvn test javadoc:javadoc -Ddoclint=all` pass across the reactor.
- `TC-001`–`TC-006` pass, including end-to-end CLI execution against `InMemoryCatalog`.

---

## 2. Scope

### In Scope
- A runnable CLI entrypoint in `lakehouse-iceberg` (`Main` delegates to `LakehouseCli`) with subcommands `create-namespace` and `create-table`.
- Reading backend, catalog name, and Iceberg catalog properties from flags and environment variables (`LAKEHOUSE_*`, `--prop key=value`, `--props-file`).
- Verification that `TableManager.createTable(Path)` parses any `table_*` filename identically to `table.yaml`.
- Exit-code and diagnostics contract for CI.

### Out of Scope (Non-Goals)
- **Directory walking, changed-file discovery, and execution ordering:** owned by the platform repo's GitHub Actions workflows.
- **Omitting `catalog` or `namespace` from table YAML:** Table YAML continues to follow the Spec 07 contract.
- **Schema evolution, drops, or drift reconciliation:** Pure idempotent create-if-not-exists (Specs 02/03).
- **Publishing a Docker image or GitHub Marketplace Action.**
- **Cloud-specific auth logic inside `lakehouse-iceberg`:** OIDC/ADC/SigV4 stay with the workflow and the cloud SPI plugin JAR.

---

## 3. Functional Requirements

| ID | What | Why | How |
| :--- | :--- | :--- | :--- |
| `REQ-01` | `create-namespace` subcommand | The pipeline needs a non-interactive command to apply one domain file | Loads the catalog, then calls `IcebergNamespaceManager.createNamespace(catalogModel, file)` (§4.1) |
| `REQ-02` | `create-table` subcommand | The pipeline needs a non-interactive command to apply one table file | Loads the catalog, then calls `IcebergTableManager.createTable(file)`; never creates a namespace (§4.1) |
| `REQ-03` | Pipeline-to-SDK config mapping | Separates environment settings (CI/CD) from declarative schemas (Git) | Resolves backend, `CatalogModel(catalogName)`, and properties from flags/env and calls `IcebergCatalogFactory.loadCatalog(...)` (§4.2) |
| `REQ-04` | Filename-agnostic `TableManager` parsing | Multiple tables per domain directory | No `table.yaml` filename check; any `table_*` path parses into a validated `TableModel` |
| `REQ-05` | CI exit codes & file-scoped diagnostics | Failed runs must pinpoint the broken file | Exit `0` on success (idempotent); non-zero on invalid args, missing file, parse/validation, or catalog errors, printing the offending `Path` (§5) |

---

## 4. Contract & Blueprint

### 4.1 CLI Interface (`lakehouse-iceberg`)

Invocation: `LakehouseCli <create-namespace|create-table> [flags]`.

| Input / Flag | Env Var Fallback | Required | Semantics |
| :--- | :--- | :--- | :--- |
| `create-namespace` / `create-table` | — | Yes (exactly one) | Selects the single operation |
| `--backend <id>` | `LAKEHOUSE_CATALOG_BACKEND` | Yes | Backend ID passed to `IcebergCatalogFactory.loadCatalog` (`in_memory`, `generic`, `local_minio`, `aws_rest`, `gcp_biglake`) |
| `--catalog <name>` | `LAKEHOUSE_CATALOG_NAME` | Yes | Validated via `new CatalogModel(name)`; bound to the namespace call and must equal the table YAML `catalog` |
| `--file <path>` | — | Yes | The single `domain.yaml` or table YAML to apply; must exist |
| `--prop <key=value>` (repeatable) | `LAKEHOUSE_PROP_<KEY>` or `--props-file <path>` | Backend-dependent | Merged into the catalog property map; precedence `--prop` > `--props-file` > env |

### 4.2 GitHub Actions Bridge Mapping

| Pipeline Concern | Owner | SDK Target |
| :--- | :--- | :--- |
| Cloud authentication | GitHub Actions workflow | Ambient ADC / AWS credential chain consumed by the cloud plugin |
| Target environment (backend, catalog name, warehouse, project) | Workflow inputs/vars/secrets | `IcebergCatalogFactory.loadCatalog(backend, new CatalogModel(catalog), props)` |
| Which files to apply, and in what order | Platform repo workflow | One CLI invocation per file |
| Domain namespace / table schema | Data repo Git files | `createNamespace(catalogModel, path)` / `createTable(path)` |

---

## 5. Invariants & Failure Modes

### Key Invariants
- **Cloud isolation preserved:** `lakehouse-iceberg` contains zero AWS or GCP dependencies; providers resolve at runtime via `ServiceLoader`.
- **One file, one operation:** No invocation touches any file other than `--file`.
- **No silent catalog or namespace creation:** Mismatched catalogs and missing namespaces still raise `CatalogNotFoundException` / `NamespaceNotFoundException` and exit non-zero.
- **Idempotency:** Re-running either subcommand when the namespace or table already exists exits `0`.

### Failure Modes

| Condition | CLI Exit Status | Guarantee |
| :--- | :--- | :--- |
| Missing subcommand, missing/blank `--backend`, `--catalog`, or `--file`, or malformed `--prop` | Non-zero | Fails before `ServiceLoader` is used |
| `--file` does not exist | Non-zero | Names the path; no catalog loaded |
| Unparseable file or invalid model field | Non-zero | Names the offending file |
| Table YAML `catalog` differs from `--catalog` | Non-zero | `CatalogNotFoundException`; no table created |
| Table targets a namespace that does not exist | Non-zero | `NamespaceNotFoundException`; namespace not auto-created |
| Transient/auth failure from REST catalog | Non-zero | `CatalogOperationException` logged with cause; `Catalog` closed cleanly |

---

## 6. Acceptance & Verification (`TC-*`)

| Case | Scenario | Pass Condition |
| :--- | :--- | :--- |
| `TC-001` (`REQ-04`) | Direct parsing of `table_*` files | `table.yaml`, `table_transactions.yaml`, and `table_quotes.yml` parse into the same `TableModel`; unknown keys are rejected |
| `TC-002` (`REQ-01`) | `create-namespace` end-to-end on `in_memory` | Exit `0` and the domain file is reported applied |
| `TC-003` (`REQ-02`) | `create-table` without its namespace | Exit non-zero naming the table file; namespace not created |
| `TC-004` (`REQ-01`–`03`) | Flag forms and env fallback | `--flag value`, `--flag=value`, and `LAKEHOUSE_CATALOG_*` env all configure the run |
| `TC-005` (`REQ-03`) | Property precedence | `--prop` overrides `--props-file`, which overrides env; a missing props file fails |
| `TC-006` (`REQ-05`) | Failure reporting | Missing backend/catalog/file/subcommand, bad catalog name, malformed `--prop`, malformed table YAML, and catalog-name mismatch exit non-zero naming the failing file; strict Javadoc and full build pass |
