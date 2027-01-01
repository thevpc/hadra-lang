# HadraLang standalone LSP server — design note

Status: implementation design for Phase 7.

## 1. Goal and scope

Provide a standalone HadraLang Language Server Protocol server
(`net.thevpc.hl:hadra-lsp-server:1.2.0.0`) for `.hl` files that speaks LSP over
stdio and serves:

1. diagnostics and document symbols;
2. definition and completion;
3. references and rename.

The compiler-backed IDE model and its API live in `hadra-lang/ide-support/lsp-core`
(`hadra-lsp-core`), shared by the server and the NetBeans plugin; the LSP4J server
lives under `hadra-lang/ide-support/lsp-hadra` and depends on it. Both use the
`hadra-build-tool` compiler and evolve with it; compiler changes needed for
LSP compliance (declaration metadata, completion hardening, the `HLSPCompiler`
snapshot API) belong in `hadra-build-tool` rather than in a parallel parser in
the plugin.

The implemented language follows the compiler: its legacy dialect plus the
Standard Dialect v1 slice that the compiler's `HDialectV1` front end rewrites
(`@dialect prelude;` / `def module` files). The LSP runs that same front-end
preprocessing and maps all positions back to the original source, so compiler
dialect progress is picked up automatically rather than reimplemented here.

Out of scope: hot reload, debugging, a native IntelliJ PSI parser, publishing,
and Java generation/compilation from the LSP server.

## 2. Compiler dependencies and Java baseline

The server depends on:

- `org.eclipse.lsp4j:org.eclipse.lsp4j:0.23.1` for the LSP JSON-RPC protocol;
- `net.thevpc.hl:hadra-build-tool:1.2.0.0` (parser, stages, indexer,
  completion, AST, tokenizer);
- the transitive `jeep` tokenizer/AST library and `hadra-lang` runtime library
  required by those artifacts;
- Nuts to initialize the workspace and start the JVM environment.

The `net.hl.lsp.api` value/interface classes are owned by this module; there is
no dependency on `net.thevpc.nlsp:lsp-api` or any other NLSP artifact. The
server is compiled with Java 17.

The compiler's `HCompilerLog` prints through a Nuts session and `HL.compile()`
prints a build-tool banner/footer. The plugin does not call `HL.compile()` for
the LSP path. Instead `HLSPCompiler` (in `hadra-build-tool`) runs the same
front-end stages on an `HProject` with a silent `DefaultJCompilerLog` subclass
and only the `RESOLVED_AST` task. No file generation, Java compilation or
execution runs in the language server. All errors are contained and never leak
to stdout; the server keeps stdout exclusively for LSP JSON-RPC frames and
redirects other output to stderr.

## 3. File recognition

- Language ids: `hl`, `hadra`, `hadra-lang`, `text/x-hl`.
- File patterns: `*.hl`.
- Server artifact: `net.thevpc.hl:hadra-lsp-server:1.2.0.0` (main class
  `net.hl.lsp.HadraLspMain`, launched with `--stdio`).
- Packaging: the thin Maven artifact is launched through Nuts
  (`nuts -B -y net.thevpc.hl:hadra-lsp-server#1.2.0.0 --stdio`); the build also
  attaches a self-contained `hadra-lsp-server-1.2.0.0-all.jar` runnable with
  `java -jar ... --stdio` (the embedded hadra-lang artifact is extracted for
  compiler standard-library resolution).
- IDEs (NetBeans `hl4nb`, IntelliJ `hl4idea`) launch this server over stdio
  directly; they do not go through NLSP.

## 4. Analysis architecture

### 4.1 Compiler-backed model

The LSP is a thin adapter over the Hadra compiler. All language knowledge
comes from `net.hl.compiler.lsp.HLSPCompiler` in `hadra-build-tool`:

- `HLSPCompiler.compile(...)` runs the compiler front end (dialect rewrite,
  template expansion, construct registry) and the real Hadra parser/stages
  02–05 (`HStage02Preprocessor`, `HStage03Indexer`,
  `HStage04DefinitionResolver`, `HStage05CallResolver`) with a silent log,
  then builds a snapshot from the compiler AST, resolved `HNElement`s, tokens
  and index;
- the snapshot exposes compiler diagnostics, symbols, identifier occurrences
  (declaration and reference ranges), definition/reference lookup, completion,
  hover data and compiler-tokenized semantic tokens;
