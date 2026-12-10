# Spec 08: `domain.yaml` Namespace Parsing & Pipeline Catalog Binding

| Field | Value |
| :--- | :--- |
| **Status** | `Implemented` |
| **Owner** | Xavier Ruiz |
| **Component** | `lakehouse-core` (`...core.manager`) · Java 17 · Jackson YAML · JUnit 5 |
| **Archetype / Tier** | Software Library Contract · Mini-Spec (`5 REQs`, `7 TCs`) |
| **Footprint (est.)** | ~14 files · ~180 changed lines (managers, parser, fixtures, tests, READMEs) |
| **Depends On** | `01`, `02`, `03` |
| **Supersedes** | `02 §3` (`REQ-03`, `REQ-05`) and `02 §4` (`NamespaceManager`, `namespace.yaml`) |

---

## 1. Overview & Design

### TL;DR
Repositories declare domains in `domain.yaml` rather than `namespace.yaml`, and the target `catalog` is chosen by the deployment pipeline (for example, GitHub Actions per environment) rather than hardcoded per file. This spec replaces `namespace.yaml` with `domain.yaml` in `NamespaceManager` and `YamlFileModelManager`: callers pass `(CatalogModel, Path)`, `domain` becomes the namespace identifier, and non-catalog domain metadata in `domain.yaml` is ignored.

### Architecture

```mermaid
%%{init: {"theme": "base", "themeCSS": "svg { background-color: #09090B !important; border-radius: 8px; }", "themeVariables": {"darkMode": true, "background": "#09090B", "mainBkg": "#18181B", "textColor": "#F4F4F5", "primaryColor": "#18181B", "primaryTextColor": "#F4F4F5", "primaryBorderColor": "#7C3AED", "lineColor": "#A855F7", "secondaryColor": "#16141F", "tertiaryColor": "#0F0F14", "edgeLabelBackground": "#18181B", "clusterBkg": "#0F0F14", "clusterBorder": "#52525B", "titleColor": "#D8B4FE", "fontFamily": "Inter, ui-sans-serif, system-ui, -apple-system, sans-serif", "fontSize": "13px"}, "flowchart": {"curve": "basis", "nodeSpacing": 42, "rankSpacing": 56, "padding": 14}}}%%
flowchart LR
    Pipe(["Pipeline Config\nCatalogModel"]) ==>|"catalog"| Mgr["NamespaceManager\ncreateNamespace · namespaceExists"]
    Yaml["domain.yaml\nrequired: domain\nignored: schema_version, owner_group, ..."] ==>|"parse domain"| Mgr
    Mgr ==>|"NamespaceModel\ncatalog.domain"| Hook["IcebergNamespaceManager\nverify catalog & create"]
    Mgr -.->|"null catalog"| CatErr{"InvalidCatalogModelException"}
    Mgr -.->|"missing or bad domain"| NsErr{"InvalidNamespaceModelException"}

    classDef core fill:#2E1065,stroke:#A855F7,stroke-width:2px,color:#F5F3FF
    classDef service fill:#18181B,stroke:#7C3AED,stroke-width:1.5px,color:#F4F4F5
    classDef external fill:#27272A,stroke:#71717A,stroke-width:1.5px,color:#E4E4E7
    classDef guard fill:#3B0764,stroke:#E879F9,stroke-width:2px,stroke-dasharray:5 3,color:#FAF5FF
    class Mgr core
    class Hook service
    class Pipe,Yaml external
    class CatErr,NsErr guard
```

### Key Design Decisions
- **Pipeline-supplied `CatalogModel`:** `createNamespace(CatalogModel, Path)` and `namespaceExists(CatalogModel, Path)` replace the single-`Path` methods so the same `domain.yaml` deploys cleanly across `dev`, `staging`, and `prod` catalogs while preserving `NamespaceModel`'s catalog identity and `CatalogNotFoundException` guard.
- **Replace `namespace.yaml` cleanly (breaking):** Keeping both `namespace.yaml` and `domain.yaml` parsers invites ambiguity; old `namespace.yaml` files lacking `domain` now fail fast with `InvalidNamespaceModelException`.
- **Ignore extra domain metadata:** Domain files carry governance and ingestion fields (`schema_version`, `business_function`, `owner_group`, `description`, `ingestion`, etc.) that belong to domain ownership rather than catalog namespaces. Ignoring unknown keys on `domain.yaml` keeps `NamespaceManager` decoupled from domain-file evolution while keeping `table.yaml` parsing strict.
- **Unchanged domain model and engine hooks:** `NamespaceModel(CatalogModel, String)`, `IcebergNamespaceManager`, and `TableManager` keep their existing contracts.

