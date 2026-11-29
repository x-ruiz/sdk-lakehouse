# Spec 06: Parameterized Column Types & Table Documentation

| Field | Value |
| :--- | :--- |
| **Status** | `Draft (Pending Approval)` |
| **Owner** | Xavier Ruiz |
| **Component** | `lakehouse-core` (`...core.model`, `...core.manager`) · `lakehouse-iceberg` (type mapping) |
| **Stack** | Java 17 · Jackson YAML · Apache Iceberg · JUnit 5 |
| **Archetype / Tier** | Software Library Contract · Mini-Spec (`6 REQs`, `9 TCs`) |
| **Amends** | [Spec 01](./01_lakehouse_core_domain_models.md) (`ColumnType`, `ColumnModel`, `TableModel`), [Spec 02](./02_lakehouse_core_managers_and_yaml.md) (table YAML), [Spec 03](./03_iceberg_core_adapter_and_spi.md) (type mapping) |
| **Downstream** | Spec 07 (partition transforms & sort order), Spec 08 (schema evolution) |

---

## 1. Overview & Design

### TL;DR
The table model can't express the column types Bronze data needs: every `DECIMAL` becomes `decimal(38, 9)`, there's no timestamp without a time zone, and common Iceberg scalars (`float`, `time`, `binary`, `uuid`) are missing. Tables and columns also have no documentation. This Mini-Spec adds **parameterized scalar types** written inline (`DECIMAL(18,4)`), the new types, and optional **`description`** fields that reach the Iceberg catalog.

### Architecture

```mermaid
%%{init: {"theme": "base", "themeCSS": "svg { background-color: #09090B !important; border-radius: 8px; }", "themeVariables": {"darkMode": true, "background": "#09090B", "mainBkg": "#18181B", "textColor": "#F4F4F5", "primaryColor": "#18181B", "primaryTextColor": "#F4F4F5", "primaryBorderColor": "#7C3AED", "lineColor": "#A855F7", "secondaryColor": "#16141F", "tertiaryColor": "#0F0F14", "edgeLabelBackground": "#18181B", "clusterBkg": "#0F0F14", "clusterBorder": "#52525B", "titleColor": "#D8B4FE", "fontFamily": "Inter, ui-sans-serif, system-ui, -apple-system, sans-serif", "fontSize": "13px"}, "flowchart": {"curve": "basis", "nodeSpacing": 42, "rankSpacing": 56, "padding": 14}}}%%
flowchart LR
    Yaml["table.yaml\ntype: DECIMAL(18,4)\ndescription"] ==>|"parse"| Parser["DataType.parse\ncase-insensitive · strict"]
    Parser ==> Model["ColumnModel\nname · DataType · nullable · description"]
    Model ==> Table["TableModel\n+ description"]
    Table ==>|"IcebergTypeMapper"| Schema[("Iceberg schema\ndecimal(18,4) · field doc\ntable comment")]
    Parser -.->|"bad type"| Err{"InvalidTableModelException"}

    classDef core fill:#2E1065,stroke:#A855F7,stroke-width:2px,color:#F5F3FF
    classDef service fill:#18181B,stroke:#7C3AED,stroke-width:1.5px,color:#F4F4F5
    classDef store fill:#09090B,stroke:#C084FC,stroke-width:1.5px,color:#EDE9FE
    classDef external fill:#27272A,stroke:#71717A,stroke-width:1.5px,color:#E4E4E7
    classDef guard fill:#3B0764,stroke:#E879F9,stroke-width:2px,stroke-dasharray:5 3,color:#FAF5FF
    class Model,Table core
    class Parser service
    class Schema store
    class Yaml external
    class Err guard
```

### Key Design Decisions
- **Type kind plus parameters:** `ColumnType` stays a closed enum of type kinds, and a new `DataType` value pairs a kind with its parameters. Only `DECIMAL` takes parameters today, but the shape doesn't change when more do.
- **Inline type strings:** `DECIMAL(18,4)` matches SQL and Iceberg notation and keeps `type` a single YAML field.
- **Explicit decimals:** bare `DECIMAL` is rejected; a silent `decimal(38, 9)` default is wrong for most money and price columns.
- **No meaning change for `TIMESTAMP`:** it stays a UTC instant (Iceberg `timestamptz`), and the new `TIMESTAMP_NTZ` is the wall-clock type, following Spark naming.
- **Documentation in the catalog:** descriptions become Iceberg field docs and the table `comment` property, so query engines show them without a separate registry.