- `lsp-hadra` only converts those results to `net.hl.lsp.api` value types. It does not
  reimplement tokenization, parsing, scoping or type resolution.

Because HadraLang is still evolving, this boundary is deliberate: when the
compiler adds a construct, changes syntax or improves resolution, `lsp-hadra`
picks it up through the compiler snapshot rather than through a parallel
parser. The compiler API is the place to add incremental/IDE features.

Compiler-side enhancements made for this phase:

- `HLSPCompiler` / `HLSPCompiler.Snapshot`: IDE model built from the compiler
  parser, stages, AST and element/type index (symbols, occurrences,
  definition, references, rename support, completion, tokens);
- shared front-end source preparation (`HStage01Parser.preprocessSourceTexts`):
  Standard Dialect v1 rewrite and template expansion used by both the compiler
  and the LSP model;
- `HDialectV1.MappedText` / `rewriteWithMap` and `SourceMapping` in
  `HLSPCompiler`: bidirectional offsets between the LSP source and compiler
  text, so diagnostics, symbols, references, rename edits, hover ranges and
  completion positions stay exact after dialect rewrites;
- resolved source-field elements now carry their declaration token/source
  (`HStage04DefinitionResolver`);
- `HCompletion` no longer aborts on synthetic/lambda child token ranges; it
  returns proposals instead of logging a severe internal error.

### 4.2 Diagnostics

Diagnostics come from the compiler log entries with level `WARNING` or above;
`INFO` entries (stage/indexing progress) are ignored. Each `JSourceMessage` is
converted to a `Diagnostic` with:

- severity: `ERROR` for `SEVERE`, `WARNING` for `WARNING`;
- code: compiler message id (`S044`, `X400`, ...) or a fallback `HL_ERROR`;
- source: `hadra-lang`;
- range: `JTextSourceToken` character offsets clamped to the document, or the
  first character as a last resort when the compiler gives no token.

Messages are sorted by position and deduplicated by `(range, code, message)`.
The parser is run on the current text, so errors for invalid syntax have exact
ranges. Semantic errors (unresolved symbols, type mismatches) come from stages
04/05. If a stage stops early because parsing failed, parser diagnostics are
still returned.

The compiler analysis parses and resolves the current document (together with
the project's other `.hl` files when available) so cross-file symbols and
overridable constructs are seen by stages 03–05. Diagnostics are filtered to
the current document.

### 4.3 Project indexing

The LSP server tracks open `TextDocument` state via `didOpen`/`didChange`/`didClose`
and receives workspace folders on `initialize`. It keeps a
lightweight per-project source cache keyed by an inferred project root:

- The root is inferred from the document URI: walk up looking for
  `src/main/hl`; otherwise use the document's sibling directory (examples,
  standalone scripts). Test/non-file URIs keep an in-memory single-document
  root.
- On demand, collect `.hl` files under the root (prefer `src/main/hl` when it
  exists; skip `target`, `.git`, `.idea`, `build`, `out`). Each file is cached
  by path with `(lastModified, size)` and read directly; the currently open
  document text always overrides the disk version.
- Every compiler snapshot receives the complete project source list (with the
  current document last/winning), so `HConstructRegistry` sees all construct
  declarations and the compiler index/stages see sibling types, functions and
  methods. Compiler diagnostics are filtered back to the current document and
  occurrences keep the source name for cross-file definition/references/rename.
- A module/source root with a sibling `module.hl` descriptor is detected by
  `HadraProjectState.v1Module()` and passed to `HLSPCompiler.compile(...,
  forceV1)`; each code file inherits Standard Dialect v1 from its module even
  when the file itself has no `def module`/`@dialect prelude;` line, so
  module sources do not get false legacy-parser diagnostics.
- Indexing stays serialized per source cache. The compiler snapshot itself builds its in-memory
  `HIndexerImpl`/SDK index. Repeated requests on unchanged project content
  (diagnostics, symbols, hover, semantic tokens, completion, references,
  rename) reuse a small bounded LRU snapshot cache
  (`HadraSnapshotCache`, SHA-256 key over root id + all source names/texts);
  changing any text invalidates immediately. A persistent/incremental compiler
  index remains a compiler-side evolution point (the LSP call surface does not
  change).

### 4.4 Overridable control structures

Hadra does not treat `if`, `while`, `for`, `switch`, `try`, etc. as fixed
keywords at the semantic level. The standard dialect and user code can add or
override constructs:

