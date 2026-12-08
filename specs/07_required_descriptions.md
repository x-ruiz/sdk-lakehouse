# Spec 07: Required Table & Column Descriptions

| Field | Value |
| :--- | :--- |
| **Status** | `Draft (Pending Approval)` |
| **Owner** | Xavier Ruiz |
| **Component** | `lakehouse-core` (`...core.model`, `...core.manager`) · Java 17 · Jackson YAML · JUnit 5 |
| **Archetype / Tier** | Software Library Contract · Mini-Spec (`4 REQs`, `6 TCs`) |
| **Footprint (est.)** | ~14 files · ~160 changed lines (mostly fixtures and tests) |
| **Depends On** | `01`, `02` |
| **Supersedes** | `06 §3` (REQ-04: descriptions optional) and `06 §4.4` (description rules) |

---

## 1. Overview & Design

### TL;DR
Descriptions became optional in Spec 06, so tables can still reach the catalog undocumented. This spec makes a description mandatory on every table and every column, enforced in the model types themselves, so an undocumented table cannot be built from YAML or from code.

### Architecture

```mermaid
%%{init: {"theme": "base", "themeCSS": "svg { background-color: #09090B !important; border-radius: 8px; }", "themeVariables": {"darkMode": true, "background": "#09090B", "mainBkg": "#18181B", "textColor": "#F4F4F5", "primaryColor": "#18181B", "primaryTextColor": "#F4F4F5", "primaryBorderColor": "#7C3AED", "lineColor": "#A855F7", "secondaryColor": "#16141F", "tertiaryColor": "#0F0F14", "edgeLabelBackground": "#18181B", "clusterBkg": "#0F0F14", "clusterBorder": "#52525B", "titleColor": "#D8B4FE", "fontFamily": "Inter, ui-sans-serif, system-ui, -apple-system, sans-serif", "fontSize": "13px"}, "flowchart": {"curve": "basis", "nodeSpacing": 42, "rankSpacing": 56, "padding": 14}}}%%
flowchart LR
    Yaml["table.yaml\ndescription on table + columns"] ==>|"parse"| Models["TableModel · ColumnModel\ndescription required"]
    Code(["Java callers"]) ==>|"constructors"| Models
    Models ==>|"valid"| Mgr["TableManager"]
    Models -.->|"missing or blank"| Err{"InvalidTableModelException"}

    classDef core fill:#2E1065,stroke:#A855F7,stroke-width:2px,color:#F5F3FF
    classDef external fill:#27272A,stroke:#71717A,stroke-width:1.5px,color:#E4E4E7
    classDef guard fill:#3B0764,stroke:#E879F9,stroke-width:2px,stroke-dasharray:5 3,color:#FAF5FF
    class Models,Mgr core
    class Yaml,Code external
    class Err guard
```

### Key Design Decisions
- **Enforce in the type, not the parser:** The invariant lives in the model constructors, so YAML and programmatic callers get the same rule, as in Spec 01.
- **Remove the description-less constructors:** Keeping them would give callers a way to skip the rule; one canonical constructor per record keeps the contract obvious.
- **Reuse the Spec 06 value rules:** Required changes only whether the field may be absent; non-blank and 1 to 1024 characters stay as before.
- **Breaking change, fixed in the same PR:** Existing YAML without descriptions is rejected, and every fixture in the repository is updated with it.

### Done Looks Like
- `mvn clean test` and `mvn test javadoc:javadoc -Ddoclint=all` pass from the repository root.
- `TC-001`-`TC-006` pass and every fixture carries descriptions.

---

## 2. Scope

### In Scope
- Mandatory `description` on `TableModel` and `ColumnModel`.
- Removal of the description-less convenience constructors.
- Fixture, test, and README updates for the breaking change.

### Out of Scope (Non-Goals)
- Updating descriptions on existing tables (schema evolution, a later spec).
- Minimum length, wording, or style checks beyond the Spec 06 rules.
- Changing how descriptions reach Iceberg (field doc and `comment` property).

---

## 3. Functional Requirements

| ID | What | Why | How |
| :--- | :--- | :--- | :--- |
| `REQ-01` | Column description required | Every column is self-describing for analysts and catalogs | `ColumnModel` rejects a missing or invalid description (§4.1) |
| `REQ-02` | Table description required | Every table states its purpose | `TableModel` rejects a missing or invalid description (§4.1) |
| `REQ-03` | One constructor per record | Callers cannot bypass the rule | Description-less constructors are removed (§4.2) |
| `REQ-04` | Fixtures and docs follow | The breaking change lands green | Test YAML, tests, and README examples carry descriptions |

---

## 4. Contract & Blueprint

### 4.1 Description Rule

| Case | Result |
| :--- | :--- |
| Missing (`null`) on a table or column | `InvalidTableModelException` naming the table or column |
| Blank, or longer than 1024 characters | `InvalidTableModelException` (unchanged from Spec 06) |
| 1 to 1024 non-blank characters | Accepted |

### 4.2 Public API Changes

| Type | Change | Contract |
| :--- | :--- | :--- |
| `ColumnModel` | Description-less constructor removed | `description` is a required component |
| `TableModel` | Description-less constructor removed | `description` is a required component |

### 4.3 YAML Keys

| Key | Rule |
| :--- | :--- |
| `description` (table) | Required |
| `columns[].description` | Required for every column |

---

## 5. Invariants & Failure Modes

### Key Invariants
- **Fail before the catalog:** Every description error is raised while building the model, so no catalog call is made.
- **Same rule everywhere:** YAML and programmatic construction share one validation path.

### Failure Modes

| Condition | Expected Behavior | Guarantee |
| :--- | :--- | :--- |
| Column description missing or blank | `InvalidTableModelException` naming the column | No table created |
| Table description missing or blank | `InvalidTableModelException` naming the table | No table created |
| Existing YAML without descriptions | Rejected (breaking) | Fixtures updated in the same change |

---

## 6. Acceptance & Verification (`TC-*`)

| Case | Scenario | Pass Condition |
| :--- | :--- | :--- |
| `TC-001` (`REQ-01`) | YAML column without `description` | Throws, message names the column |
| `TC-002` (`REQ-02`) | YAML without table `description` | Throws, message names the table |
| `TC-003` (`REQ-01`, `REQ-02`) | Blank and 1025-character descriptions | Each throws |
| `TC-004` (`REQ-01`, `REQ-02`) | Fully described YAML | Parses with all descriptions set |
| `TC-005` (`REQ-03`) | Reflection on both records | No description-less constructor exists |
| `TC-006` (`REQ-04`) | Full build | All modules pass with updated fixtures |