### Done Looks Like
- `mvn clean test` and `mvn test javadoc:javadoc -Ddoclint=all` pass across all modules.
- `TC-001`–`TC-007` pass and all `namespace.yaml` fixtures are replaced with `domain.yaml`.

---

## 2. Scope

### In Scope
- Updating `NamespaceManager` (`createNamespace(CatalogModel, Path)`, `namespaceExists(CatalogModel, Path)`) and `FileModelManager` (`parseNamespace(CatalogModel, Path)`).
- Updating `YamlFileModelManager` to parse `domain.yaml` (`domain` required; all other keys ignored; malformed/empty/missing files still throw `ModelParseException`).
- Replacing `namespace.yaml` test fixtures with `domain.yaml` across all modules and updating unit/integration tests and READMEs.

### Out of Scope (Non-Goals)
- **Propagating `description`, `owner_group`, or `ingestion` to Iceberg namespace properties:** Ignored by design.
- **Supporting legacy `namespace.yaml`:** Replaced in full (breaking change).
- **Changing `TableManager` or `table.yaml`:** Table YAML parsing remains strict (`FAIL_ON_UNKNOWN_PROPERTIES` enabled).
- **Adding a CLI binary or GitHub Actions workflow in this repository:** Pipeline invocation is documented, not bundled.

---

## 3. Functional Requirements

| ID | What | Why | How |
| :--- | :--- | :--- | :--- |
| `REQ-01` | Pipeline supplies `CatalogModel` | `domain.yaml` is environment-agnostic and omits `catalog` | `NamespaceManager` exposes `public final createNamespace(CatalogModel, Path)` and `namespaceExists(CatalogModel, Path)`, replacing the `Path`-only overloads (§4.1) |
| `REQ-02` | Fail fast on `null` `CatalogModel` | Prevents file I/O or hook invocation without a valid target catalog | `NamespaceManager` and `FileModelManager.parseNamespace` throw `InvalidCatalogModelException` when `catalog` is `null` |
| `REQ-03` | Parse `domain` from `domain.yaml` | Maps the repository's `domain` identifier to `NamespaceModel.name()` | `YamlFileModelManager` deserializes `domain` and constructs `new NamespaceModel(catalog, domain)` (§4.2) |
| `REQ-04` | Ignore non-`domain` YAML keys | Domain metadata evolves independently of catalog namespaces | `YamlFileModelManager` ignores unknown keys on `domain.yaml` while preserving strict unknown-key rejection for `table.yaml` |
| `REQ-05` | Preserve fail-fast & fixture parity | Malformed inputs never reach engine hooks and tests reflect the new contract | Empty/malformed/missing `domain.yaml` throws `ModelParseException`; missing/invalid `domain` throws `InvalidNamespaceModelException`; all `namespace.yaml` fixtures become `domain.yaml` |

---

## 4. Contract & Blueprint

### 4.1 `NamespaceManager` Public API (`...core.manager`)

| Method | Signature | Contract |
| :--- | :--- | :--- |
| `createNamespace` | `public final void createNamespace(CatalogModel, Path)` | Rejects `null` `CatalogModel` (`InvalidCatalogModelException`), parses `domain.yaml` into `NamespaceModel`, rejects `null` parsed model (`InvalidNamespaceModelException`), delegates to `doCreateNamespace(NamespaceModel)`. |
| `namespaceExists` (file) | `public final boolean namespaceExists(CatalogModel, Path)` | Rejects `null` `CatalogModel` (`InvalidCatalogModelException`), parses `domain.yaml` into `NamespaceModel`, delegates to `namespaceExists(NamespaceModel)`. |
| `namespaceExists` (model) | `public final boolean namespaceExists(NamespaceModel)` | Unchanged from Spec 02. |
| `doCreateNamespace` / `doNamespaceExists` | `protected abstract` hooks | Unchanged from Spec 02; receive validated `NamespaceModel(catalog, domain)`. |