- `@construct` functions (for example `retry 3 { ... } else { ... }`) and
  `@quantifier` functions (`sum(i : 1..n) -> ...`) are discovered by the
  compiler's `HConstructRegistry` text scan over project source files; the
  parser uses that registry, and stages 04/05 lower constructs into calls or
  inline expansions.
- Hook-based overrides use ordinary functions such as `ifElse`, `whileDo`,
  `forEach`, `caseOf`, `using`/`tryWith` selected by the compiler type
  resolver.

Consequences for the LSP:

- **Diagnostics:** never reimplement control-flow parsing. `HLSPCompiler`
  seeds `HConstructRegistry` with all project texts (current document
  overriding disk) and runs the real compiler stages. Construct hooks and user
  constructs are therefore parsed/resolved/diagnosed by the compiler itself.
  Invalid or incomplete construct syntax gets compiler parser diagnostics.
- **Symbols:** construct/quantifier declarations are ordinary AST `fun`
  declarations and appear as functions/methods; standard control forms do not
  create phantom symbols.
- **Completion:** symbols come from the compiler snapshot (`HCompletion` plus
  AST declarations indexed by the compiler); user `@construct` /
  `@quantifier` functions and hook functions are included naturally.
- **Definition/references/rename:** compiler AST identifier occurrences are
  mapped to their resolved declaration symbols. Declaration tokens and
  identifier uses of constructs (including a construct head whose name matches
  the function, e.g. `retry 3 { ... }`) share the compiler declaration id, so
  they resolve and rename together. `@construct("alias")` alias strings are
  annotation arguments, not identifier tokens; renaming/aliasing annotation
  strings is deferred. Linking keyword syntax (`if`) directly to a hook
  (`ifElse`) also awaits compiler AST construct-lowering nodes being exposed by
  the compiler API.

### 4.5 Symbols

Symbols are collected by `HLSPCompiler` while walking the compiler AST:
classes/interfaces/enums/structs, functions/methods, constructors, fields,
top-level variables and parameters/locals (with `outline` flag so document
symbols show only declarations belonging to the outline). Ranges come from the
compiler tokens; selection ranges cover the declaration name token. Type/owner
and parent ids follow the AST hierarchy.

### 4.6 Definition and completion

- `definition` asks the compiler snapshot for the resolved symbol at the
  identifier token containing the caret. Definitions come from compiler
  `HNElement` declarations/locations or from compiler AST declaration maps
  (types, methods, constructors, fields, locals, parameters), including
  cross-file targets.
- `completion` uses the compiler snapshot: `HCompletion` proposals for the
  parsed `JCompilationUnit` are merged with compiler AST symbols matching the
  typed prefix, compiler tokenizer keywords, and `HDefaults` standard-library
  functions. No separate hand-written parser decides language syntax.

### 4.7 References and rename

- The compiler snapshot records every identifier occurrence with its resolved
  declaration id (`HLSPCompiler.Occurrence`), including declaration tokens and
  reference tokens across compilation units.
- `references` resolves the symbol at the caret and returns all occurrences of
  the same declaration id (optionally excluding declaration occurrences).
- `rename` validates the new identifier, resolves the same compiler symbol and
  emits `WorkspaceEdit` changes for all occurrence ranges grouped by source
  URI. Comments and string literals are never included because only compiler
  identifier tokens/AST nodes produce occurrences.

### 4.8 Hover and semantic highlighting

Both are also derived from the compiler snapshot:

- `hover` resolves the compiler symbol at the caret and prints its compiler
  declaration/signature detail (owner and type when available).
- `semanticTokens` walks the compiler tokenizer stream and refines identifier
  tokens with the compiler-resolved declaration symbols (class/interface/enum/
  struct/function/method/property/variable/parameter, with a `declaration`
  modifier for declaration occurrences). Keywords, comments, strings, numbers,
  operators and separators come from the compiler token definitions.

### 4.9 Formatting

`format` is implemented from the compiler tokenizer (`HLSPCompiler.formatSource`):
leading indentation is recomputed from compiler brace tokens (ignoring braces
inside strings/comments), trailing spaces/tabs are trimmed, original line
breaks are preserved, and no token text is rewritten. It works for code files
and `module.hl` descriptors; unchanged input returns no edits. A single
whole-document `TextEdit` is returned when indentation changes.

