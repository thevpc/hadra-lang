# HL Modules, Workspaces, and Multi-Module Builds — Design Draft

**Status:** Proposal, decisions largely settled in discussion (see §11 for what is still open)
**Scope:** module identity, single-file projects, multi-module workspaces, dependency
and version management, build output, Maven interoperability.
**Audience:** HL language, build tool, and IDE maintainers.

---

## 1. Requirements

1. **Single-file project** — one `.hl` file can contain sources, module identity,
   dependencies, and build requirements.
2. **Multi-module projects** — a project can be split into modules. Each module is a
   separate artifact with its own coordinates, sources, dependencies, and output.
   There is a way to define the module tree and build all modules (a reactor).
3. **Maven-free build** — building, resolving sibling modules, and producing artifacts
   works with the HL toolchain alone.
4. **Maven-compatible** — the same project is also buildable with Maven like any normal
   Maven project.

Design constraints:

- **No new file type.** Every artifact is a `.hl` file. There is no `hl.mod`, no
  descriptor format, no second parser.
- **Few concepts.** Everything must be explainable in a few sentences; no feature
  that needs a page of explanation.
- **No inheritance between modules.** Sharing is explicit export/import (see §6).

Non-goals for the first iteration:

- full Maven feature parity (plugins, profiles, resource filtering, lifecycles),
- remote publishing and release management,
- explicit module exports / API boundaries (full jar visibility at first), and the
  related `private` dependencies (compile-only for the declaring module). Maven has no
  equivalent, so enforcing it natively would make the two backends build differently;
  to be designed together with exports. `for runtime`, `optional`, and `for provided`
  cover the cases for now,
- version ranges (versions are exact).

---

## 2. Terminology

| Concept | Meaning |
|---|---|
| **Package** | Namespace of a declaration. Comes from the folder, or from a qualified name (`type toto.MyClass`). Not a per-file property and not an artifact identity. |
| **Module** | A buildable artifact: `group:artifact#version`, sources, dependencies, output. |
| **Workspace** | A root module and the child modules it lists. A single module is a workspace of one. |
| **Caller** | The workspace root of a build. Props and versions flow from it to the modules it builds. |
| **Build backend** | Native `hl`, or Maven through generated poms. |

`package g:a#v` is retired (§10): module identity no longer uses the `package` keyword,
and no `package` statement is required in source files.

---

## 3. The module block

A module is declared with `def module`. `module` is a **contextual keyword**, only
special after `def`. The words inside the block (`deps`, `modules`, `props`,
`versions`, `repositories`, `info`, `maven`) are contextual too; no new top-level
keywords.

```hl
def module "com.example:hello#1.0" {
    deps {
        "org.example:lib#2.0";
        "org.example:test-lib#1.0" for test;
    }
}

type Main { ... }
```

Rules:

1. **Identity belongs to the artifact.** At most one `def module` with coordinates per
   artifact. A second one is an error. In a directory module it is the root `module.hl`;
   in a single-file project it is that file.
2. **Deps belong to the file.** Any file may carry `def module { deps { ... } }` with
   no coordinates. A module's dependencies are the **union** of the identity block's
   deps and the deps of every included file. A file without a `def module` adds none.
3. **Scope follows the source root.** A file under `src/test/hl` contributes test
   scope; under `src/main/hl`, compile scope.
4. **Conflicts are errors.** If two files request different versions of the same
   `group:artifact`, the build fails and names both files.
5. **Traceability.** `hl deps` prints the merged list with the source file of each
   entry.
6. **A single file with a `def module` carrying coordinates is a complete project**
   (requirement 1).

### Packages

- Unqualified names take their package from the folder relative to the source root
  (`src/main/hl/com/example/core/Money.hl` → `com.example.core`; the source roots are
  `src/main/hl` and `src/test/hl`). A file in a package folder therefore needs **no `def package`**
  and no qualified type name: the folder is the package, as in Java. The package is kept exactly as
  the folder (or the statement) spells it; it is never case-folded.
- A qualified name (`toto.MyClass`) states its package explicitly and is **absolute**.
- A loose file with no folder uses the unnamed package.
- An explicit `def package a.b;` statement (optional, HL-GRAMMAR.md §2.2) **wins** over the
  folder for the unqualified names of that file. This is what gives a loose single-file
  project a package.
- If the statement (or a single qualified package) differs from the folder, it is only
  **logged** (info level, shown by `hl check` and the IDE), never a warning or an error.
  Nothing is logged for a loose file, nor for a file whose types are in several distinct
  packages, since a mismatch is then inevitable.
