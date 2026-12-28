# HadraLang NetBeans Plugin (`hl4nb`)

NetBeans module providing HadraLang (`.hl`) support for Maven projects.

Targets **NetBeans 32 (`RELEASE320`)** and **Java 17+** (built/tested with Maven 3.10 and JDK 25).
For an older NetBeans platform change the `nb-version` property in `pom.xml`
(for example `RELEASE300`, `RELEASE310`).

## Features

- Editor support for `.hl` files through the standalone HadraLang LSP server:
  - MIME/DataObject/editor registration for `text/x-hl`.
  - TextMate grammar (`hl.tmLanguage.json`) for base lexical coloring plus
    LSP semantic highlighting, diagnostics, completion, hover, definition,
    references, rename and formatting from `hadra-lsp-server`.
- NetBeans-specific project integration:
  - Source roots: `src/main/hl` and `src/test/hl` (same layout as
    `hadra-maven-plugin`), with project tree nodes and PackageView groups.
  - New Project wizard (`HadraLang Maven Project`) generating a clean Maven
    project with a working `hadra-maven-plugin` build and `Main.hl`.
  - File templates (`HadraLang Class`, `HadraLang Script`, `HadraLang File`).
  - **Run HadraLang File** action (file context menu, editor popup, Run menu and
    Run toolbar) for `.hl` files with a `main` method or top-level script
    statements. The file is compiled with the embedded Hadra compiler in a
    separate JVM and its output is shown in the `HadraLang` output tab.
  - Maven action token mapping for files in `src/main/hl`.

## Build

From `hadra-lang/`:

```bash
mvn -pl ide-support/lsp-hadra install -DskipTests
mvn -pl ide-support/hl4nb -am -DskipTests package
```

The language server is launched with
`nuts -B -y net.thevpc.hl:hadra-lsp-server#1.2.0.0 --stdio`. For development,
override it with `-Dhadra.lsp.server=/path/to/hadra-lsp-server-1.2.0.0-all.jar`
(or `HADRA_LSP_SERVER`), and optionally set `hadra.nuts` / `HADRA_NUTS` and
`hadra.offline` / `HADRA_OFFLINE`.

The NetBeans module archive is written to:

```
ide-support/hl4nb/target/hl4nb-1.2.0.0.nbm
```

Install it with **Tools → Plugins → Downloaded → Add Plugins...** in NetBeans
(or drop the `.nbm` into a NetBeans installation).

## Tests

Pure-Java unit tests cover lexer categories/tokens, lexer coverage/error
recovery, parser diagnostics safety, symbol scanning, completion engine,
structure scanner/folding and project templates:

```bash
mvn -pl lib/hadra-lang,build/hadra-build-tool -am -DskipTests install
mvn -pl ide-support/hl4nb test
```

> If you run `mvn -pl ide-support/hl4nb -am test`, also pass
> `-Dsurefire.failIfNoSpecifiedTests=false` when filtering with `-Dtest=...`.

## Notes

- The module embeds the HadraLang build tool, stdlib, Jeep, Nuts runtime and
  ASM as module libraries; `org-netbeans-modules-maven` is a real module
  dependency (public API packages only).
- Annotation processing is explicitly enabled (`<proc>full</proc>`) because
  JDK 23+ no longer runs NetBeans layer-generating annotation processors
  implicitly. Without it the module loads without its project/language
  registrations.
- Known limitation: full project-wide semantic type checking/refactoring and
  Java/build execution are delegated to Maven/NetBeans; completion
  uses the compiler AST when available and a tolerant lexical/index fallback
  for incomplete code.