### Done Looks Like
- `mvn clean test` and `mvn javadoc:javadoc -Ddoclint=all` pass across the reactor.
- `TC-001`–`TC-009` pass, and Specs 01–03 fixtures are updated to the new contract.

---

## 2. Scope

### In Scope
- New and parameterized scalar types in the core model, YAML parsing, and Iceberg mapping.
- Optional table and column `description` fields mapped to Iceberg.

### Out of Scope (Non-Goals)
- **Nested types** (`STRUCT`, `LIST`, `MAP`): a later spec.
- **Partition transforms and sort order:** Spec 07.
- **Changing existing tables** (adding columns, widening types, updating descriptions): Spec 08. This spec only affects table creation.
- **Owners, tags, or other table metadata** beyond `description`.
- **Engine compatibility checks:** the SDK doesn't restrict types by query engine; consumers that need to (e.g. a platform that reads through BigQuery) restrict them in their own schema.

---

## 3. Functional Requirements

### Types (`lakehouse-core`)

| ID | What | Why | How |
| :--- | :--- | :--- | :--- |
| `REQ-01` | Extended type kinds | Covers the common Iceberg scalars | `ColumnType` gains `FLOAT`, `TIME`, `TIMESTAMP_NTZ`, `BINARY`, `UUID` (§4.1) |
| `REQ-02` | Parameterized types | Declares exact decimal precision and scale | Public `DataType` value (kind + parameters) with a strict `parse` of the §4.2 grammar |
| `REQ-03` | Columns carry a `DataType` | One type contract from YAML to Iceberg | `ColumnModel.type()` returns `DataType` instead of `ColumnType` (§4.3) |

### Documentation

| ID | What | Why | How |
| :--- | :--- | :--- | :--- |
| `REQ-04` | Optional table and column descriptions | Tables are self-describing for analysts and catalogs | `description` on `TableModel` and `ColumnModel`, parsed from YAML (§4.3–§4.4) |

### Iceberg Mapping (`lakehouse-iceberg`)

| ID | What | Why | How |
| :--- | :--- | :--- | :--- |
| `REQ-05` | Exhaustive type mapping | Every declared type creates the matching Iceberg type | Replaces the Spec 03 mapping table with §4.1 |
| `REQ-06` | Descriptions reach the catalog | Engines show docs without extra tooling | Column description → field doc; table description → `comment` table property (§4.4) |

---

## 4. Contract & Blueprint

### 4.1 Type Kinds & Iceberg Mapping

| YAML `type` | Iceberg type | Note |
| :--- | :--- | :--- |
| `STRING` | `string` | |
| `INT` | `int` | 32-bit |
| `BIGINT` | `long` | 64-bit |
| `FLOAT` | `float` | **New** |
| `DOUBLE` | `double` | |
| `DECIMAL(p,s)` | `decimal(p, s)` | **Now parameterized**; bare `DECIMAL` rejected |
| `BOOLEAN` | `boolean` | |
| `DATE` | `date` | |
| `TIME` | `time` | **New**; microsecond precision, no zone |
| `TIMESTAMP` | `timestamptz` | Unchanged: UTC instant |
| `TIMESTAMP_NTZ` | `timestamp` | **New**: wall-clock, no zone |
| `BINARY` | `binary` | **New** |
| `UUID` | `uuid` | **New** |

### 4.2 Type String Grammar

| Rule | Detail |
| :--- | :--- |
| Case and spacing | Case-insensitive; whitespace around the kind, parentheses, and comma is ignored (`decimal( 18 , 4 )`) |
| `DECIMAL` | Requires exactly `(p,s)` with integers `1 ≤ p ≤ 38` and `0 ≤ s ≤ p` |
| Other kinds | Parameters are not allowed (`INT(4)`, `STRING(10)` rejected) |
| Canonical form | `DataType` renders as upper case with no spaces, e.g. `DECIMAL(18,4)` |