- **One package per file.** A module may hold files that declare different packages. The types
  of a file live in that file's package (`def package lib.model;` → `lib.model.Item`), and the Java
  output follows. The types of one package see each other without an import, as in Java; a type
  of another package is imported as in Java (`import lib.model.*;`). A file that declares no
  package and sits directly in the source root (or outside any source root) belongs to the module's own
  package (the one its `def module` coordinates give). The top-level code of a file (functions and
  statements, which live in the module class) sees the types of its own file's package without an import.
  A package may not have the name of the module class (`com.example.App` for the module `com.example:App`):
  Java forbids a package and a class of the same name, and the compiler reports `HL-E-PACKAGE`.
- **The module class is visible from every file.** Functions and variables declared at the top
  level of any file of the module belong to the module class and are usable by simple name from
  every other file of the module — including classes of other packages. A same-file declaration
  wins; the other files' are the last resort of the lookup, so they never change how an existing
  call resolves. A top-level variable is a static field of the module class (`App.rate`).

### Integration with the HL grammar (checked against HL-GRAMMAR.md)

- **Heads and kinds.** `def` is a soft head followed by a kind word, and `ExtDef` is
  `'def' ExtKind …` with the body defined by the kind. `module` is therefore a kind word
  with its own body grammar (`deps`, `modules`, `props`, `versions`, `repositories`,
  `info`, `maven`). It must be **built in**, not provided by an extension, because
  extensions come from dependencies and `def module` is what declares them. It is
  therefore a **header construct**: parsed by the kernel before extensions are loaded,
  like the existing `@project`/`@deps` directives it replaces, and it must come first in
  the file (see HL-GRAMMAR.md §2.3).
- **Identity is a string.** `def module "g:a#v"` is quoted, like every coordinate in the
  existing grammar (`Coordinate ::= StringLit`, "so it is never parsed as syntax").
  Unquoted coordinates through contextual lexing are possible later as sugar, but are not
  in v1.
- **Annotations.** `Annotation ::= '@' QualifiedName [ '(' [ AnnArg // ',' ] ')' ]`,
  with `AnnArg ::= [ Identifier '=' ] Expr`. So `@id("x")`, `@releases(false)`,
  `@groups("com.a", "com.b")` and a bare `@publish` are valid. Entry annotations in
  `repositories` are a position the `module` kind grammar defines (the language itself
  only places annotations before heads).
- **Contextual words.** `for`, `optional`, `without`, `deps`, ... are contextual: `for`
  is a prelude control word, but inside a `module` body the kind's grammar owns it, as
  with the other contextual words.
