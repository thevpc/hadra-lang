# HL Command Line — Draft

**Status:** Proposal. Built on the current `hl` entry point (`HLMain.java`, flag-driven) and
on the module design ([HL-MODULES-DESIGN.md](HL-MODULES-DESIGN.md)). Items marked
*(proposed)* are not decided.

---

## 1. Synopsis

```
hl [global options] <command> [command options] [arguments]
```

The current tool has no subcommands: it takes task flags and source files
(`hl [--clean] [--java|--c|--cpp|--cs] [--run] [-i] [-r dir] files…`). The subcommand form below
replaces it; the old form stays accepted for one release (§7).

## 2. Global options

| Option | Meaning |
|---|---|
| `-r`, `--root <dir>` | Project or workspace root. Existing option. Without it, the root is found by walking up from the current directory to the outermost enclosing `module.hl` (modules §4, §6), so a command behaves the same from any directory. |
| `-i`, `--incremental` | Incremental build state. Existing option. |
| `--offline` | Resolve from local state only; fail instead of fetching. *(proposed)* |
| `--format text\|json` | Output format of commands that print structured data (`deps`, `check`, `check-maven`). Default `text`. *(proposed)* |
| `-q`, `--quiet` / `-v`, `--verbose` | Less or more diagnostics. *(proposed)* |

## 3. Commands

| Command | Meaning | Defined in |
|---|---|---|
| `hl new <group:artifact[#version]> [--single-file \| --workspace]` | Create a project (see below) | modules §3, §4 |
| `hl build [--module <name\|coords>]… [target]` | Build all modules of the workspace in dependency order, or the named module(s) and the workspace modules they depend on | modules §7 |
| `hl build <file.hl>…` | Build an ad hoc or single-file project from the given sources (the current usage) | modules §3 |
| `hl run [--module <name\|coords>] [target] [-- args…]` | Build, then run the module's `main`. Replaces `--run` | modules §7 |
| `hl test [--module <name\|coords>]… [target]` | Build the module(s) and run the tests under `src/test/hl` (test scope, modules §5.1). `hl build` compiles main sources only and does not compile or run tests | modules §7 |
| `hl clean [--module <name\|coords>]` | Remove build output. Replaces `--clean` | modules §7 |
| `hl deps [--module <name\|coords>]` | Print the module's merged dependencies with the source file of each entry | modules §3 |
| `hl check` | Report warnings: transitive conflict choices, undefined props, ... | modules §5.2 |
| `hl check --contracts` | Print the role of every class and the dependency edges | HL-DIALECT-V1-DECISIONS |
| `hl sync-maven` | Generate the Maven poms (and `.mvn` filter files) from the HL modules | modules §8 |
| `hl check-maven` | Detect drift between the committed poms and the HL modules | modules §8 |
| `hl publish [--sign] [--skip-tests]` | Build, run the tests, then deploy to the repositories marked `@publish`. `--skip-tests` bypasses the test run | modules §5.4 |

`--module` accepts a directory name relative to the root, or full coordinates; it may be
repeated for `build` and `test`.

### `hl new`

```
hl new "com.example:hello#1.0" [--single-file | --workspace]
```

- **Default:** a directory module named after the artifact: `module.hl` (`def module "…" { }`),
  `src/main/hl/<group path>/<artifact>/Main.hl` with a hello-world `main`, and an empty `src/test/hl/`.
  A character of the artifact that is not valid in a package name becomes `_` *(proposed)*.
- **`--single-file`:** one `<artifact>.hl` with the `def module` block and a hello-world `main`; no folders.
- **`--workspace`:** an aggregator `module.hl` (`modules { "app" }`, no sources) plus one child `app/`
  built like the default case.
- The coordinates are required (no interactive prompt) and must be quoted in the shell so the `#` is not a
  comment. The version defaults to `1.0`.
- It never overwrites: an existing non-empty target is exit code 1. It writes no poms (run
  `hl sync-maven`) and no version-control files.

### Tests