### 4.3 Public API Changes

| Type | Change | Contract |
| :--- | :--- | :--- |
| `ColumnType` (enum) | 5 new constants | Kinds only; `fromString` still parses bare kind names |
| `DataType` (new `public record`) | `kind` (`ColumnType`), `precision`, `scale` (`Integer`, set only for `DECIMAL`) | `parse(String)` and canonical `toString()`; throws `InvalidTableModelException` |
| `ColumnModel` | `type` becomes `DataType`; adds `description` (`String`, nullable) | Validates description per §4.4 |
| `TableModel` | Adds `description` (`String`, nullable) | Validates description per §4.4 |

### 4.4 YAML & Description Rules

| Field | Rule | Iceberg target |
| :--- | :--- | :--- |
| `description` (table) | Optional; 1–1024 characters, not blank | Table property `comment` |
| `columns[].description` | Optional; 1–1024 characters, not blank | Field doc |
| `columns[].type` | §4.2 grammar | §4.1 |

```yaml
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
    type: DECIMAL(18,4)
  - name: market_open_local
    type: TIMESTAMP_NTZ
```

---

## 5. Invariants & Failure Modes

### Key Invariants
- **Fail before the catalog:** every type and description error is raised while building the model, so no catalog call is made with an invalid table.
- **Existing types keep their meaning:** `STRING`, `INT`, `BIGINT`, `DOUBLE`, `BOOLEAN`, `DATE`, and `TIMESTAMP` map exactly as in Spec 03.
- **Descriptions are optional:** a table YAML without any `description` parses exactly as before.

### Failure Modes

| Condition | Expected Behavior | Guarantee |
| :--- | :--- | :--- |
| Bare `DECIMAL`, precision outside 1–38, or scale outside 0–p | `InvalidTableModelException` naming the column and value | No table created |
| Parameters on a non-`DECIMAL` kind, or malformed parentheses | `InvalidTableModelException` | No table created |
| Unknown type kind | `InvalidTableModelException` (as in Spec 01) | No table created |
| Blank or over-length `description` | `InvalidTableModelException` | No table created |
| Existing YAML with bare `DECIMAL` | Rejected after this change (breaking) | Fixtures updated in the same change |

---

## 6. Acceptance & Verification (`TC-*`)

| Case | Scenario | Pass Condition |
| :--- | :--- | :--- |
| `TC-001` (`REQ-02`) | Parse decimal | `DataType.parse(" decimal( 18 , 4 ) ")` gives kind `DECIMAL`, precision 18, scale 4, and renders `DECIMAL(18,4)`. |
| `TC-002` (`REQ-02`) | Reject bad decimals | Bare `DECIMAL`, `DECIMAL(39,0)`, `DECIMAL(5,6)`, `DECIMAL(0,0)`, and `DECIMAL(18)` each throw `InvalidTableModelException`. |
| `TC-003` (`REQ-01`, `REQ-02`) | New kinds and stray parameters | `FLOAT`, `TIME`, `TIMESTAMP_NTZ`, `BINARY`, `UUID` parse; `INT(4)` and `STRING(10)` throw. |
| `TC-004` (`REQ-03`, `REQ-04`) | YAML happy path | The §4.4 example parses with typed `DataType`s and both descriptions set. |
| `TC-005` (`REQ-04`) | Description validation | A blank or 1025-character description throws; omitting it leaves `null`. |
| `TC-006` (`REQ-05`) | Exhaustive mapping | Every §4.1 row creates the listed Iceberg type in the in-memory catalog. |
| `TC-007` (`REQ-05`) | Timestamp regression | `TIMESTAMP` still creates `timestamptz`; `TIMESTAMP_NTZ` creates `timestamp`. |
| `TC-008` (`REQ-06`) | Docs reach Iceberg | The created table has the column field doc and a `comment` property equal to the table description. |
| `TC-009` (`REQ-03`) | Existing fixtures | Specs 01–03 tests pass after replacing bare `DECIMAL` fixtures with `DECIMAL(38,9)`. |