*(Old single-`Path` methods `createNamespace(Path)` and `namespaceExists(Path)` are removed. Package-private `FileModelManager.parseNamespace(CatalogModel, Path)` replaces `parseNamespace(Path)`.)*

### 4.2 Declarative `domain.yaml` Contract

| Key | Requirement | Handling |
| :--- | :--- | :--- |
| `domain` | Required | Validated against `LakehouseModel.VALID_IDENTIFIER`; becomes `NamespaceModel.name()`. |
| Any other key (e.g., `schema_version`, `business_function`, `owner_group`, `description`, `ingestion`) | Optional | Ignored during parsing. |

```yaml
schema_version: 1
domain: financial_market_data
business_function: "Financial market performance analytics"
owner_group: tbd@example.com
description: "Single stock, ETF, and mutual fund performance data (price, shares sold, market cap, etc.)"
ingestion:
  enable_streaming: true
```

---

## 5. Invariants & Failure Modes

### Key Invariants
- **Template-method integrity:** `createNamespace(CatalogModel, Path)` and `namespaceExists(CatalogModel, Path)` remain `final`; `do*` hooks never execute on null catalogs, parse errors, or invalid domain names.
- **Cross-environment catalog guard preserved:** `IcebergNamespaceManager` still compares `catalog.name()` against `model.catalog().name()` and throws `CatalogNotFoundException` on mismatch.
- **Strictness boundary:** Ignoring extra keys applies only to `domain.yaml`; `table.yaml` continues to reject unknown YAML keys with `ModelParseException`.

### Failure Modes

| Condition | Expected Exception | Hook Invoked? |
| :--- | :--- | :--- |
| `catalog` is `null` | `InvalidCatalogModelException` | Never |
| `sourcePath` is `null`, missing, empty, comment-only, or malformed YAML | `ModelParseException` | Never |
| `domain` key missing, blank, or invalid identifier (including legacy `namespace.yaml`) | `InvalidNamespaceModelException` | Never |
| Internal `FileModelManager` returns `null` | `InvalidNamespaceModelException` | Never |
| Unknown key in `table.yaml` | `ModelParseException` | Never |
| Target catalog not provisioned / name mismatch | `CatalogNotFoundException` | Enforced in `do*` |

---

## 6. Acceptance & Verification (`TC-*`)

| Case | Scenario | Pass Condition |
| :--- | :--- | :--- |
| `TC-001` (`REQ-03`, `REQ-04`) | Valid `domain.yaml` with domain metadata (`schema_version`, `business_function`, `owner_group`, `description`, `ingestion`) | Parses into `NamespaceModel(catalog, domain)` with all extra keys ignored. |
| `TC-002` (`REQ-04`) | `table.yaml` unknown key regression | Typo property in `table.yaml` still throws `ModelParseException` with `JsonProcessingException` cause. |
| `TC-003` (`REQ-02`, `REQ-05`) | Null `CatalogModel`, null/missing/empty/malformed `Path` | Null `CatalogModel` throws `InvalidCatalogModelException`; bad paths/YAML throw `ModelParseException`; `do*` hook count stays `0`. |
| `TC-004` (`REQ-05`) | Missing `domain`, invalid `domain` identifier, or legacy `namespace.yaml` | Throws `InvalidNamespaceModelException`; `do*` hook count stays `0`. |
| `TC-005` (`REQ-01`) | Template-method modifiers & `FileModelManager` signature | Reflection confirms `createNamespace(CatalogModel, Path)` and `namespaceExists(CatalogModel, Path)` are `public final`, and `Path`-only methods are removed. |
| `TC-006` (`REQ-01`, `REQ-03`) | Iceberg & in-memory end-to-end idempotency | `IcebergNamespaceManager` creates the namespace from `domain.yaml` + `CatalogModel`, handles repeated runs idempotently, and rejects mismatched catalogs with `CatalogNotFoundException`. |
| `TC-007` (`REQ-05`) | Full reactor build & strict Javadoc | `mvn clean test` and `mvn test javadoc:javadoc -Ddoclint=all` pass with all fixtures migrated to `domain.yaml`. |
