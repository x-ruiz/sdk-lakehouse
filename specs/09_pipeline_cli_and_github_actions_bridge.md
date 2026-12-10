# Spec 09: GitHub Actions Pipeline Bridge & Multi-Table Discovery

| Field | Value |
| :--- | :--- |
| **Status** | `Implemented` |
| **Owner** | Xavier Ruiz |
| **Component** | `lakehouse-iceberg` (CLI Runner) · `lakehouse-core` (Path-agnostic Table Parsing) · Java 17 |
| **Archetype / Tier** | Software Library & CLI Contract · Mini-Spec (`6 REQs`, `8 TCs`) |
| **Footprint (est.)** | ~6 files · ~250 lines (CLI runner, path matcher, unit tests, workflow template/docs) |
| **Depends On** | `02`, `03`, `04`, `05`, `07`, `08` |
| **Supersedes** | — |

---

## 1. Overview & Design

### TL;DR
Data repositories store environment-agnostic `domain.yaml` files and multiple table definitions per domain (`table_*.yaml` alongside `table.yaml`), while CI/CD pipelines supply the target catalog name, backend type, and cloud credentials per environment. This spec defines a cloud-agnostic CLI entrypoint in `lakehouse-iceberg` that bridges GitHub Actions inputs and discovered repository YAML files to `IcebergCatalogFactory`, `IcebergNamespaceManager`, and `IcebergTableManager`—creating namespaces first and tables second in a single idempotent run.

### Architecture

```mermaid
%%{init: {"theme": "base", "themeCSS": "svg { background-color: #09090B !important; border-radius: 8px; }", "themeVariables": {"darkMode": true, "background": "#09090B", "mainBkg": "#18181B", "textColor": "#F4F4F5", "primaryColor": "#18181B", "primaryTextColor": "#F4F4F5", "primaryBorderColor": "#7C3AED", "lineColor": "#A855F7", "secondaryColor": "#16141F", "tertiaryColor": "#0F0F14", "edgeLabelBackground": "#18181B", "clusterBkg": "#0F0F14", "clusterBorder": "#52525B", "titleColor": "#D8B4FE", "fontFamily": "Inter, ui-sans-serif, system-ui, -apple-system, sans-serif", "fontSize": "13px"}, "flowchart": {"curve": "basis", "nodeSpacing": 42, "rankSpacing": 56, "padding": 14}}}%%
flowchart TB
    GHA(["GitHub Actions Pipeline\nCATALOG_BACKEND · CATALOG_NAME\nBackend Props + Cloud OIDC"]) ==>|"env + args"| CLI["Lakehouse CLI\nlakehouse-iceberg"]
    Repo[("GitOps Repo Tree\ndomain.yaml\ntable.yaml · table_*.yaml")] ==>|"discover & sort"| CLI

    CLI ==>|"ServiceLoader + CatalogModel"| FAC["IcebergCatalogFactory\n+ Cloud Plugin JAR"]
    FAC ==>|"Catalog"| CLI

    CLI ==>|"Phase 1: domain.yaml"| NS["IcebergNamespaceManager\ncreateNamespace(CatalogModel, Path)"]
    CLI ==>|"Phase 2: table.yaml / table_*.yaml"| TBL["IcebergTableManager\ncreateTable(Path)"]

    CLI -.->|"missing / invalid spec\nor catalog failure"| ERR{"Exit Non-Zero\nLog Offending File"}

    classDef core fill:#2E1065,stroke:#A855F7,stroke-width:2px,color:#F5F3FF
    classDef service fill:#18181B,stroke:#7C3AED,stroke-width:1.5px,color:#F4F4F5
    classDef store fill:#09090B,stroke:#C084FC,stroke-width:1.5px,color:#EDE9FE
    classDef external fill:#27272A,stroke:#71717A,stroke-width:1.5px,color:#E4E4E7
    classDef guard fill:#3B0764,stroke:#E879F9,stroke-width:2px,stroke-dasharray:5 3,color:#FAF5FF

    class CLI,FAC core
    class NS,TBL service
    class Repo store
    class GHA external
    class ERR guard
```