- **JUnit Platform only in v1.** `hl test` runs the JUnit Platform launcher over the test classpath;
  the framework is whatever the module's `for test` dependencies provide (e.g.
  `"org.junit.jupiter:junit-jupiter#5.10.2" for test`). If `src/test/hl` has sources and no JUnit
  Platform engine is on the test classpath, `hl test` fails with a hint to add one; it never passes
  silently. No HL-specific test framework in v1.
- **Output:** a console summary (totals and each failure). XML reports are written to
  `target/surefire-reports/`, the directory and format of Maven's Surefire, so CI tooling reads either
  build. `--format json` does not apply to test output in v1.
- **Filter:** `hl test --tests <pattern>` selects test classes or methods *(proposed)*; under Maven it
  maps to `-Dtest=`.
- **Maven:** `sync-maven` adds the Surefire plugin at a pinned version, checked by `check-maven` like the
  `hadra-maven-plugin` version.
- **`publish`** runs the tests first, as `mvn deploy` does; failing tests exit with code 1 and nothing is
  uploaded.

### Targets

`[target]` is one of the existing backend flags: `--java` (default), `--c`, `--cpp` (`--c++`),
`--cs` (`--c#`). `sync-maven`, `check-maven` and `publish` are Java-backend only; with another
target they fail with a usage error.

## 4. Exit codes *(proposed)*

| Code | Meaning |
|---|---|
| 0 | Success |
| 1 | Failure: compile error, resolution error, version conflict, claimed group not found, failing tests, ... |
| 2 | Usage error: unknown option or command, option invalid for the target |
| 3 | `check-maven` found drift (poms differ from what `sync-maven` would write) |

## 5. Output

Results go to standard output, diagnostics to standard error. With `--format json`,
`deps`, `check` and `check-maven` print one JSON document on standard output. Its schema is
not specified yet.

## 6. Configuration and credentials

Credentials are never read from `.hl` files. They are looked up by repository id: the Nuts
configuration for the native build, Maven `settings.xml` `<server id>` for Maven (modules
§5.3). Mirrors, proxies, update and checksum policy and offline defaults are user
configuration as well.

## 7. Legacy form

The flag-only form is accepted for one release with a deprecation warning and is mapped:

| Old | New |
|---|---|
| `hl [targets] files…` | `hl build [target] files…` |
| `hl --run …` | `hl run …` |
| `hl --clean …` | `hl clean …` |
| `-i`, `-r` | unchanged (global options) |

## 8. To specify

- An HL-specific test framework, if any, on top of the JUnit Platform.
- Further `hl new` templates, if any.
- JSON schemas of the structured outputs.
- Shell completion.

## 9. Implementation notes (2026-12-28)

What `hl` does today (`HLCli`, `build/hadra-build-tool`, covered by `TestHLCli`):

- **Where it works.** `build`, `run`, `clean`, `deps`, `test`, `publish` act on the module of the folder you are in (the folder of the nearest
  `module.hl`; inside a workspace, that module only) or, with `--module`, on the named modules; at the workspace root, on every buildable module.
  Files given on the command line are compiled as an ad hoc project; `-r` fixes the root.
- **build/run** compile in the tool's JVM. The modules of a workspace are built after the workspace modules they depend on, and the output of a
  module (`target/hl/classes`) is on the class path of its dependents. The other dependencies (`def deps`, in a module or in a script) are
  resolved by Maven (`mvn dependency:build-classpath` over a small pom: versions, transitive dependencies, exclusions and `--offline` are Maven's) and
  put on the class path; the compiler does not read them from the header.
- **`@auto def deps`** applies the `def import` and `def syntax` lines of the dependency's module file (a workspace module's `module.hl`, or
  `META-INF/hl/env.hl` of its jar, which the compiler writes); a dependency that publishes none is an error.
- **test and publish** run `hl sync-maven` for the module, then Maven (`test`, `deploy`). The generated pom binds `hadra-maven-plugin:hl`
  (main) and `hadra-maven-plugin:hl-test` (`src/test/hl`), depends on the runtime library `net.thevpc.hl:hadra-lang`, and pins Surefire;
  the tests are `.hl` classes with JUnit annotations. `--tests` is `-Dtest=`. `mvn` must be on the PATH.
- **Not done:** `--format json`, the transitive `hl check` warnings of the module merge beyond what `hl deps` reports, the shell completion beyond the flag names.