### 4.10 Library symbols and generic local types

`HLSPCompiler` also turns resolved compiler elements outside the project into
read-only external symbols:

- JDK/Nuts `JType`, `JMethod`, `JConstructor` and `JField` elements behind
  identifiers/type tokens become symbols with their compiler signature, owner
  type and return type; external types are keyed by their raw full name so
  import occurrences (`import java.util.List;`) and parameterized usages
  (`List<String>`) resolve to the same external symbol; imports are resolved
  through the compiler language's type lookup and report no local definition,
  refuse rename, participate in type references and get `class`/`interface`
  semantic tokens; package declarations and wildcard imports
  (`import java.util.*`) become external package symbols highlighted as
  `namespace` and hoverable with the package/import detail;
- hover shows the compiler signature/type, semantic tokens highlight library
  methods/types, and in-project references can locate uses of the same
  external symbol;
- external symbols have no source declaration: definition returns no local
  location and rename refuses to edit them; type variables (`T`) are not
  misreported as external classes;
- parameterized local types (for example `Box<String>`) are matched against
  project declarations by their raw type, so definition/references/rename keep
  editing only the local type name;
- class and method type parameters (`T`, `U`, `R`) are collected from the
  compiler's generic variable tokens as local `typeParameter` symbols, so
  definition/references/rename and `typeParameter` semantic tokens work within
  their declaration scope (the compiler AST retains class generic tokens for
  this purpose);
- supertype/interface clauses (`HNExtends`) use the compiler-resolved type
  element, so definition/references/rename on local supertypes and hover on
  external supertypes work; synthetic extends nodes that reuse a declaration
  token are skipped so they cannot shadow the type declaration (for example
  the generated `extends java.lang.Enum` of an enum);
- primitive and Standard Dialect alias types (`Int`, `Bool`, `Void`, ...)
  resolve as compiler type elements too, so they participate in hover and
  semantic type highlighting after v1 rewriting;
- compiler `HNAnnotationCall` names (for example `@construct`, `@quantifier`)
  become read-only external `decorator` symbols with hover/references and
  semantic `decorator` highlighting; occurrences are kept only when the mapped
  original source range really matches the annotation token (dialect-generated
  annotations such as `@enum` do not paint the original `type` keyword), and
  annotation argument expressions are still visited normally;
- parser keywords that the base lexer does not mark as keywords (notably
  `throw`, which the parser recognizes by image) get keyword occurrences from
  the compiler `HNThrow` node, so hover/semantic highlighting still produces
  `keyword` tokens;
- `module.hl` workspace/module build descriptors are excluded from code
  source analysis (code stages cannot validate module coordinates/deps);
  instead the plugin asks the compiler's own `HModuleBlock` parser:
  - `HLSPCompiler.diagnoseModule` reports positioned `HL_MODULE` diagnostics
    (bad coordinates/scopes/sections/duplicate sections/unclosed blocks);
    truncated buffers while typing report an `HL_MODULE` diagnostic at the last
    compiler token instead of throwing, and unexpected runtime parser failures
    are converted to a diagnostic so the LSP request stays healthy;
  - `HLSPCompiler.moduleSymbols` returns the module root (identity artifact +
    `com.example:app#1.0` detail), its top-level sections (`deps`, `modules`,
    `props`, `versions`, `repositories`, `info`, `maven`), and their entries
    (dependencies with scope/optional detail, module references, properties,
    version entries, repositories, info keys, maven fragment) with compiler
    token ranges, so document symbols work at section and entry level;
  - module completion uses `HModuleBlock.completeWords` (its own lexer and
    brace/section stack): top-level section names inside the module block and
    dependency scope words after `for` in `deps`;
  - module hover uses `HLSPCompiler.moduleSymbolAt` to show the innermost
    module root/section/entry detail (identity, dependency coordinate/scope,
    property, version, repository, info, maven) with its selection range;
  - module semantic tokens come from `HLSPCompiler.moduleTokens` (module
    identity/version/repository/maven string ranges, section keywords,
    dependency/module-reference namespaces, property/info keys from the
    compiler's `HModuleBlock` token ranges);
  - module `definition` resolves:
    - a dependency coordinate `group:artifact` to the sibling workspace
      module's `module.hl` identity range (workspace root found from the
      descriptor tree, candidates parsed with `HModuleBlock`);
    - a `modules { "name" }` entry to `<name>/module.hl`'s identity range;
  - module `references` resolves a dependency coordinate, module identity or
    module reference to the workspace module identity and every dependency /
    aggregator reference to that module (optionally excluding the identity
    declaration);
  - other module features can extend that compiler-side view;