### Key Design Decisions
- **Cloud-agnostic CLI in `lakehouse-iceberg`:** Putting the runner entrypoint in `lakehouse-iceberg` (which has zero AWS/GCP dependencies) lets GitHub Actions pair one CLI JAR with whichever cloud SPI plugin (`lakehouse-iceberg-aws`, `lakehouse-iceberg-gcp`, or built-in `in_memory`) is placed on the runtime classpath.
- **Two-phase apply (namespaces before tables):** Even when files arrive out of order or from a mixed git diff, executing every `domain.yaml` before any `table.yaml` / `table_*.yaml` prevents spurious `NamespaceNotFoundException` failures while preserving the Spec 02/03 rule that `TableManager` never auto-creates namespaces.
- **Multi-table file matching (`table_*`):** Domains commonly own multiple tables in one directory (`table_transactions.yaml`, `table_quotes.yaml`, etc.). Both `TableManager` parsing (filename-agnostic `Path`) and pipeline file discovery accept `table.yaml`, `table.yml`, `table_*.yaml`, and `table_*.yml`.
- **Pipeline-owned catalog & credentials:** `CATALOG_BACKEND`, `CATALOG_NAME`, and connection/auth settings come from GitHub Actions environment variables, inputs, or secrets (with cloud auth handled via OIDC / Workload Identity / IAM Roles), never hardcoded in `domain.yaml`.
- **Fail fast with file attribution:** Every parse, validation, or catalog failure logs the offending file path and exits non-zero so GitHub Actions surfaces the exact broken YAML file.

### Done Looks Like
- `mvn clean test` and `mvn test javadoc:javadoc -Ddoclint=all` pass across the reactor.
- `TC-001`–`TC-008` pass, including end-to-end CLI execution against `InMemoryCatalog` over a multi-table directory containing `domain.yaml` and multiple `table_*.yaml` files.

---

## 2. Scope

### In Scope
- A runnable CLI entrypoint in `lakehouse-iceberg` replacing the placeholder `Main` (or delegating from `Main`) for pipeline invocations.
- Recursive/path-list discovery matching `domain.yaml` (`domain.yml`) and table specs (`table.yaml`, `table.yml`, `table_*.yaml`, `table_*.yml`).
- Explicit verification that `TableManager.createTable(Path)` and `YamlFileModelManager` parse any filename starting with `table_` (e.g., `table_transactions.yaml`, `table_daily_prices.yml`) identically to `table.yaml`.
- Reading `CATALOG_BACKEND`, `CATALOG_NAME`, and Iceberg catalog properties from CLI arguments and/or environment variables (`LAKEHOUSE_*` / `--prop key=value`).
- Deterministic two-phase execution (`domain.yaml` → `table.yaml` / `table_*.yaml`) and exit-code contract for CI.

### Out of Scope (Non-Goals)
- **Omitting `catalog` or `namespace` from `table_*.yaml`:** Table YAML files continue to follow the Spec 07 contract (`catalog`, `namespace`, `tableName`, `description`, `columns`, optional `partitionColumn`).
- **Schema evolution, drops, or drift reconciliation:** Pure idempotent create-if-not-exists semantics only (Specs 02/03).
- **Publishing a Docker image or GitHub Marketplace Action artifact:** Workflows invoke the Java CLI directly via `java -cp ...` or `mvn`.
- **Cloud-specific auth logic inside `lakehouse-iceberg`:** OIDC/ADC/SigV4 remain handled by the GitHub Actions environment and the runtime cloud SPI plugin JAR (`lakehouse-iceberg-gcp`, `lakehouse-iceberg-aws`).

---

## 3. Functional Requirements