- **Strings.** `"""…"""` text blocks exist, so `maven { """…""" }` is valid. In plain
  strings the language gives `${…}` no meaning (only `$"…"` interpolates), so `${name}`
  expansion inside `def module` is done by the module processor. A literal `${` (for
  example Maven's own placeholders in a `maven` fragment) is written `\${`. `$"…"`
  strings are not used in module blocks.
- **Existing directives.** `@project "g:a#v";` and `@deps { "g:a#v" for scope; }` in
  HL-GRAMMAR.md §2.1 are superseded by `def module`. `def syntax`, `@dialect`,
  `@locale` and `@nullsafety` stay directives.
- **Tokens.** `?=` is declared as an assignment operator in the standard dialect. The
  header is lexed before extensions, so the header lexer recognizes `=`, `?=` and `!`
  itself and does not depend on that declaration.
- **`package`** is no longer reserved: `def package a.b;` is the optional Java package
  statement of HL-GRAMMAR.md §2.2. The form `package g:a#v` is retired (§10).

---

## 4. Workspaces and layout

```text
shop/
  module.hl                       def module with `modules`
  core/
    module.hl
    src/main/hl/com/example/shop/core/Money.hl
  app/
    module.hl
    src/main/hl/com/example/shop/app/Main.hl
```

- A directory module has a `module.hl` at its root containing only `def module`, and
  sources under `src/main/hl` and `src/test/hl` (matching `hadra-maven-plugin`).
- A workspace root lists its children:

```hl
// shop/module.hl
def module "com.example:shop#1.0" {
    modules {
        "core";
        "app";
    }
}
```

- Children are **directories** (each with its own `module.hl`). Single-file modules are
  standalone projects, not workspace children, because Maven cannot represent them as
  reactor modules; such an entry is rejected with a hint.
- Nesting is recursive: a child may list children.
- Every module declares its **full coordinates** (or builds them from props, §6). There
  is no derived or inherited coordinate.
- An aggregator (a module with `modules`) carries no sources and no `deps`; it may have
  `props`, `versions`, `repositories`, `info` and `maven`, which flow down to its
  children. If it only aggregates, it may omit coordinates; a synthetic parent pom is
  then generated for Maven.

### `modules` grammar

```hl
modules {
    "core", "app"
    "services/*"
    "libs/**"
    !"libs/legacy"
}
```

- **Entries** are quoted paths relative to the declaring `module.hl`, or NGlob patterns.
  They are not coordinates; a child's identity comes from its own `def module`.
- **Separators** are optional: `;`, `,`, or whitespace. Every entry starts with a quoted
  string, so entries are never ambiguous. The same applies to all blocks.
- **Exclusions** are negated entries (`!"pattern"`). They apply to the whole block
  regardless of position, and an excluded directory takes its subtree with it.
- **Explicit entries** must contain a `module.hl`, otherwise it is an error.
  **Globs** match only directories containing a `module.hl`; a glob matching nothing
  is a warning.
- **No discovery.** An unlisted `module.hl` is not part of the workspace.
- **No escaping.** Paths and globs stay inside the declaring module's directory
  (no `..`).
- **Stable order.** Entries are processed in declaration order; each glob expansion is
  sorted by relative path, segment by segment, in locale-independent byte order
  (alphabetical per folder). Build order is topological with ties broken by this order.
  The same order is used for the generated Maven `<modules>`, diagnostics, and the SBOM.
- **Duplicates.** The same directory reached twice through globs is deduplicated. Two
  identical explicit entries are an error.

### Reactor ownership

Every module has exactly one parent, and directory containment is reactor containment.

1. A module directory owns its subtree. A glob stops descending at a directory that
   contains a `module.hl`, so `libs/**` matches `libs/a` but not `libs/a/sub`;
   whether `sub` is part of the workspace is decided by `libs/a`'s own `modules`.
2. An explicit path cannot reach into another module's subtree. It is an error with a
   hint to list it in the owning module.
3. A directory claimed by two parents is an error.

The caller of a module is the outermost ancestor; props and versions reach nested
modules through their nearest parent.

---

## 5. Dependencies and resolution

1. A dependency whose coordinates match a workspace module is built from source and
   used locally. Otherwise it is resolved externally (Nuts, configured repositories).
2. A dependency without a version takes it from `versions` (§6). An explicit version
   always wins.
3. Version mismatch between a workspace module and a requested version of the same
   artifact is an **error** (matches Maven reactor behavior).
4. Dependencies are transitive by default, as in Maven; scopes and modifiers are in
   §5.1 and conflicts in §5.2.
5. Dependency cycles between modules are errors.

### 5.1 Scopes and modifiers

Modifiers follow the coordinates, with the usual optional separators:

```hl
deps {
    "org.example:util#2.0"
    "org.example:lib#3.1" for runtime
    "org.example:tool#1.0" for optional
    "org.example:big#4.0" without "commons-logging:commons-logging"
}
```

| HL | Maven | Compile cp | Test cp | Runtime / packaged | Transitive to dependents |
|---|---|---|---|---|---|
| *(none)* | `compile` | yes | yes | yes | yes |
| `for provided` | `provided` | yes | yes | no | no |
| `for runtime` | `runtime` | no | yes | yes | yes, as runtime |
| `for test` | `test` | no | yes | no | no |

- `for optional` marks an optional dependency (the existing `ForScope` word list:
  `for test optional` combines both). It is a flag, not a scope: resolved for this
  module, never passed on to dependents.
- `without "g:a"` is a per-dependency exclusion.
- Maven `system` scope is not supported. Maven `import` scope is covered by `versions`
  BOM imports (§6).
- Deps from `src/test/hl` are forced to `test`; an explicit different scope there is an
  error. Under `src/main/hl` the default is compile.
- Scope propagation to dependents follows Maven's rules exactly, so native and Maven
  builds see the same classpaths.

### 5.1.1 Classifier and packaging

Coordinates are Nuts ids: `group:artifact[:classifier]#version[?packaging=pom]`.

```hl
deps {
    "io.netty:netty-transport-native-epoll:linux-x86_64#4.1.110"
    "org.example:util:tests#2.0" for test
    "org.example:platform#5?packaging=pom"
}
```

- **Classifier** is the optional third segment. Maven mapping: `<classifier>`.
- **Packaging** is the `packaging` query property. v1 supports `jar` (default) and
  `pom` only; anything else is an error ("unsupported packaging"). A `pom` dependency
  contributes its transitive dependencies and nothing of its own on the classpath.
  Maven mapping: `<type>pom</type>`.
- **Other query keys** allowed by Nuts ids (`os`, `profile`, `exclusions`, ...) are
  rejected in HL coordinates in v1, with a hint (use `without` for exclusions);
  otherwise the native build could honor conditions Maven cannot express.
- **Managed versions** match exactly on `group:artifact:classifier`; there is no
  fallback to the plain `g:a` entry.
- Different classifiers of the same `group:artifact` are different dependencies for
  conflict checks. The SBOM records classifier and packaging in the purl.
- A module's own identity has no classifier. Workspace siblings with a classifier are
  not supported in v1.

### 5.2 Version conflicts

- **Direct declarations** of the same `group:artifact` with different versions (across
  files of a module, §3 rule 4) are an error.
- **Transitive** conflicts follow Maven: the nearest declaration wins, and the `versions`
  table overrides like `dependencyManagement`.
- Every such choice is recorded in the SBOM (chosen by: nearest, or by `versions`), and
  `hl check` lists them as warnings.

### 5.3 Repositories

Repositories are first-class HL configuration, so the native and Maven builds resolve
from the same places in the same order.

```hl
def module "com.example:shop#1.0" {
    repositories {
        @id("internal") @groups("com.example") "https://repo.example.com/maven"
        @id("snap") @releases(false) "https://snapshots.example.com/maven"
        "https://jitpack.io"          // id derived from host: "jitpack.io"
        !"central"                    // drop an inherited or default repository
    }
}
```

1. **Entry form:** a URL string, optionally preceded by annotations. Separators are
   optional as elsewhere. Annotation syntax is HL's own (`@name(args)`, see §3).
2. **Annotations (v1):** `@id("x")` (repository id, links to credentials),
   `@releases(bool)`, `@snapshots(bool)` (Maven `<releases>`/`<snapshots>`),
   `@groups("group.id"...)` (claims group ids; defends against dependency confusion).
   A claim `g` covers the group `g` **and all its descendants** (`com.acme` covers
   `com.acme.platform` and `com.acme.platform.util`); there are no globs. Rules:
   - **Longest claim wins.** For an artifact's group, take the claims of the whole resolved
     repository list that cover it; the longest one (most segments) decides. Only the
     repositories holding that longest claim are consulted, in resolution order; equal
     claims on several repositories all stay. E.g. `internal` claims `com.acme` and
     `platform` claims `com.acme.platform`: `com.acme.billing` comes from `internal` only,
     `com.acme.platform.core` from `platform` only.
   - **Exclusive.** A claimed group is never looked up in a repository that does not hold
     the deciding claim, and there is no fallback: if the artifact is missing there, the
     build fails. This is the dependency-confusion protection.
   - **Unclaimed groups** are resolved from the repositories that make no claim that
     covers them, as before.
   **Maven mapping of `@groups`:** Maven Resolver has a group-id remote repository filter:
   one file per repository id, `groupId-<repoId>.txt`, one group id per line, and a
   repository without a file is not filtered. `sync-maven` writes these files. Facts from
   the Resolver docs, which differ by version: the default directory is
   `${localRepo}/.remoteRepositoryFilters`; a project-local `${session.rootDirectory}/.mvn/rrf/`
   is possible since Maven 3.9.x but only by setting the basedir property
   (`aether.remoteRepositoryFilter.groupId.basedir`); the filter must be switched on
   explicitly in 1.x (`aether.remoteRepositoryFilter.groupId=true`) and is on by default in
   2.x. In 2.x a plain id covers that group and its subgroups, as `@groups` does, and `!id`
   negates, the last rule winning: so for a claim `com.acme` on one repository and a longer
   claim `com.acme.platform` on another, `sync-maven` writes `com.acme` then
   `!com.acme.platform` for the first, and `com.acme.platform` for the second. Resolver 1.x
   documents only one id per line, without negation, so longest-match cannot be expressed
   there. **Both are supported through the reserved prop `hl.maven.resolver`** (§6):
   `"1"` (default, Maven 3.9.x) writes plain lines only, switches the filter on with
   `aether.remoteRepositoryFilter.groupId=true`, and warns for every pair of overlapping
   claims, which Maven then enforces less strictly than the native build; `"2"` (Maven 4,
   Resolver 2.x) also writes the `!` lines, so longest-match holds. The properties and files
   are written under `.mvn/` (`maven.config`, `rrf/`) and the basedir property points at
   `.mvn/rrf/`; that Resolver properties can be set through `.mvn/maven.config` is expected
   (it takes command-line options) but must be verified when implemented. Gap in every version: the filter limits what a repository may serve but does not
   stop an unclaiming repository from serving a claimed group, so exclusivity is a
   native-only guarantee: `sync-maven` prints a warning that it is not enforced under Maven,
   and `hl check-maven` reports it.
3. **Ids:** a bare URL gets an id derived from its host. Two repositories with the same
   id in one list are an error unless they come from different levels (below).
4. **Flow:** from the caller down, like `props` and `versions`. The same id at both
   levels: own wins.
5. **Resolution order (stable, first match wins):** own entries, then the caller chain
   from nearest to root, then the toolchain defaults (Nuts configuration or Central).
6. **Exclusions:** `!"id"` (id glob) removes entries from the inherited list (caller
   chain plus defaults), never from the module's own entries. The defaults have
   well-known ids (e.g. `central`); `!"*"` drops everything inherited, for locked-down
   builds.
7. **No secrets in source.** Credentials are looked up by repository id from the user's
   own configuration (Nuts configuration for the native build, `settings.xml`
   `<server id>` for Maven).
8. **Maven mapping:** `sync-maven` writes `<repositories>` into each pom in resolved
   order, including the toolchain defaults other than Central (Maven does not know the
   Nuts configuration; Central stays implicit and last). The SBOM records the repository
   id of each resolved artifact.
9. **Plugin repositories are Maven-only.** HL has no build plugins, so there is no HL
   counterpart: `<pluginRepositories>` goes in the `maven` block (§8.1).
   Syntax extensions and dialects (`def syntax`, `@dialect`) are ordinary coordinates
   resolved from `repositories`; to trust them from one repository only, limit that
   repository with `@groups` (e.g. `@groups("net.thevpc.hadralang")`).
   Update intervals, checksum policy, mirrors, proxies and offline mode are user
   configuration (Nuts configuration, `settings.xml`), not source; only `@releases` and
   `@snapshots` are in source.
10. **Publish targets:** `@publish` marks a repository as a deploy target (§5.4).

### 5.4 Publishing metadata and targets

**`info` block** (contextual word) holds descriptive metadata in the `=` entry form:

```hl
def module "com.example:shop#1.0" {
    info {
        description  = "Shop platform"
        url          = "https://example.com/shop"
        organization = "Example Inc"
        license      = "Apache-2.0"                       // SPDX id, repeatable
        scm          = "https://github.com/example/shop"
        developer    = "Jane Doe <jane@example.com>"      // repeatable
    }
}
```

1. **Flow** from the caller down, like `props`. A key set in a module overrides the
   caller's key.
2. **Lists** (`license`, `developer`): if a module sets any, its list **replaces** the
   caller's list for that key; no merging.
3. **Derived values:** a license SPDX id gives name and URL; for well-known hosts
   (GitHub, GitLab) the `scm` URL gives connection, developer connection, and tag.
   Other hosts can be given extra scm fields through annotations later.
4. **Mapping:** `info` becomes the standard pom elements (`description`, `url`,
   `organization`, `licenses`, `scm`, `developers`) and fills the SBOM license and
   supplier fields and `module.tson`. Anything else stays in the `maven` block.

**Publish targets** are repositories marked `@publish`:

```hl
repositories {
    @id("central-staging") @publish "https://s01.oss.sonatype.org/service/local/staging/deploy/maven2"
    @id("central-snap") @publish @snapshots(true) @releases(false) "https://s01.oss.sonatype.org/content/repositories/snapshots"
}
```

- Same flow, ids, and credentials-by-id rule as §5.3. `@publish` entries are not used
  for resolution unless they are also readable repositories.
- Maps to Maven `<distributionManagement>` (the snapshot and release flags select
  which); native `hl publish` deploys to the same place.
- **Signing** keys are never in source (`hl publish --sign`, user configuration).
  **Sources and javadoc jars** are build outputs controlled by command flags, not
  language syntax.

---

## 6. Props and versions (export, not inheritance)

Two blocks in `def module`, same flow and precedence.

**`props`** — named string values, used as `${name}` in strings inside `def module`:

```hl
def module "com.example:shop#1.0" {
    props { lib = "2.0"; }
}
```

**`versions`** — managed dependency versions and BOM imports:

```hl
def module "com.example:shop#1.0" {
    versions {
        "org.springframework.boot:spring-boot-dependencies#3.3.0";  // import a BOM
        "org.example:util" = "2.0";                                  // set one version
    }
}
```

A line with `#version` and no `=` imports a BOM (Maven `dependencyManagement`, or an
HL module's `versions` block). A line with `=` sets one version.

### Flow

Values flow **down the build** from the caller (the workspace root) to the modules it
builds. A dependency's props are never visible. Nothing flows from a dependency to its
dependents except through an explicit `versions` BOM import.

### Precedence (strongest first)

1. the module's own `=`
2. the caller (workspace root)
3. imported BOMs
4. the module's own `?=` (default, used only if nothing else sets the value)
5. otherwise an error

`=` is own and wins; `?=` is a default that only applies if nothing else does, for
example when the module is built standalone. Two imported BOMs that disagree on the
same coordinates are an error unless a module or its caller states the value.

### Built-in props

Every module has `module.group`, `module.artifact`, `module.version`, `module.id`
(full `g:a#v`). The nearest caller's identity is `caller.group`, `caller.artifact`,
`caller.version`, `caller.id`.

- A module may give a `caller.*` prop a default with `?=` (for standalone builds, see the
  example below) but not assign it with `=`.
- Identity strings may use props and `caller.*`, but not `module.*` (an identity cannot
  depend on itself).

### Reserved props (`hl.*`)

Module-wide defaults for settings that are file-level directives in the grammar, and
toolchain settings:

| Prop | Values | Directive it defaults / effect |
|---|---|---|
| `hl.nullsafety` | `off`, `warn` (default), `on` | `@nullsafety` |
| `hl.locale` | BCP 47 tag | `@locale(...)` |
| `hl.maven.resolver` | `"1"` (default), `"2"` | none: selects what `sync-maven` writes for `@groups` (§5.3) |

```hl
def module "com.example:shop#1.0" {
    props { hl.nullsafety = "on" }
}
```

- They flow from the caller and follow the usual precedence (`=`, `?=`), so setting one
  at the workspace root covers every module.
- A file's own directive wins for that file.
- The `hl.` prefix is reserved for toolchain settings. An unknown `hl.*` name or an
  invalid value is a build error; user props must not start with `hl.`.

### Example

```hl
// shop/module.hl
def module "com.example:shop#1.0" {
    modules { "core"; "app"; }
    versions {
        "org.springframework.boot:spring-boot-dependencies#3.3.0";
        "org.example:util" = "2.0";
    }
}
```
```hl
// shop/core/module.hl
def module "com.example:shop-core#${caller.version}" {
    props { caller.version ?= "1.0"; }        // standalone default
    versions { "org.example:util" ?= "2.0"; } // standalone default
    deps {
        "org.example:util";                   // version from versions
        "org.springframework:spring-core";    // version from the BOM
    }
}
```

Changing `util` or the workspace version means editing the root only.

### The caller

The caller is the **workspace root**, found by walking up from wherever the build is
invoked. The same module builds the same way from any directory.

---

## 7. Build behavior

- `hl build` at the root builds all modules in dependency order, one jar per module.
- `hl build --module <name|coords>` builds that module and the workspace modules it
  depends on.
- Per module: classes, generated sources (if transpiling), jar
  `<artifact>-<version>.jar`, incremental state under `target/`.
- Layout matches Maven defaults: `target/`, `src/main/hl`, `src/test/hl`.

### Build outputs

- `target/sbom.json` — standard SBOM (CycloneDX) with resolved coordinates, scope,
  origin (workspace or repository), hashes, and how each version was chosen.
- `META-INF/hl/module.tson` inside the jar — identity, resolved props, resolved deps
  and versions, available to code through a built-in accessor.
- `META-INF/hl/index.tson` — packages and types, `def import` / `def syntax` entries, syntax classes, and
  resolution-changing declarations (SPEC §13.6 rule 8); derived data used for resolution and tooling.
- Aggregators emit a merged workspace SBOM.

### 7.1 Commands

The model depends on these commands; syntax, flags, and output are specified in
[HL-CLI.md](HL-CLI.md).

| Command | Meaning |
|---|---|
| `hl new <g:a[#v]> [--single-file\|--workspace]` | create a directory module, a single-file project, or a workspace |
| `hl build` | build all modules in dependency order |
| `hl build --module <name\|coords>` | build one module and the workspace modules it depends on |
| `hl test` | build and run the tests under `src/test/hl`; `hl build` does not compile or run tests |
| `hl run` / `hl clean` | build then run `main` / remove build output (replace the old `--run` / `--clean` flags) |
| `hl deps` | merged dependency list with the source file of each entry (§3) |
| `hl check` | warnings, e.g. transitive conflict choices (§5.2) |
| `hl sync-maven` / `hl check-maven` | generate poms / detect drift (§8) |
| `hl publish [--sign] [--skip-tests]` | run the tests, then deploy to `@publish` repositories (§5.4) |

Every command resolves the workspace root by walking up from the current directory, so
it behaves the same from any directory.

---

## 8. Maven interoperability

HL is the source of truth; poms are generated.

- `hl sync-maven` writes a `pom.xml` per module and an aggregator pom with `<modules>`.
  Poms are standalone, with explicit GAVs and no `<parent>` inheritance.
- BOM imports become import-scope entries in `<dependencyManagement>`; `=` versions
  become `<dependencyManagement>` entries or resolved versions; props are resolved.
- Poms carry a "generated, do not edit" header, are committed so `mvn package` works on
  a clean checkout, and `hl check-maven` detects drift (CI).
- Every pom uses `hadra-maven-plugin` for `src/main/hl` and `src/test/hl`, at the version
  of the toolchain that generated the poms; `hl check-maven` flags a different version as
  drift. If the plugin is not on Central, its repository is a plugin repository declared
  in the `maven` block.
- Maven-only needs use the `maven` block (§8.1).

### 8.1 The `maven` block (raw-XML escape hatch)

No sidecar file: the fragment is inline in `def module`, as an HL multi-line string.

```hl
def module "com.example:shop-core#1.0" {
    maven {
        """
        <licenses>
          <license><name>Apache-2.0</name></license>
        </licenses>
        <build>
          <plugins>
            <plugin><artifactId>maven-source-plugin</artifactId></plugin>
          </plugins>
        </build>
        """
    }
}
```

1. **Merge.** The fragment's top-level elements are appended to the generated
   `<project>`. Plugins under `<build><plugins>` are appended to the generated plugin
   list (which already holds `hadra-maven-plugin`). Any other collision with an element
   the generator emits (`dependencies`, `modules`, `dependencyManagement`) is an error;
   those come from `deps`, `modules`, and `versions`. `<pluginRepositories>` is appended
   like plugins.
2. **Props.** `${...}` is expanded from the module's props and `module.*` at sync time.
3. **Maven only.** The native build ignores the block and prints a note. The block is
   part of `sync-maven` output and covered by `hl check-maven`.
4. **Flow and append.** Like `props`, the block flows down from the caller: a fragment in
   the workspace root applies to every module (and to the root's own pom), and a
   module's own fragment is **appended** after the inherited ones, nearest caller last.
   For list-like elements (`<pluginRepositories>`, `<build><plugins>`, `<profiles>`,
   `<properties>`) the entries are concatenated; for a property name set at several
   levels the module's own value wins. Any other top-level element present at more
   than one level is replaced by the module's own (nearest) one. `${...}` is expanded
   per module, so a shared fragment can use `module.*`.
5. **Dependency repositories are not for this block.** They are first-class HL
   configuration (§5.3), so that native and Maven builds resolve from the same places.
   Plugin repositories, which only Maven has, belong here.

---

## 9. IDE / NetBeans implications

- With committed poms, NetBeans sees a normal Maven multi-module reactor, and HL
  services apply per module.
- Needed: cross-module index and completion over sibling sources, module-aware project
  tree, multi-module wizard, per-module run/debug, diagnostics for unresolved
  siblings, props/versions, and BOM entries.
- The IDE reads `module.hl` and `def module` blocks with the normal HL parser, so
  project discovery needs no extra format.

The earlier experimental `module name { ... }` package-like blocks inside source files
did not implement this model and are removed.

---

## 10. Migration

- `package g:a#v` and `import package` are what the compiler implements today
  (STATUS.md); `@project` / `@deps` exist only in the specs. All are replaced by
  `def module`. The implemented forms stay accepted for one release with a deprecation
  warning, then are removed.
- The flag-only `hl` command line is replaced by subcommands, with the old form kept for
  one release (HL-CLI.md §7).
- `hadra-maven-plugin` behavior for `src/main/hl` and `src/test/hl` is unchanged.

---

## 11. Decisions

| # | Question | Decision |
|---|---|---|
| D1 | Single-file identity syntax | `def module "g:a#v" { ... }` |
| D2 | Package vs module | Separate; package from folder or qualified name |
| D3 | Descriptor file | `module.hl` (an ordinary `.hl` file) |
| D4 | Descriptor syntax | Same `def module` block as everywhere |
| D5 | Layout | `module.hl` at root + `src/main/hl`, `src/test/hl` |
| D6 | Child references | Directories only (paths or NGlob patterns, with `!` exclusions); single-file modules are standalone |
| D7 | Coordinates | Explicit full coordinates; no derivation or inheritance |
| D8 | Parent code | Aggregators carry no sources |
| D9 | Local resolution | Workspace modules override external repositories |
| D10 | Version mismatch | Error |
| D11 | Build selection | Root builds all; `--module` builds transitive workspace deps |
| D12 | Output | Maven-like `target/` + one jar per module |
| D13 | Maven source of truth | HL descriptors; poms generated |
| D14 | Poms committed | Yes, with `hl check-maven` drift check |
| D15 | Legacy `@project` / `@deps` and `package g:a#v` | Replaced by `def module`; the implemented `package g:a#v` / `import package` forms stay one release with a deprecation warning |
| D16 | Module exports and `private` deps | Full jar visibility first; `private` deferred and designed together with exports (JPMS: packages exported by default, `@private def package p;` hides one; `requires`/`opens`/`provides` later in the module block; SPEC §13.6 rule 9, OD-34) |
| D17 | Package-like `module foo {}` blocks | Removed |
| D18 | Sharing versions | `props` and `versions` flowing from the caller |
| D19 | Caller | The workspace root |
| D20 | Per-file deps | Allowed, unioned, conflicts are errors |
| D21 | Embedded module info | `META-INF/hl/module.tson` |
| D22 | Scopes | `for provided`, `for runtime`, `for test`, plus `for optional` and `without "g:a"`; Maven propagation rules |
| D23 | Transitive conflicts | Direct: error; transitive: Maven nearest-wins, `versions` overrides, recorded in SBOM |
| D24 | Maven escape hatch | Inline `maven { """...""" }` block; per module, merged into the generated pom, ignored by native build |
| D25 | Repositories | First-class `repositories` block (§5.3): URL entries with annotations, flow from caller, `!` exclusions, not in the `maven` block |
| D26 | Annotations on entries | Annotations are the extension mechanism for entry metadata (repositories; not used for `deps`, which use Nuts id syntax) |
| D27 | Publishing metadata | First-class `info` block (§5.4), flows from caller, own overrides per key, own list replaces caller list |
| D28 | Publish targets | `@publish` annotation on a repository entry; maps to `distributionManagement` |
| D29 | Classifier and packaging | Nuts id syntax: `g:a:classifier#v?packaging=pom`; v1 packaging `jar` and `pom` only; other query keys rejected; `without` stays the exclusion syntax |
| D30 | Module-wide `@nullsafety` / `@locale` | Reserved props `hl.nullsafety`, `hl.locale`; file directives still win; `hl.*` reserved for the toolchain |
| D31 | Plugin repositories | Maven-only: `<pluginRepositories>` in the `maven` block; defaults other than Central written out in generated poms; finer policy is user configuration |
| D32 | `maven` block flow | Flows from the caller; own fragment appended after inherited; list-like elements concatenated, other elements replaced by the nearest |
| D33 | `@groups` | A claim covers the group and all its descendants; longest claim wins across the repository list; exclusive in the native build; Maven gets allowlists (plain and `!` lines on Resolver 2.x) plus a warning |
| D34 | Maven Resolver versions | Both supported: `hl.maven.resolver` `"1"` (default, plain allowlists, warning on overlapping claims) or `"2"` (adds `!` lines for longest-match) |

### Still open

- Unquoted coordinates via contextual lexing (deferred as additive sugar).
- Review the proposed grammar (HL-GRAMMAR.md §2.3) with the Jeep kernel owners: header
  lexing of `=`, `?=`, `!` before extensions load.
- Maven filter generation (§5.3): verify that the basedir and enable properties work from
  `.mvn/maven.config` (not stated in the docs), and the Resolver version shipped by each
  supported Maven release.
- CLI decisions left in [HL-CLI.md](HL-CLI.md) §8 (JSON schemas, an HL-specific test
  framework, further `hl new` templates).