- synthetic compiler nodes (generated enum `valueOf`/`values` helpers and their
  parameters) reuse the enum's declaration token; the model skips declarations
  whose token already belongs to another symbol, skips compiler-internal
  annotation markers (`enumconstant`, `enumsynthetic`, `ctorparam`) as
  decorators, and deduplicates identifier occurrences by
  range/declaration, so enum names stay resolvable and rename emits one edit
  per token;
- enum constants marked `@enumconstant` by the compiler AST are exposed as
  `enumMember` symbols/tokens (outline, semantic highlighting, completion)
  instead of plain fields.

## 5. Testing

- `lsp-hadra` unit tests exercise the compiler-backed path and cover:
  - diagnostics for a valid program (none), a parser error with exact range,
    and a semantic error (unresolved symbol) using the silent compiler path;
  - document symbols for classes/interfaces/methods/fields/functions;
  - definition for local, field, method, type and cross-file project symbols;
  - completion for keywords, locals, members and project types;
  - references and rename edits (declaration + uses, and ignoring comments/
    strings);
  - Standard Dialect v1 (`@dialect prelude;`) symbols/definition/references/
    completion and diagnostics with mapped ranges despite compiler rewrites
    that change token lengths (`Bool` -> `boolean`);
  - resolved library symbols (`Integer.parseInt`, `List`, `ArrayList`,
    `String.length`, `Math.max`) for hover, references, semantic tokens and
    safe rename refusal, plus parameterized local-type resolution/rename;
  - imported types (`import java.util.List;`) hover, reference, semantic-token
    and safe-rename behavior;
  - package declarations and wildcard imports resolving as highlighted
    namespaces;
  - workspace `module.hl` descriptors staying separate from sibling code
    sources, producing no false diagnostics when valid, producing located
    `HL_MODULE` diagnostics through `HModuleBlock` when malformed or truncated,
    and exposing module/section/entry document symbols with source ranges;
  - module code files without their own dialect directive inheriting v1 from
    the sibling `module.hl` descriptor (diagnostics, symbols, definition);
  - enum declarations/constants resolving without synthetic helper symbols or
    duplicate rename edits;
  - class/method type-parameter resolution, rename, completion and semantic
    tokens, plus extends-clause type resolution and primitive type-token
    highlighting;
  - annotation names resolving as hoverable highlightable decorators;
  - parser-only keywords such as `throw` highlighted as keywords from the
    compiler AST;
  - snapshot cache invalidation when the same URI text changes (syntax/semantic
    errors and symbols update immediately);
  - formatting normalizes indentation for code and module descriptors and is
    idempotent;
  - an overridable construct example (`@construct fun ...`) showing
    diagnostics parse it, symbols/completion see the function, and definition/
    references/rename work on the declaration and construct head;
  - hover and semantic tokens derived from the compiler symbol/occurrence and
    tokenizer model.
- Standalone server probe/steps verify the server starts through Nuts over
  stdio, answers `initialize`/`shutdown`, and answers requests on a `.hl`
  document with diagnostics.
- Real Hadra examples under `doc/examples` are used as smoke fixtures where
  possible; the compiler remains the source of truth for accepted syntax.

## 6. Known limitations (intentional for this phase)

- Standard Dialect v1 coverage follows the compiler's current `HDialectV1`
  front end; unsupported v1 constructs (see hadra-lang `doc/STATUS.md`) are
  diagnosed by the compiler and will appear automatically as the front end
  grows.
- Full compiler type resolution for generated/template-expanded code is not
  invoked; templates are left to the compiler diagnostics when it can handle
  them.
- Construct alias string literals in `@construct("...")` are not part of
  rename; keyword-to-hook syntax linking awaits exposing compiler construct
  nodes.
- Each distinct project revision builds a fresh in-memory compiler snapshot
  over the project source set (the plugin caches a few recent snapshots by
  full content hash); a persistent/incremental compiler index is the next
  compiler-side optimization (the LSP API does not need to change).
- Top-level functions in one file are not visible in another file in the
  current compiler dialect; class methods/types are. This follows the compiler
  and will improve with it.