| ID | What | Why | How |
| :--- | :--- | :--- | :--- |
| `REQ-01` | Pipeline CLI entrypoint | GitHub Actions needs a single non-interactive command to drive the SDK without writing custom Java glue per repo | `lakehouse-iceberg` exposes a CLI entrypoint accepting catalog config, backend properties, and target root/file paths (§4.1) |
| `REQ-02` | Pipeline-to-SDK config mapping | Separates environment settings (CI/CD) from declarative schemas (Git) | CLI resolves `backend`, `CatalogModel(catalogName)`, and backend properties from flags/env vars and calls `IcebergCatalogFactory.loadCatalog(...)` (§4.2) |
| `REQ-03` | Multi-table file discovery (`table_*`) | Domains frequently define multiple tables in one directory | Discovery matches `domain.yaml`/`domain.yml` and any file matching `table.yaml`, `table.yml`, `table_*.yaml`, or `table_*.yml` in deterministic lexicographical order (§4.3) |
| `REQ-04` | Filename-agnostic `TableManager` parsing | Calling `TableManager.createTable(Path)` directly with `table_<name>.yaml` must behave identically to `table.yaml` | `TableManager` and `YamlFileModelManager` impose no `table.yaml` filename check; any `table_*` path parses into a validated `TableModel` |
| `REQ-05` | Two-phase ordered execution | Prevents table creation from failing when discovered before its `domain.yaml` | CLI runs `IcebergNamespaceManager.createNamespace(catalogModel, path)` for all discovered domain files first, then `IcebergTableManager.createTable(path)` for all discovered table files |
| `REQ-06` | CI exit codes & file-scoped diagnostics | Failed merges must pinpoint the exact broken YAML file in GitHub Actions logs | Exit `0` when all operations succeed idempotently; exit non-zero on invalid args, parse/validation errors, or catalog errors while logging the offending `Path` (§5) |

---

## 4. Contract & Blueprint

### 4.1 CLI Interface (`lakehouse-iceberg`)

| Input / Flag | Env Var Fallback | Required | Semantics |
| :--- | :--- | :--- | :--- |
| `--backend <id>` | `LAKEHOUSE_CATALOG_BACKEND` | Yes | Normalized backend ID passed to `IcebergCatalogFactory.loadCatalog` (`in_memory`, `generic`, `local_minio`, `aws_rest`, `gcp_biglake`). |
| `--catalog <name>` | `LAKEHOUSE_CATALOG_NAME` | Yes | Validated via `new CatalogModel(name)` and bound to every `domain.yaml` namespace call. |
| `--prop <key=value>` (repeatable) | `LAKEHOUSE_PROP_<KEY>` or `--props-file <path>` | Backend-dependent | Merged into `Map<String, String>` passed to `IcebergCatalogFactory.loadCatalog` (CLI `--prop` overrides file/env). |
| `--root <dir>` / `--files <path...>` | — | Yes (at least one) | `--root` walks a repository tree using §4.3 rules; `--files` filters or supplies explicit changed paths from `git diff`. |

*(When `--root` has zero matching YAML files, the CLI succeeds cleanly as a no-op with an informational log; when `--files` is given a non-existent path, it fails fast.)*

### 4.2 GitHub Actions Bridge Mapping

| Pipeline Concern | Owner | SDK Target |
| :--- | :--- | :--- |
| Cloud authentication (`google-github-actions/auth`, `aws-actions/configure-aws-credentials`) | GitHub Actions workflow | Ambient ADC / AWS credential chain consumed by `lakehouse-iceberg-gcp` / `lakehouse-iceberg-aws` |
| Target environment (`dev` vs `prod` catalog name, backend, warehouse URI, GCP project) | GitHub Actions workflow inputs/vars/secrets | `IcebergCatalogFactory.loadCatalog(backend, new CatalogModel(catalog), props)` + `CatalogModel` arg to `createNamespace` |
| Domain namespace names (`domain.yaml`) | Data repo Git files | `IcebergNamespaceManager.createNamespace(catalogModel, domainYamlPath)` |
| Table schemas (`table.yaml`, `table_*.yaml`) | Data repo Git files | `IcebergTableManager.createTable(tableYamlPath)` |

### 4.3 Discovery Matching & Execution Order

| Category | Accepted Filenames | Execution Phase | Target Manager Method |
| :--- | :--- | :--- | :--- |
| Domain / Namespace | `domain.yaml`, `domain.yml` | Phase 1 (sorted by normalized relative path) | `IcebergNamespaceManager.createNamespace(catalogModel, path)` |
| Table | `table.yaml`, `table.yml`, `table_*.yaml`, `table_*.yml` | Phase 2 (sorted by normalized relative path) | `IcebergTableManager.createTable(path)` |
| Unrelated YAML | Any other filename (e.g., `.github/workflows/ci.yml`, `metadata.yaml`) | Ignored during `--root` tree scan | Not invoked |

---

## 5. Invariants & Failure Modes

### Key Invariants
- **Cloud isolation preserved:** `lakehouse-iceberg` still contains zero AWS or GCP dependencies; cloud providers are resolved at runtime solely via `ServiceLoader`.
- **Two-phase safety:** No `TableManager.createTable` call executes until all discovered `domain.yaml` files in the run have succeeded.
- **No silent catalog creation or bypass:** Missing catalogs, mismatched `table_*.yaml` `catalog` fields, and invalid schemas still raise `CatalogNotFoundException`, `NamespaceNotFoundException`, or `Invalid*ModelException` and terminate the run with a non-zero exit code.
- **Idempotency across repeated merges:** Re-running the CLI over the full repository tree on every merge to `main` produces zero errors when namespaces and tables already exist.

### Failure Modes

| Condition | CLI Exit Status | Guarantee |
| :--- | :--- | :--- |
| Missing/blank `--backend` or `--catalog`, or malformed `--prop` | Non-zero | Fails before `ServiceLoader` or file scanning |
| Unparseable `domain.yaml` or `table_*.yaml`, or invalid model field | Non-zero | Logs offending file path; aborts remaining operations |
| `table_*.yaml` specifies a `catalog` differing from `--catalog` | Non-zero | `CatalogNotFoundException` raised; no table created |
| `table_*.yaml` targets a namespace without a created domain | Non-zero | `NamespaceNotFoundException` raised; namespace not auto-created |
| Transient/auth failure from REST catalog | Non-zero | `CatalogOperationException` logged with cause; `Catalog` closed cleanly |

---

## 6. Acceptance & Verification (`TC-*`)

| Case | Scenario | Pass Condition |
| :--- | :--- | :--- |
| `TC-001` (`REQ-04`) | Direct `TableManager` / `YamlFileModelManager` parsing of `table_*` files | Files named `table_transactions.yaml`, `table_quotes.yml`, and `table.yaml` all parse cleanly into `TableModel` and reject unknown keys. |
| `TC-002` (`REQ-03`) | Tree discovery filtering | Scanning a tree with `domain.yaml`, `table.yaml`, `table_a.yaml`, `table_b.yml`, and unrelated `ci.yaml` / `notes.yaml` selects only the domain and `table` / `table_*` files in sorted order. |
| `TC-003` (`REQ-05`) | Two-phase ordering | Even when `table_a.yaml` sorts lexicographically before `sub/domain.yaml`, Phase 1 creates the namespace before Phase 2 creates the table against `InMemoryCatalog`. |
| `TC-004` (`REQ-01`, `REQ-02`) | End-to-end CLI with `in_memory` backend & env/flag precedence | Invoking the CLI with `--backend in_memory --catalog data_lake --root <dir>` creates the namespace and all `table_*.yaml` tables; re-running is an idempotent no-op returning exit `0`. |
| `TC-005` (`REQ-02`) | CLI property override precedence | CLI `--prop` overrides `--props-file` and environment properties when building the catalog property map. |
| `TC-006` (`REQ-06`) | Failure reporting & non-zero exit | Invalid `--catalog`, missing backend, malformed `table_bad.yaml`, or catalog-name mismatch inside `table_*.yaml` closes the catalog cleanly and exits non-zero naming the failing file. |
| `TC-007` (`REQ-03`) | Empty discovery no-op | Scanning an empty directory or changed-file list with no domain/table YAML files exits `0` without errors. |
| `TC-008` (`REQ-01`–`06`) | Full build & strict Javadoc | `mvn clean test` and `mvn test javadoc:javadoc -Ddoclint=all` pass across all modules with zero AWS/GCP imports in `lakehouse-iceberg`. |
