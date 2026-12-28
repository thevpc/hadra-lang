# HL Language Specification

**Status:** Draft (architecture, kernel, extension model, and requirements)
**Language name:** HL (Hadra Lang)
**Document version:** 0.1-draft
**Normative vocabulary:** The key words **MUST**, **MUST NOT**, **SHOULD**, **SHOULD NOT**, and **MAY** are to be interpreted as described in RFC 2119.

> This document specifies *what HL is* and *what must be true of its compiler,
> runtime, grammar, and extension mechanism*. Example syntax in this draft is
> illustrative unless marked **Normative syntax**. Open syntactic choices are
> tracked in §22.

---

## Table of contents

1. Purpose, position, and design DNA
2. Architectural model
3. Core concepts and terminology
4. Compilation model and invariants
5. Source model and single-file projects
6. Lexical structure (kernel)
7. Kernel grammar
8. Preprocessing layer
9. Syntax extensions and constructs
10. Round-trip CST
11. Binding and intermediate representation
12. Static and dynamic type system
13. Open adaptation and conversions
14. Factories, construction, context, and IoC
15. Performance and implementation contracts
16. Java interoperability and target matrix
17. Standard dialect and standard library
18. Modularity, dependencies, and versioning
19. Diagnostics, tooling, and IDE requirements
20. Conformance and test requirements
21. Compile-time safety and reproducibility
22. Open decisions register
23. Current implementation gaps (informative)

---

## 1. Purpose, position, and design DNA

### 1.1 Position

HL is a **quasi-statically typed, Java-ecosystem-compatible, extensible language
platform** targeting the JVM. It is not intended to be merely "another fixed
programming language" with a closed feature list.

HL consists of:

- a **small stable kernel** (lossless syntax, constructs, binding, types,
  contexts, lowering),
- a **programmable preprocessing layer** whose control tools load/create syntax
  extensions and determine the effective target grammar,
- a **standard dialect + standard library** that works out of the box and is
  implemented using the same extension mechanisms it exposes,
- **syntax/construct extension packages** distributed and versioned through
  Nuts,
- a **Java backend** producing Java-compatible classes/artifacts.

HL began as the scripting language of the *Hadrumaths* algebra library, which
explains its early focus on operator overloading, implicit conversion,
extension functions and Unicode operators.

### 1.2 Design DNA

The following principles are normative for prioritization and conflict
resolution in design decisions.

- **D1 — DSL first.** Constructing domain-specific languages is a primary use
  case, not an afterthought.
- **D2 — Syntax is extensible at compile time.** Syntax extensions are loaded
  through the preprocessing layer, via Nuts, and may add or alter target-language
  grammar and constructs.
- **D3 — Constructs are not keywords.** Forms such as `if`, `while`, `for`,
  `switch`, and `try` are constructs defined by syntax/prelude extension
  packages. In the target language they can be overloaded, replaced, or
  undefined by active extensions. Constructs are **not ordinary function
  calls**; they have clause structures, scoping, evaluation, and lowering
  contracts.
- **D4 — Minimal kernel.** The kernel contains only what is required to
  bootstrap, round-trip parse, define extensions, bind constructs, type-check,
  and lower. Modifiers are expressed as annotations or construct metadata.
- **D5 — Open operators.** Operators are declarations, not a closed set, and
  may use Unicode/mathematical symbols. Delimiters and lexical boundaries remain
  closed.
- **D6 — Openness and adaptation.** Values/types may adapt to other types or
  capabilities based on declared openness and caller context. Open adaptation is
  explicit, deterministic, and cost-classified.
- **D7 — Predictable implementation.** Performance-relevant implementation
  choices can be declared and enforced/verified by the compiler rather than
  guessed.
- **D8 — Java ecosystem compatibility.** Java types, libraries, build tools,
  reflection, and bytecode interop are first-class.
- **D9 — Native versioning and dependencies.** Language, project, syntax
  extension, and library dependencies are versioned and resolved via Nuts.
- **D10 — Quasi-static typing.** Code is statically typed by default; explicit
  dynamic/reflective escape hatches are allowed and visible in the type/syntax
  model.
- **D11 — Single-file projects.** One source file can declare project identity,
  dependencies, syntax extensions, models, services, functions, and executable
  code.
- **D12 — Lossless round-trip syntax.** Parsing MUST preserve all tokens, roles,
  delimiters, whitespace, comments, and spans so that concrete syntax can be
  reproduced exactly and tooling can tolerate syntax it does not understand.
- **D13 — One type-declaration keyword.** The only declaration keywords for
  named things are `type`, `fun` and `var` (`val` does not exist: only `var`; `@final`/`@const`/… are annotations, DECISIONS 7.1/7.2). `type` with no kind annotation declares a class. Every other kind is a
  *kind annotation* defined by an extension/prelude: `@enum type`,
  `@interface type`, `@record type`, `@service type`, …. There is no `class`,
  `enum`, `interface`, `record` or `struct` keyword (OD-27).
- **D14 — No primitive spellings.** There are no `int`, `long`, `double`,
  `boolean`, `string`, `object` types; only capitalised types (`Int`, `Long`,
  `Double`, `Bool`, `String`, `Object`, …). Whether a value is a JVM primitive
  or a reference is decided by the compiler from context (§12.6, OD-28).

- **D15 — Header constructs are `def` forms.** Module identity, dependencies,
  syntax, package and implicit imports are `def module`, `def deps`, `def syntax`,
  `def package` and `def import` (kind words after `def`, so they remain legal
  names elsewhere). There is no `package` keyword.
  Activation of a dependency's default environment is opt-in and visible:
  `@auto def deps "…";` (§13.6).

### 1.3 Non-goals

- HL is not required to prescribe one universal semantic model for all DSLs.
- HL is not a replacement for the JVM or Java SE libraries; stdlib wraps and
  extends them where useful.
- HL does not promise wall-clock performance guarantees that the JVM cannot
  enforce; it guarantees compiler-verifiable/lowering contracts and labels
  best-effort hints (see §15).
- HL does not make arbitrary Turing-complete source preprocessing implicit or
  unrecorded (see §21).

### 1.4 Why HL exists

Existing JVM languages either fix their syntax and control semantics or require
leaving the host language to build a DSL with separate parsers/tooling. HL
provides:

> Package-managed syntax and construct extensions + overridable control forms +
> open type adaptation + contextual construction/IoC + Java interop + explicit
> dynamic escapes + enforceable performance contracts — in one JVM platform.

---

## 2. Architectural model

### 2.1 Layers

| Layer | Responsibility | Mutable by user extensions? |
|---|---|---|
| Kernel / bootstrap | Lossless tokenization, base CST, spans, basic grammar/construct representation | No |
| Preprocessing language | Fixed control tools (`if`, `while`, loops, calls, imports, etc.) used by preprocessing scripts | No |
| Preprocessor + extension loader | Resolve Nuts deps, load/create syntax extensions, compute target grammar/construct delta set | Extensions are its input/output |
| Target grammar/parser | Parse source with kernel grammar + active extension grammars; produce lossless CST | Yes, via active grammar |
| Binding/transform | Match constructs, perform declaration-site context binding, lower constructs to intermediate AST/IR | Yes, via construct bindings |
| Resolver/type system | Name resolution, static typing, dynamic boundary, open conversions, factory plans, context requirements | Extension hooks optional and declared |
| Lowering/backend | Lower to Java source/bytecode, apply implementation contracts | Backend plugins are optional |
| Runtime | Standard library, context/IoC scopes, dynamic/reflection helpers | Provider/implementation replacement |

### 2.2 Two parsing layers

HL has two logically distinct language layers:

1. **Preprocessor language layer**
   - A fixed bootstrap dialect with built-in control tools.
   - Its constructs exist so preprocessing logic can inspect source, resolve
     dependencies, load/create syntax extensions, and produce the effective
     grammar configuration.
   - These control tools are sealed at this layer.

2. **Target language layer**
   - The language actually parsed after preprocessing selects active extension
     packs and grammar deltas.
   - Standard constructs (`if/elseif/else`, `while`, `switch`, etc.) are default
     prelude definitions here and MAY be redefined/undefined by active
     extensions.
   - Parsing, binding, typing, and lowering operate on this layer.

The same spelling (e.g. `if`) in both layers MAY bind differently; they are
distinct phases.

### 2.3 Jeep / HL separation

**Jeep** is an independent parser/type/evaluation kernel used by HL and other
projects. HL MUST depend on the latest compatible Jeep version rather than an
unrelated stale artifact. Jeep conceptually owns:

- token/tokenizer extension APIs,
- grammar/construct registration,
- lossless CST and round-trip unparse,
- spans/trivia,
- parser diagnostics/recovery.

**HL** owns:

- project/single-file model and Nuts dependency resolution,
- preprocessing language and extension loading/activation,
- construct binding into HL intermediate AST,
- type system, conversions, dynamic boundaries, factory/context model,
- lowering/implementation contracts and Java backend,
- standard dialect, prelude, and runtime library,
- tooling integration.

Requirements on Jeep to fulfill this split are tracked in §10 and §23.

---

## 3. Core concepts and terminology

- **Compilation unit:** one source file plus its preprocessing/extension state.
- **Kernel:** fixed minimum syntax/semantics required to parse, round-trip,
  define extensions, bind, type-check, and lower.
- **Trivia:** whitespace, comments, and other non-semantic source text.
- **CST (Concrete Syntax Tree):** lossless syntax tree preserving tokens, roles,
  delimiters, trivia, spans, and opaque/unknown constructs.
- **Construct:** a syntax form with a name, clause structure (possibly n-ary),
  precedence/shape, scoping/evaluation contract, and binding/lowering rule.
  Constructs are not necessarily functions.
- **Syntax extension pack:** a versioned unit that contributes token patterns,
  operators, constructs, precedence rules, bindings, and optional semantic hooks.
- **Prelude / standard dialect:** the default set of target-language constructs,
  operators, annotations, and core definitions active unless replaced/disabled.
- **Grammar delta set:** the result of preprocessing: active extensions plus
  additions, overloads, replacements, and undefinitions of grammar/constructs.
- **Binding:** the phase that matches CST constructs to definitions, establishes
  scopes/names, injects declaration-site context, and emits intermediate AST.
- **Intermediate AST / IR:** semantic, non-lossless representation produced from
  bound constructs and consumed by resolution/type-checking/lowering.
- **Declaration-site context:** compile-time metadata supplied by the
  declaration site (name, enclosing type/module, annotations, span, etc.).
- **Factory:** the construction recipe/contract defined at a declaration site
  (product type/domain, explicit arg expressions, declaration-site implicits,
  static bindings, context requirements, lifecycle/performance class).
- **Runtime construction context:** the active execution context at factory
  invocation (request/test/thread-local scope, static bindings, providers,
  configuration) that determines effective execution.
- **Contextual parameter:** a constructor/construct parameter declared as
  supplied by declaration-site or runtime context rather than written at the
  call site.
- **Provider:** a typed source of a value/implementation used by contextual
  resolution (static, scoped, thread-local, dynamic).
- **Quasi-static typing:** static verification by default with explicit,
  visible dynamic/reflective boundaries.
- **Openness:** declared permission for a type/value to participate in
  conversions/adaptations/overrides.
- **Implementation contract:** a declared compiler-enforced or best-effort
  performance/lowering property.

---

## 4. Compilation model and invariants

### 4.1 Pipeline

A conforming compiler performs conceptually these stages:

```text
source
  -> [0] Bootstrap/lossless scan (kernel tokens/CST, trivia/spans)
  -> [1] Preprocessing (fixed control tools; Nuts deps; extension loading/creation;
         grammar delta set computation)
  -> [2] Target parse (kernel + active grammar; lossless CST; unknown nodes retained)
  -> [3] Construct binding (declaration-site context; scopes; lowering to AST/IR)
  -> [4] Resolution and typing (names, static/dynamic types, conversions,
         factory/context requirements)
  -> [5] Implementation-contract verification and lowering
  -> [6] Java source/bytecode emission and packaging
```

Implementations MAY combine/fuse stages but MUST preserve observable semantics
and diagnostics defined here.

### 4.2 Required invariants

- **INV-1 Lossless round-trip:** For any source text `S` parsed by a target
  grammar `G`, `unparse(parse(G, S)) == S` byte-for-byte, including trivia.
- **INV-2 Syntax/semantics separation:** The CST MUST NOT require name/type
  resolution to be constructed; semantic information is attached via separate
  binding/symbol maps keyed to CST node identity/spans.
- **INV-3 Determinism:** Given identical source, dependency set/versions,
  extension packs, and environment inputs, compilation results MUST be
  deterministic.
- **INV-4 Unknown preservation:** Constructs not recognized by a given pass MUST
  be preservable in the CST as opaque/generic nodes; unparse MUST still work.
  Executable unrecognized constructs MUST fail compilation with a diagnostic
  unless a binding exists.
- **INV-5 Source mapping:** All diagnostics, generated-code mappings, and
  tooling queries MUST be traceable to original source spans.
- **INV-6 Static-by-default:** Every expression is statically typed unless it is
  explicitly inside a declared dynamic boundary.

---

## 5. Source model and single-file projects

### 5.1 Files and encoding

- Source files use UTF-8 by default.
- Conventional source extension: `.hl`.
- Source may be read from filesystem, memory, URLs, or Nuts resources (as in
  existing `hadra-build-tool` sources).

### 5.2 Single-file project capability

A single compilation unit MUST be able to contain, in any practical order:

1. module identity (`def module`, optional) and package (`def package`),
2. dependency declarations (`def deps`) and syntax extensions (`def syntax`),
3. imports (`import`, and `def import` for what a package or module brings along),
4. type/model declarations,
5. service declarations/providers,
6. functions and construct/extension declarations,
7. entry point (`main`) or top-level executable statements.

### 5.3 Bootstrap header

Because syntax extensions may change the rest of the file, a **kernel header
grammar** MUST be recognized before extensions are loaded. It covers at minimum:

- module identity and dependencies: `def module`, `def deps` (any number, in any
  file of a module, merged; `@auto def deps` also activates the dependency's
  default environment, §13.6),
- syntax activation: `def syntax`,
- file directives (`@dialect`, `@locale`, `@nullsafety`),
- package and imports/exports needed for preprocessing/extension resolution
  (`def package`, `import`, `def import`).

Order: `def module`, `def deps`, `def syntax`/directives, `def package`,
imports/exports, then the body. Dependencies are resolved first, then `@auto`
entries and `def syntax` are loaded, then the rest of the file is parsed.

The preprocessor MAY tokenize/preserve the whole source losslessly before
extensions are active; full target parse occurs after selection of the grammar
delta set.

### 5.4 Ordering semantics

- Declaration order inside a module is generally not significant for name
  resolution unless a construct defines initialization ordering.
- Extension activation/preprocessing has explicit staged ordering (see §8).
- Top-level executable statements (script mode) and module fields MUST have
  deterministic initialization semantics. If both an explicit `main` and
  top-level executable statements are present, the language MUST define whether
  they are allowed or how they compose (see §22).

### 5.5 Illusrative single-file shape

> Provisional syntax; see open decisions.

```hl
def module "my.org:demo#1.0" { }               // identity only; optional (scripts have none)
def deps "net.thevpc.nuts:nuts#1.2.0";         // single dependency, no braces
def deps "my.org:graph-dsl#0.3";
def syntax graph.syntax;                       // syntax pack, resolved against the deps
def package my.demo;                           // Java package (optional)

import graph.dsl.*;

@model type User(String name, Int age);

@service type UserService {
    fun this(@context UserRepository repo) { ... }
}

fun void main(String[] args) {
    println("hello");
}
```

A script whose dependency publishes a default environment needs one line:

```hl
@auto def deps "com.example:my-math-lib#1.0";

println(sin(2π));
```

### 5.6 Services

"Service" is a first-class construct/annotation category for declaring
components/providers/interfaces participating in contextual construction (§14)
and project packaging. The exact syntax and lifecycle semantics are open
(§22).

---

## 6. Lexical structure (kernel)

### 6.1 Character rules

- Source is a sequence of Unicode code points.
- Line terminators: LF, CRLF, CR recognized for line counting; preserved in
  CST trivia.
- Identifiers use Unicode identifier-start/identifier-part rules with
  implementation-defined allowance for `_`/`$` if compatible with Java output.

### 6.2 Comments and trivia

- Line comments and block comments supported.
- Comments and whitespace are trivia: they carry no runtime semantics but MUST
  be preserved exactly for round-trip.
- Trivia may be attached to tokens as leading/trailing trivia or held in a
  side table; the observable round-trip is normative.

### 6.3 Literals (kernel baseline)

- Integer literals: decimal, hexadecimal, binary, underscores, type suffixes.
- Floating literals: decimal/exponent forms, suffixes.
- Character literals and string literals with escapes.
- Boolean and null literals.
- String interpolation and domain-specific literal prefixes MAY be provided by
  prelude/extension packs; if kernel includes them, they MUST preserve raw form
  for round-trip.

### 6.4 Operators and delimiters

- The kernel reserves **delimiters/separators** required for unambiguous base
  grammar (grouping, blocks, list/array delimiters, statement/declaration
  separators, annotation marker, import/package syntax, etc.).
- Operator symbols beyond the kernel baseline are declared by extensions with:
  - symbol sequence,
  - token class,
  - precedence/associativity,
  - fixity (prefix/infix/postfix/around/mixfix as supported),
  - lowering/binding.
- Operator tokenization MUST be deterministic (longest-match within active
  declared operator set, with documented escaping/quoting for ambiguous
  symbols).
- Operators MAY use Unicode symbols; conflicts with closed delimiters are
  diagnosed.
- Open decisions: exact reserved delimiter set, operator maximum length,
  whether whitespace sensitivity is allowed in DSL packs (§22).

### 6.5 Grammar extensibility contract

- Jeep MUST support dynamic registration of token patterns/token types,
  operators, and construct grammar rules per active grammar set.
- Changes to tokenization require target re-tokenization of preserved source;
  original byte spans/trivia MUST remain mappable.

---

## 7. Kernel grammar

> The exact EBNF is provisional. The kernel MUST be expressible in a small
> grammar and MUST be lossless when parsed.

### 7.1 Kernel constructs

At minimum the kernel represents/generically parses:

1. compilation-unit header constructs (`def module`, `def deps`, `def syntax`, `def package`, `import`, `def import`) and directives,
2. annotations/decorators (`@name` with optional arguments),
3. declarations: named declarations with type/name/parameters/body/initializer,
4. constructor-call declarations (`Type name(args)` — e.g. `param p();`),
5. blocks and grouping,
6. generic construct/application forms when extension grammar is active,
7. identifier/name slots with syntactic role (declaration-name vs reference),
8. literals and qualified names.

### 7.2 Generic declaration form

A declaration site MUST preserve roles such as:

```text
Declaration
  annotations
  type-or-construct-token
  declaration-name: Identifier
  parameters/initializer/body
```

Example:

```hl
param p();
```

MUST preserve:

- `param` as type/construct token,
- `p` in declaration-name role,
- `()` as explicit constructor argument list,
- exact source text for unparse.

### 7.3 Constructs as grammar forms

Extensions register grammar/binding definitions for constructs. Construct syntax
generally consists of:

```text
construct-name / head token
clauses: sequence of (clause-keyword? delimiters? sub-expressions/blocks?)
precedence/shape/associativity metadata
```

N-ary examples (provisional syntax):

```hl
if cond { ... } elseif cond2 { ... } else { ... }
switch x { case 1, 2 -> ...; case is String s -> ...; default -> ... }
try { ... } catch (IOException e) { ... } finally { ... }
```

Construct clauses are not positional function arguments; each clause has a role
and scoping/evaluation contract.

### 7.4 Semicolons / separators

Semicolon optionality is a target-grammar design choice. The kernel/round-trip
layer MUST retain separators when present and MUST not lose statement boundaries
that affect semantics. The standard dialect SHOULD allow optional statement
terminators only where the grammar is unambiguous (see §22).

---

## 8. Preprocessing layer

### 8.1 Bootstrap control tools

The preprocessor executes in a fixed bootstrap language/environment whose
control tools include enough to express preprocessing logic, e.g.:

- conditionals,
- loops,
- bindings/assignments,
- function/method calls and declarations,
- collection/string/IO helpers,
- access to Nuts dependency resolution,
- access to parser/CST/grammar extension APIs.

These control tools are **sealed**: preprocessing code cannot redefine them.
They are distinct from target-language constructs.

### 8.2 Responsibilities

Preprocessing MUST be able to:

1. inspect source header/directives and lossless token/CST structure,
2. resolve dependencies and syntax-extension packages via Nuts,
3. load prebuilt extension definitions and/or create/generate extension
   definitions programmatically,
4. compute active extension set and grammar delta set for the target parse,
5. perform deterministic syntax/rewrite transformations if permitted,
6. produce provenance/reproducibility metadata for generated/selected
   extensions.

### 8.3 Grammar delta algebra

Preprocessing outputs a target grammar configuration supporting at least:

- **Add:** introduce new tokens/operators/constructs/annotations.
- **Overload/extend:** add construct alternatives/domains keyed by syntax
  pattern or static type patterns.
- **Replace/override:** bind an existing construct name/identity to a new
  definition under specified scope/precedence.
- **Undefine/disable:** remove a prelude/extension construct for the affected
  scope (e.g. choosing a dialect without standard `while`).
- **Scoped activation:** file, module, project, or block/context scope where
  supported.

Conflict resolution MUST be deterministic. Ambiguous or contradictory deltas
MUST produce diagnostics before/without silently picking an arbitrary result.

### 8.4 Extension loading order

- Extension dependencies form a DAG; loading follows dependency topological
  order.
- An extension that uses syntax defined by another extension declares that
  dependency/order.
- Standard prelude is the default baseline delta unless disabled/replaced.
- Preprocessor-produced extensions MUST record generator inputs/provenance for
  caching/reproducibility.

### 8.5 Trust and side effects

Preprocessing may execute code and fetch dependencies. The compiler MUST:

- report/record network/dependency resolutions,
- support offline/cached/reproducible modes,
- avoid allowing preprocessing to alter sealed bootstrap control tools,
- provide deterministic failure behavior.

---

## 9. Syntax extensions and constructs

### 9.1 Extension pack contents

A syntax extension pack SHOULD/MUST declare:

1. **Identity/version:** Nuts artifact coordinates and version.
2. **Compatibility:** required HL language/kernel version range, Jeep grammar API
   version range, and dependencies on other extensions.
3. **Tokenizer additions:** literal patterns, keywords/contextual words, operator
   tokens/symbol sets.
4. **Operators:** precedence, associativity, fixity, binding.
5. **Construct definitions:**
   - identity/name (qualified; not merely display token),
   - clause grammar/shape (arity, repetition, optional clauses, delimiters),
   - precedence/context restrictions,
   - scoping rules (which identifiers/symbols are introduced where),
   - evaluation contract (lazy/eager/once, short-circuit, branch behavior),
   - binding/lowering function(s) to intermediate AST/IR,
   - optional semantic/typing hooks (type constraints, inference rules),
   - optional performance/implementation contract,
   - diagnostics metadata.
6. **Annotations/modifiers:** definitions usable on declarations/constructs.
7. **Tooling metadata:** completion/formatting/highlighting hints (optional;
   CST/grammar should suffice for baseline).
8. **Versioned CST/extension node schema** if extension-specific payload is
   stored.

### 9.2 Construct definition requirements

- Constructs MUST have stable identity independent of display spelling so
  replacement/overload/diagnostics can distinguish them.
- Clause structure MUST support n-ary clauses/repetition (e.g. `elseif*`,
  `case+`, `catch*`, `finally?`).
- A construct's binding MUST specify how it lowers to intermediate AST/IR.
- If a construct depends on static types for overload selection, it MUST declare
  whether selection occurs at syntax-binding time or during typed resolution.
- Patterns for construct overload MUST be deterministic and report ambiguity.
- Constructs may be macro-like/desugaring forms; their expansion MUST preserve
  origin spans for diagnostics and source mapping.

### 9.3 Standard prelude constructs

- Default target grammar includes standard definitions for common control
  constructs and operators shipped by stdlib/prelude.
- Active extensions MAY overload, replace, or undefine them according to §8.3–
  §9.2.
- The preprocessor's own control tools remain sealed regardless (§8.1).

### 9.4 Declaration-name and site context in constructs

Constructs/constructors MAY declare contextual/implicit parameters receiving
declaration-site context (e.g. declaration name, owner, annotations, spans,
caller info). Requirements:

- Declaration-site context values MUST be typed (not arbitrary untyped strings)
  where static safety is claimed.
- Implicit injection MUST be declared in the construct/constructor contract and
  use deterministic ordering/resolution.
- Unprovided required context MUST be a diagnostic.
- The CST MUST retain original declaration-name tokens; injection appears only
  in bound AST/IR.

### 9.5 Example: `param p();`

Given a type/construct `param` whose constructor declares an implicit
declaration-name parameter:

```hl
param p();
```

- parses losslessly as declaration of name `p` with constructor call to `param`
  with empty explicit args,
- binds `param` to its definition,
- supplies declaration-site context `p` to the constructor's implicit
  parameter (injected in IR),
- lowers to a factory/construction plan invoking the effective constructor.

Unparse of the untouched CST yields exactly `param p();`.

### 9.6 Control constructs are definable, not built in

The point of §9 is to give authors the **means** to define constructs (`if`, `for`, `while`, `switch`,
quantifiers, a retry block, a query form, …). The standard ones are prelude *instances* of that means, not special
cases (backlog and status tags: `TODO.md`). Requirements `[DECIDED]`:

1. `if`, `for`, `while` and `switch` are overridable; a definition is selected **statically** by the type of the construct's
   subject (condition, iterable, selector, resource) at typed resolution (§9.2), and ambiguity is an error.
2. Conditions and branches are **lazy**, and the definition declares that in its signature (which parameter is evaluated
   when, how many times).
3. `break`, `continue` and `return` keep their normal meaning inside the bodies handed to an overriding construct; mutable
   captured locals keep working in the generated Java. (A body therefore cannot be lowered to a plain Java lambda in general.)
4. Overrides are **explicitly imported** and **lexically scoped** (file, module or block, §8.3); an unimported override never
   changes a program.
5. A definition may also declare clauses (`elseif*`, `case+`, `catch*`, `finally?`, a `yield` emitter) so that a *new*
   construct has the same standing as a standard one.

Lowering strategies a definition can declare (the compiler enforces the limits of the one chosen):

| Strategy | The definition is | Bodies become | `break`/`continue`/`return`, mutable captures |
|---|---|---|---|
| **inline** `[PROPOSED]` (target default; **statement form implemented for `if`**) | an HL function marked `@inline` with lazy parameters, **expanded at each use** | the code itself, generated in the caller's scope | work, because nothing is a lambda |
| **call** (implemented for `if`) | an ordinary function taking `Supplier`/`Runnable` thunks | Java lambdas | **not available**: no non-local exit, captured locals must be effectively final (reported as an error) |
| **IR template** `[PROPOSED]` | a binding function producing kernel IR (§11.4) | IR | work; needs the primitive set (OD-02) |

Naming: Java has no method called `if`, so a definition is written under an alias (`if` ⇄ `ifElse`, `for` ⇄ `forEach`/`map`,
`while` ⇄ `whileDo`), the same way `+` ⇄ `plus`.

### 9.7 `for` as an expression, `yield`, quantifiers (backlog; the map form and block `yield` are implemented in the legacy spelling `for(x : xs) -> …`, see STATUS.md)

Details are in `TODO.md`; the points this spec depends on:

- `yield` is retained `[DECIDED]`. `x = for i : src body` is a **map** when its value is used and a **forEach** when discarded (an
  explicit `void` result means forEach). `yield x` emits one element, `yield *xs` splices a collection, and `yield` cannot cross a lambda.
  A custom `for` opts in to `yield` through an emitter parameter; `for i:a for j:b e` nests, `for i:a, j:b e` is flat.
- Quantifiers `[DECIDED: one syntax]`: `op([type] v : domain [if cond] [, …]) -> expr` with options after `;`
  (`∫(x : 0.0..∞; tol = 1e-9) -> exp(-x)`). They are **library-defined**, not keywords: each declares the domain types it accepts and
  receives domain, condition and body, optionally as an **expression tree** (for symbolic work). ASCII aliases `sum prod integral forall exists`.
- Ranges: a range is a value holding its bounds, never pre-expanded; `by` is an overloadable operator giving a stepped range
  (`n..1 by -1`); the default step is 1, so `n..1` is empty when `n > 1`; a zero step is an error; `Double` ranges need `by` and are
  computed as `from + k*step`; integration accepts an interval, so `by` there is a type error.
- Candidate constructs not yet selected (overridable `try`, `using`, `await`, extractors, receivers, tagged strings, literal suffixes, `|>`,
  `by` delegation, query syntax, `unless`/`guard`/`defer`) must not be implemented without confirmation.

### 9.8 Conflicts with the current grammar, to settle before implementing 9.7

1. **`for` is a statement** in `HL-GRAMMAR.md` §8 (`ForStmt`); `ForExpr` and `yield` are new productions, and the unparenthesised head
   `for i : src body` needs the same split rule as conditions (§5.5), with `:` also meaning slice/label/`case`.
2. **`yield`** is reserved but has Java's meaning inside a switch-expression block; the nearest-target rule must name which wins.
3. **`by` versus `step`/`count`**: DECISIONS §7 already decided `step`/`count` (and `:/`) for ranges; the TODO decides `by`. One spelling
   (or `by` as an alias) must be chosen; `by` also appears as a candidate for delegation.
4. **Quantifier shape `op(v : d if c) -> e`** looks like a call followed by an arrow (a declaration or a lambda): it must be recognised by
   the `binder : domain` shape inside the parentheses; library names such as `max` coincide with functions; `if` inside a binder meets the
   lenient `if` rule (§5.5); `;` inside parentheses meets C-style `for(;;)`; `∑ ∏ ∫ ∀ ∃ π ∞` are tokens an extension must register (§6).
5. **Reversed slices** `s[3..1]`: keep a slicing-only rule, or align with the empty-range rule above (open in the TODO).
6. **Overridden bodies and Java lowering**: requirement 3 of §9.6 excludes the lambda strategy for the standard constructs; see OD-22.

---

## 10. Round-trip CST

### 10.1 Normative guarantees

- **CST-1:** `unparse(parse(G, S)) == S` for every valid input `S` under grammar
  `G`, including whitespace/comments and malformed/unknown regions tolerated
  for tooling.
- **CST-2:** Every token/node has source span (start/end offsets, line/column),
  and node identity usable by semantic maps.
- **CST-3:** Trivia is retained (attached or side-tabled) and restored exactly.
- **CST-4:** Opaque/unknown syntax can be wrapped as generic/opaque nodes without
  loss for unparse.
- **CST-5:** Tree edits/unparse support format-preserving structural edits
  without requiring reprinting unchanged subtrees.
- **CST-6:** Unparse after grammar changes for opaque unknown regions still
  preserves original bytes.

### 10.2 Node roles

The CST/parser MUST distinguish at least syntactic roles relevant to binding:

- declaration name,
- type name,
- reference identifier,
- construct/clause keyword or operator token,
- delimiters/separators,
- literals,
- opaque/unknown tokens.

Role annotations may be provided by grammar productions/construct schemas.

### 10.3 Forward compatibility

- Newer syntax constructs unknown to an older tool/pass MUST remain
  representable as opaque/generic nodes for parse/unparse/editing.
- Compilation semantics for executable unknown constructs MUST fail unless a
  binding exists; "ignore" means preserve structurally, not silently discard
  behavior.
- Extension node payloads MUST carry schema/versioning or fallback to opaque
  token ranges.

---

## 11. Binding and intermediate representation

### 11.1 Binding responsibilities

Binding MUST:

1. match target CST constructs/declarations to active definitions,
2. resolve syntax-level names/scopes required for construct binding,
3. inject declaration-site context into construct bindings,
4. lower constructs to intermediate AST/IR with origin spans,
5. produce symbol tables keyed to CST node identities/spans,
6. diagnose unresolved/ambiguous constructs and malformed clauses.

### 11.2 Hygiene and generated nodes

- Nodes generated by construct expansion MUST carry origin/expansion metadata
  distinct from source nodes.
- Symbol introduction/capture rules MUST be deterministic; generated names
  cannot accidentally capture user source names (hygiene contract).
- Diagnostics MUST be able to point to original source constructs and, where
  useful, expansion sites.

### 11.3 Intermediate AST/IR

The intermediate representation MUST be:

- semantic/typed enough for resolution,
- independent of surface syntax spelling,
- capable of representing:
  - declarations and symbols,
  - expressions/calls/operators,
  - constructs lowered to kernel forms,
  - factory/construction plans and contextual requirements,
  - dynamic boundary operations,
  - conversions/adaptations with cost classes,
  - implementation contracts/annotations,
  - source origin metadata.

### 11.4 Kernel semantic primitives

Even when surface `if`/`while`/`switch` are extension-defined, the IR/kernel
MUST provide a small fixed set of semantic primitives to which constructs lower
(e.g. calls, branches/blocks, recursion/loops, bindings, exceptions/non-local
exits, object/method access). The exact primitive set is open (§22).

---

## 12. Static and dynamic type system

### 12.1 Quasi-static rule

- Every expression MUST have a statically known type or an explicitly declared
  dynamic type.
- Static code MUST be type-checked statically.
- Entering a dynamic/reflective boundary MUST be explicit in syntax/type/API.
- Dynamic values MUST NOT silently erase static typing of surrounding code;
  converting dynamic results to static types is explicit (checked cast/try-cast
  or equivalent).

### 12.2 Type categories

- Value types aligned with Java/JVM capabilities (`Int`, `Double`, … §12.6; there are no lowercase primitive spellings).
- Reference/class/interface types.
- Arrays and generic/parameterized types.
- Type variables/generic constraints (Java-compatible subset and extension
  rules to be specified).
- Annotations/decorators as metadata/construct inputs.
- Nullability model is open (§22); regardless, null safety operators and
  nullable reference semantics must be specified.

### 12.3 Dynamic boundary

- Syntax/API (e.g. unchecked member/method access, reflection handles,
  dynamic type) MUST be available to perform Python-like introspection and
  dynamic calls without prior static verification.
- Dynamic operations MUST have documented runtime semantics/failure modes and
  cost class (reflection/dynamic dispatch/allocation).
- Dynamic calls are allowed inside otherwise static code via explicit syntax;
  results re-enter static typing only via explicit conversion or dynamic type.

### 12.4 Inference

- Local type inference (`var`, with `@final`/`@const` annotations) MUST be deterministic and not cross
  unsafe dynamic boundaries silently.
- Inference rules for constructs/operators/factories MUST be declared by their
  extension/hooks; ambiguity MUST diagnose.

### 12.5 Exceptions

- Checked/unchecked Java exception compatibility must be defined for HL
  functions/constructs, expression forms (e.g. try expressions), and generated
  Java.
- Effect/exception inference for extension constructs must be declarable.

### 12.6 Value types, nullability and representation `[DECIDED: D14, OD-28]`

HL has a single spelling per numeric/boolean/character type: `Int`, `Long`,
`Short`, `Byte`, `Double`, `Float`, `Char`, `Bool`. There are no lowercase
primitive names and no explicit boxed/unboxed pair.

1. **Nullability suffixes.** `Int` (unsuffixed), `Int?` and `Int!` are the three
   forms, likewise for `Double`, `String`, …:
   - `T?` — nullable; always a **reference** representation.
   - `T!` — explicitly non-null.
   - `T` — HL-declared types are non-null; Java types are platform types; strictness per `@nullsafety` (HL-DIALECT-V1-DECISIONS 7.4, decided).
2. **Representation is inferred, not declared.** For a non-nullable value type
   in a position where a JVM primitive is possible (local, parameter, field,
   return, array element), the compiler uses the primitive (`Int` → `int`).
   Where it is not possible, it uses the reference (`Int` → `java.lang.Integer`).
   `T?` is always a reference. The choice MUST be deterministic and MUST NOT be
   observable except through performance, Java interop signatures (D8) and
   reflection.
3. **Type arguments are always references.** In a parameterized type every
   argument is a reference type, regardless of suffix. Therefore `List<Int>`,
   `Map<Int,String>` and `Tuple<Int,Int>` are written without suffixes, and
   `List<Int!>` and `List<Int?>` are **errors** (the suffix carries no meaning
   there). This is a temporary restriction pending a JVM distinction between
   value and reference type arguments (Valhalla); it MAY be relaxed later
   without breaking valid programs. This concerns Java-style generics, whose type arguments are erased references.
   **`@template` instances are exempt `[DECIDED]`:** a concrete class is generated
   per instance (HL-DIALECT-V1-DECISIONS §8), so `Vec<Int!, 3>` is legal and
   stores `int` fields/arrays. Inside a template instance a plain `Int` argument
   follows the same representation rule as everywhere (primitive when non-null
   and eligible, `Int?` boxed), so `Vec<Int, 3>` and `Vec<Int!, 3>` generate the
   same primitive class (`Int!` is the explicit spelling).
4. **Arrays** of a value type (`Int[]`) use the primitive array where the element
   type is non-null, per rule 2; `Int?[]` is an array of references.
5. **Java interop.** Java `int` maps to `Int`, `Integer` to `Int?`; overload
   resolution and generated signatures MUST preserve Java's primitive/boxed
   distinction.

### 12.7 Type declarations and kinds `[DECIDED: D13, OD-27; §12.7.4 PROPOSED, OD-29]`

1. **One keyword.** A named type is declared with `type`. With no kind
   annotation it is a class:
   ```hl
   type User(String name, Int age);              // class, primary constructor
   type Clock(Int hours, Int minutes) { ... }
   ```
2. **Kinds are annotations**, defined by the prelude or extensions (D3/D4), so
   new kinds need no grammar change:
   ```hl
   @enum type Color { RED, GREEN, BLUE }
   @interface type Shape { fun Double area(); }
   @record type Point(Int x, Int y);
   @service type UserService { fun this(@context UserRepository repo) { ... } }
   ```
   A kind MAY change which body grammar applies (enum constants); this is part
   of the construct definition protocol (OD-22).
3. **Aliases and unions** use `=`: `type Id = Int | String;`. `is` is not a
   declaration token; it remains a contextual word in type tests/patterns
   (`x is T`, `case is T v:`). `type A(...)` (constructor parameters) and
   `type A = …` (alias) are distinguished by the token after the name. An alias
   of a `@template` instance (`type CustomerRepo = Repo<Customer>;`) **names the
   generated class** (a stable Java name); one instance has one generated class, so
   a second alias of it in the same module is only another name (diagnostic if it
   would imply a different Java name). Any other alias (unions, plain types) is
   compile-time only and produces no Java artifact. An alias of a template
   instance is therefore Java-visible; `@private type X = …` keeps it internal.
   There is no `@export` annotation for this.
4. **Multi-artifact kinds `[PROPOSED]`.** A kind may lower one declaration to
   more than one artifact. The motivating case is a service: members without a
   body form the contract (an interface), members with a body form the default
   implementation used when no other implementation is bound through the
   context/factory model (§9). Selection of overrides and splitting the two
   halves across files are open (OD-29).

### 12.8 Construction, factories and conversions `[DECIDED: OD-32]`

1. **Constructors.** A type has a primary constructor (its header parameters)
   and any number of additional `fun this(…) -> this(…)` constructors. Inside a
   constructor, `this(args)` delegates to another constructor.
2. **Factories.** `@factory fun Apple of(Int size) -> …` declares an explicit
   factory: a function with no receiver whose result is `Apple`. It is used
   through the ordinary construction syntax, `Apple a(2);` (or `Apple(2)`), not
   through a special call form.
3. **Resolution `[DECIDED]`.** For `T name(args)` / `T(args)` the candidates are
   the constructors of `T` plus the factories of `T` **that are imported (in
   scope)**. An applicable factory **wins over** a constructor. Without the
   import only constructors are candidates. The name `of` identifies the factory
   for declaration, import and diagnostics. *Self-reference:* inside a factory's
   own body that factory is not a candidate, so `Apple(size)` there reaches a
   constructor (or another factory) and cannot recurse. `Apple.of(2)` is also a valid
   explicit call. Import forms are in §13.6.
   Implicit conversion is separate (rule 3b).
3b. **Implicit factories.** `@implicit fun Apple of(Int size) -> …` is a factory
   that is also a declared conversion `Int → Apple` (§13): the compiler applies
   it when an `Int` is supplied where an `Apple` is expected (an argument, an
   assignment). `@implicit` implies `@factory`. It carries a cost class (§13)
   and is subject to the usual ambiguity diagnostic.
4. **`@implicit fun this(…)`** is the same idea for a constructor, and is
   possible only inside the class itself. Factories (implicit or not) can be
   declared anywhere and take effect where imported, like other conversions.
5. **`new`** exists only for the anonymous subclass `new T(args) { members }`
   (soft word, recognised at expression start before a type and `(`).
7. **Interface types `[DECIDED by the examples]`.** Constructing an interface type
   builds its default implementation: `var Map<K, V> m();` is a `HashMap`,
   `List` an `ArrayList`, `Set` a `HashSet`, `Collection`/`Iterable` an `ArrayList`,
   `Queue`/`Deque` an `ArrayDeque`, `SortedMap`/`NavigableMap` a `TreeMap`,
   `SortedSet`/`NavigableSet` a `TreeSet`, `ConcurrentMap` a `ConcurrentHashMap`.
   Arguments go to that class's constructor (`var List<Int> xs(100);`). A user
   interface names its default implementation with the multi-artifact kinds
   (§12.7 rule 4, OD-29).
6. **Terminology.** "Factory" here means a factory *method*. The declaration-site
   factory of §9 (`param p();`) is a different mechanism and keeps the name
   "factory plan".

### 12.9 Properties `[PROPOSED: OD-30]`

1. **A plain `var` member is a property.** `var Double real;` has automatic
   accessors, a private backing field of the same name, and is accessed as
   `c.real`. Callers do not change if it later gets custom accessors. The
   public API of a type is therefore accessors, never raw fields (resolves the
   exposure concern of OD-31).
2. **Accessors** are members of the property, bodies use `->` (expression) or
   `{…}`; the setter argument is the implicit `value`; an omitted accessor is the
   automatic one:
   ```hl
   var Double abs get -> sqrt(real*real + imag*imag);      // computed, read-only, no backing field
   var Double x { get -> .!x;  set -> .!x = value; }   // custom, explicit backing access
   var Double r = 0 { set { check(value >= 0); .!r = value; } }
   ```
   `set` without `get` is an error. A property may have **several setters**,
   which are methods: `set { … }` is the canonical one (parameter of the
   property's type, the bean-compatible one) and typed setters are extra
   overloads, `set(Int v) { … }`, `set(String s) { … }`. An assignment `p = v`
   is a call `p.set(v)` resolved with the phases of §13.7, so a setter that
   accepts `v` in an earlier phase beats a declared conversion to the canonical
   type (setters have more context than converters).
3. **Raw field access:** `item.!name` reads or writes the backing field and
   bypasses the accessors, the same way `item.?name` bypasses static checking
   (§12.3). Inside the type, `.!name` with nothing before the dot means
   `this.!name` (usable in accessors and in any other member); this is the only
   form, there is no `field` keyword. A leading `.!` cannot be confused with the
   boolean prefix `!`, and a bare `!name` is always the negation of `name`. The
   JVM field has the same name as the property (`x`; accessors are `getX`/`setX`,
   a different namespace). Inside an accessor a bare `name` is the property itself
   (a recursive call), never the field.
4. **Narrowing** uses annotations (DECISIONS 7.2): `@readonly var`, `@private var`
   (private accessors), `@final var`.
5. **Hot-path/interop:** `@field var Double x;` declares a plain JVM field with no
   accessors (no property semantics, no `.!` needed).
6. **Java interop and shapes `[PROPOSED]`:** Java `getX/setX/isX` pairs are seen as
   property `x`. For Java, a property can take three shapes: **bean**
   (`getX/setX`, `isX` for `Bool`), **record** (accessor `x()`, no setter, canonical
   constructor) and **builder** (fluent `x(v)` on a generated builder). The shape
   of a type is implicit when unambiguous (a plain `type` is a bean, `@record type`
   a record). When several setters could be the Java one, the **bean setter** is
   the one whose parameter type equals the property type (the canonical `set`);
   if none or several qualify, it is chosen by annotation (`@bean set(…)`), and
   the other overloads are ordinary extra methods. A shape that cannot be
   resolved implicitly or by annotation is an error. Annotation names
   (`@bean`, `@builder`) are open.
7. **Primary-constructor parameters** prefixed with `var` are properties
   (DECISIONS 11.3).


---

## 13. Open adaptation and conversions

### 13.1 Capabilities to distinguish

HL separates:

1. **Extension members/views:** add methods/behavior to existing types.
2. **Coercions/conversions:** turn/represent one value/type as another.
3. **Structural adaptation/protocol satisfaction:** treat an object as satisfying
   another interface/shape/capability.
4. **Dynamic/reflective adaptation:** runtime lookup/dispatch explicitly
   requested at a dynamic boundary.

### 13.2 Openness declarations

- Types/packs MUST declare openness for participating in adaptations
  (e.g. open class/interface/conversion declarations, structural capability
  declarations).
- Conversions/adapters MUST be declared entities with identity, source/target
  types, context/scope, and cost class.

### 13.3 Resolution tiers

A conforming resolver MUST define deterministic precedence, at least:

1. exact type,
2. subtype/inheritance/implements,
3. local/lexically visible declared conversion/view,
4. imported/contextual extension conversion/provider,
5. explicit dynamic adaptation (only when declared/requested).

Ambiguity MUST be an error unless the caller explicitly disambiguates.

### 13.4 Cost classification

Each adaptation MUST carry/lower to a declared cost/representation class, e.g.:

- zero-cost view/erasure,
- wrapper/allocation,
- computed conversion with declared complexity/effects,
- dynamic/reflective resolution.

The compiler/lowering report SHOULD expose selected conversions and costs.

### 13.5 "Who calls" semantics

Caller context influences adaptation through:

- expected/static target type,
- imported/active extension scope,
- contextual providers/static runtime scope,
- explicit disambiguation/cast syntax.

Arbitrary undocumented runtime magic is forbidden.

### 13.6 Import and activation `[PROPOSED: OD-33]`

Import is the single activation mechanism for open declarations (§12.8, §13):
types, functions, extension methods, factories, implicit conversions and
operators. It works on **packages**; naming single declarations is an escape
hatch.

1. **Allowed forms (only these):**
   ```hl
   import a.b.*;                       // everything package a.b exposes: its own members and its exports
   import a.b.@(types);                // only the selected kinds of package a.b
   import a.b.@(factory implicit);
   import a.b.Apple.of;                // one name (extreme case)
   import a.b.MyPackage.*;             // a package's exports (rule 4)
   ```
   Package imports are **not transitive** (child packages are not included);
   there is no `..` and no `**`.
2. **`*` activates everything `[DECIDED]`.** `import a.b.*;` activates all
   that `a.b` exposes: types, functions, extension methods, factories, implicit
   conversions, operators, and the imports `a.b` defines with `def import`. The
   selector `@(…)` narrows it. Its items are **any annotation**, with or without
   parameters as in Java (`factory`, `implicit`, `role("admin")`, a library's own),
   plus the built-in categories `types`, `functions`, `variables` (the heads
   `type`, `fun`, `var`). Typical narrowing is rare, e.g. `import a.b.@(types);` to get
   the types and none of the factories or conversions. *Consequence:* a wildcard
   can change what an existing call means (a newly exported factory wins over a
   constructor, §12.8) when a library is upgraded. Mitigations: the jar index
   lists the resolution-changing declarations (rule 8) so tools can diff versions; `hl check` reports
   every call whose resolution is decided by a factory, implicit conversion or
   operator, and which import brought it; equal-cost conflicts stay errors (rule 6).
3. **Same package:** declarations of the importing file's own package are in
   scope without an import; a type's own factories come with the type.
4. **`def import` in a package `[PROPOSED]`.** A package can define imports and
   syntax that come with it, without the importer writing them. They are
   declared in the package's definition file, `package.hl` (the counterpart of
   Java's `package-info.java`), placed in the package directory; a package has at
   most one such file `[DECIDED]`:
   ```hl
   def package a.b.MyPackage;            // may hold no types at all
   def import a.b.*;
   def import a.b.@(factory implicit);
   def import c.d.AnotherPackage.*;
   def syntax mathlib.syntax;            // understood by the precompiler
   ```
   `import a.b.MyPackage.*;` activates `MyPackage`'s own members, the imports it
   defines, and loads its syntax. A selector import
   (`import a.b.MyPackage.@(types);`) filters own members and defined imports
   and does not load syntax. A file's own plain `import` is scoped to that file
   and never leaks; only `def import` is carried to importers. Chains go through
   other packages' `def import`; cycles are an error; activation is idempotent.
   (There is no `def export`.)
5. **Module default environment `[PROPOSED]`.** The same two forms in the file
   that holds the module's `def module` (`module.hl`, or the single file of a
   single-file project) define the module's default environment. It is never
   activated by classpath presence: a consumer opts in on the dependency,
   `@auto def deps "g:a#1.0";`, which adds the dependency **and** applies the
   module's `def import` / `def syntax` definitions to the consumer's files (an
   error if the module defines none). `@auto` exists only on `def deps`.
   Transitive dependencies never activate. `hl check` lists every activated
   entry. The language prelude is the default environment of the stdlib module.
   Header order: dependencies are resolved first, then the defined imports and
   syntax, then the file body is parsed.
   ```hl
   @auto def deps "com.example:my-math-lib#1.0";       // whole script header
   println(sin(2π));
   ```
   Explicit equivalent:
   ```hl
   def deps "com.example:my-math-lib#1.0";
   def syntax mathlib.syntax;
   import mathlib.Symbols.*;
   ```
5b. **`def syntax`.** `def syntax X;` activates a syntax extension and is a
   header construct processed by the precompiler. `X` is a name resolved against
   the dependencies (the version comes from `deps` only), a quoted coordinate `"g:a#v"`, or `path "./dir"`
   for a local source folder (SYNTAX-PACKS §2). A name that denotes a package
   resolves to that package's default syntax class, recorded in the jar index
   (rule 8). Defining a syntax uses the same head with a body, `def syntax X { … }`
   (activation has none).
6. **Conflicts:** equal-cost candidates from different imports are an error
   (§13.4); resolve by narrowing the import or with `as` renaming.
7. **Scope.** Plain `import` is allowed in any block and is then scoped to that
   block (no new word); file-level imports apply to the file.
8. **Jar index `[PROPOSED]`.** The compiler lists the contents of the jar as part
   of compilation, in `META-INF/hl/index.tson` beside `module.tson`: packages and
   their types (with kind annotations), `def import` and `def syntax` entries (per package and per module),
   syntax classes (name → class), and resolution-changing declarations (factories, implicit
   conversions, operators, extension methods: owner, signature, annotations).
   It is derived data (class files stay authoritative; a jar without an index,
   such as a plain Java library, is scanned) and lets imports, `def syntax`,
   `@auto def deps` and tooling resolve without scanning classes.
9. **Java modules (JPMS) `[PROPOSED: OD-34]`.** `def import` is **not** JPMS
   `exports`: the former selects what an import activates at compile time
   (finer than packages: kinds, names), the latter makes a package accessible
   across modules at run time. They are independent and both may exist. Rules:
   - `module-info` is **opt-in** (module prop, e.g. `hl.jpms = true`). Default is
     classpath mode, with `Automatic-Module-Name` derived from the coordinates
     in the manifest. `module-info.class` needs a target >= 9, so with older
     targets it goes in a multi-release jar (`META-INF/versions/9/`) (OD-18).
   - When enabled, the compiler generates `module-info.class` from HL metadata.
     **Exports:** every package is exported by default; `@private def package
     a.b.internal;` in any file of that package makes the whole package
     non-exported (declarations of the package are merged, so one file is enough).
     This also hides it from HL imports of other modules (same diagnostic as
     below). **Later, in the module block** (`def module { … }`, MODULES doc):
     `requires` (derived from `deps` in the meantime, `requires static` for
     `optional`), `opens` (needed by properties, `.?` dynamic access and
     frameworks, until then derived from reflection-using features), and
     `provides … with …` (SPI classes, including `def syntax` classes, also
     written to `META-INF/services` for classpath mode).
   - Reading: when a dependency has a `module-info`, imports and `def syntax`
     MUST respect it (a type in a non-exported package is not importable:
     diagnostic "package not exported"); the jar index (rule 8) is read in
     addition and never replaces it.
10. **Name `[DECIDED]`:** `@auto`, used only on `def deps` (not `@implicit`, which
    marks conversions).
    **Open:** exact selector grammar `@(a b)` vs `@a`, and how annotation
    parameters are matched (exact value or pattern).

### 13.7 Conversion resolution `[DECIDED]`

Applies to method/constructor/setter calls and to assignments (a property
assignment is a call to its setters, §12.9).

1. **Phases.** Candidates are tried phase by phase and the **earliest phase that
   has a match wins**: (1) exact type and subtype; (2) widening (numeric);
   (3) declared conversions (`@implicit` factories, `@implicit fun this`) that are
   in scope (imported, §13.6).
2. **No chains.** At most one declared conversion per argument; `A→B→C` through
   two conversions is never applied. A widening of the source before the
   conversion is not a chain.
3. **Specificity.** Within a phase the candidate with the most specific source
   type wins. Cost classes (§13.4) never decide; they are reported. Two equally
   specific candidates are an ambiguity error, resolved by the caller with an
   explicit cast or conversion call.
4. **Explicit wins.** An explicit cast or conversion call is never overridden by
   an implicit one. Lenient forms (`T?`-returning conversion) yield null instead
   of an error.
5. **Setters before converters** follows from rule 1: setter overloads are
   candidates in phases 1 and 2, declared conversions only in phase 3.

---

## 14. Factories, construction, context, and IoC

### 14.1 Fundamental separation

- **Declaration site** defines the **factory**: product type/domain, explicit
  argument expressions, declaration-site implicit parameters, static bindings,
  contextual requirements, lifecycle/performance metadata.
- **Runtime construction** executes the factory in the **effective context**:
  evaluates explicit args, resolves contextual params/providers among declared
  possibilities, selects effective constructor/provider/implementation, and
  produces the object.

### 14.2 Declaration-site context

Includes (declared subset per construct/constructor):

- declaration name (e.g. `"p"` for `param p();`),
- enclosing type/module/package,
- annotations/modifiers/construct metadata,
- source span/tokens/trivia (syntax extensions only),
- caller info (type/method/location) where declared,
- expected target type where applicable.

### 14.3 Contextual parameters

Constructors/constructs MAY declare contextual/implicit parameters sourced from:

- declaration-site context,
- static/application context bindings,
- thread-local/scoped runtime context,
- explicit local scope overrides.

Rules:

- Context parameter declarations MUST be visible in constructor/construct
  signatures/contracts.
- Context values are typed keys (`Clock`, `RequestId`, `DeclarationName`, etc.)
  optionally with qualifiers.
- Binding resolution MUST be deterministic and diagnose ambiguity/missing
  requirements.
- Implicit context injection lowers into AST/IR; original source remains
  unchanged.

### 14.4 Static vs runtime context layers

A layered context model MUST define at least:

1. explicit call arguments (never overridden by context),
2. lexical/local explicit context scope (e.g. scoped block/with-context),
3. thread-local/dynamic scope frame (request/transaction/test),
4. static/module/application bindings,
5. declared defaults/optional providers.

- Static bindings SHOULD be resolved at compile/link time where possible, with
  deterministic direct lowering.
- Thread-local bindings are runtime values with structured save/restore scope
  semantics.
- Scope nesting/override precedence and cleanup on exceptions/normal exit MUST
  be specified.
- Thread propagation policy (per-thread by default; explicit capture for async/
  executors) MUST be specified and deterministic.
- Java 8+ target baseline requires thread-local-capable implementation; newer
  targets MAY optimize with newer primitives while preserving semantics.

### 14.5 Provider/implementation selection

- A factory's product may be a concrete class or a declared abstract/interface/
  provider key.
- Static type/contract bounds which concrete constructors/implementations may
  be selected.
- Runtime context may select the effective implementation/provider/factory
  within the declared domain and supply context values/instances.
- Selection rules (static vs runtime, overload/provider resolution, ambiguity,
  missing provider) MUST be deterministic and diagnosable.
- Reflection/dynamic provider resolution is a separately declared dynamic cost
  class.

### 14.6 Lifecycle and timing

- Construction execution timing for locals, fields, globals, services, and
  lazily/deferred factories MUST be defined.
- A factory invoked later uses context active at invocation unless capture
  semantics are declared.
- Lifecycle/scope (per-construction, per-instance, per-request/thread,
  singleton, disposal) MUST be declarable/metadata-defined.
- Constructing objects requiring thread-local context during static
  initialization must be forbidden or diagnosed.

### 14.7 Evaluation contract for `param p();`

- `param` type/construct + explicit args `()` + declaration name `p` define a
  factory at declaration site.
- At runtime, factory executes under current context, resolves declared
  contextual parameters/providers, invokes effective constructor, and introduces
  symbol `p` for the created value.
- `param p();` syntax round-trips unchanged; implicit context appears only in
  binding/IR/codegen.

---

## 15. Performance and implementation contracts

### 15.1 Contract categories

Declarations/constructs/annotations MUST distinguish:

1. **Guaranteed/verified contracts:** compiler-enforced/checked properties
   (e.g. no reflection, no allocation in path, direct/static construction,
   unboxed/value representation, declared exception behavior, context resolution
   tier).
2. **Lowering directives:** request a specific lowering/provider/backend (e.g.
   Java method, native, intrinsic, inlining/specialization where backend
   supports).
3. **Best-effort hints:** optimization hints not semantically guaranteed.

### 15.2 Requirements

- A verified contract MUST be validated during lowering/verification and fail
  compilation if violated.
- Cost classes from adaptation/context/dynamic boundaries MUST be inspectable
  via compiler reports/metadata.
- HL MUST NOT claim JVM wall-clock guarantees where only structural/bytecode
  properties can be guaranteed.
- Backend selection/lowering MUST be traceable to source origins and contracts.
- Constructs that generate loops/allocations/reflection must declare relevant
  contract metadata.

---

## 16. Java interoperability and target matrix

### 16.1 Bidirectional interop

- HL MUST call Java classes/methods/constructors/fields/generics/varargs/
  annotations/arrays/checked exceptions/reflection.
- HL classes/interfaces/annotations/methods/constructors/factories MUST be
  consumable from Java as normal JVM artifacts.
- HL generated artifacts MUST include metadata (classes/jars/descriptors) and
  source mapping/navigation information via Nuts/JVM tooling conventions.
- Java callers of HL types must be able to provide contextual arguments
  explicitly or use generated factory APIs; Java cannot rely on implicit HL
  call syntax.

### 16.2 Compiler/runtime target matrix

Target policy is open (§22), with constraints:

- Compiled artifacts should target a configurable Java bytecode release
  (candidate range: 8 through 25).
- Compiler runtime baseline may be a modern JDK while emitting older targets;
  if targeting older bytecode, HL features must be lowered in HL/IR rather than
  relying on newer javac source constructs.
- Conformance tests MUST cover each supported target release and Java interop
  direction.
- Java 25 SDK/indexing issues (e.g. legacy `rt.jar` assumptions) MUST be fixed
  using supported JDK module/jrt APIs.

### 16.3 Backend

- Primary backend: Java-compatible bytecode/classes, potentially via generated
  Java source + javac and/or ASM/IR lowering.
- Backend MUST preserve diagnostics/source mapping and implementation contracts.

---

## 17. Standard dialect and standard library

### 17.1 Separation

- **Standard dialect/prelude pack:** target-language constructs/operators/
  annotations/core definitions active by default; replaceable/overloadable/
  undefinable by active extensions via preprocessing grammar deltas.
- **Runtime/API library (stdlib):** Java-backed core helpers and extension
  layers (IO, collections, strings, math, dates, concurrency, context/IoC,
  services, testing helpers, etc.) usable from the standard dialect and raw
  Java interop.

### 17.2 Out-of-the-box requirement

A plain HL file MUST work immediately without manually writing/importing the
standard control constructs: conditionals, loops, switch/case, try/catch,
functions/classes, standard operators, annotations/modifiers, core types.

### 17.3 Default prelude contents (provisional)

- control constructs: `if/elseif/else`, `while`, `for` (C-style and iterable),
  `switch` statement/expression, `try/catch/finally`, `return`/`break`/
  `continue`, `throw`.
- declarations: classes/primary constructors/constructors/methods/fields/var/
  functions, interfaces, annotations/modifier definitions.
- operators and standard annotation-based modifiers.
- core contextual/factory/IoC declarations and context runtime scopes.

### 17.4 Java parity baseline

The standard dialect + stdlib MUST make HL usable at least as well as Java for
ordinary Java-style development:

- express all Java language capabilities used in typical code or directly
  interoperate with them,
- access arbitrary Java libraries without loss of type/performance/exception
  fidelity,
- produce Java-consumable classes and reflective metadata,
- diagnostics/build/run/debug story adequate for normal projects.

### 17.5 Selected "nice tricks" (to finalize)

Candidates for standard dialect/stdlib convenience:

- `var` inference, expression-bodied functions, constructor-call
  declarations and primary constructors,
- null-safe access/coalescing,
- string interpolation,
- integer ranges, slices, iterable `for`,
- extension methods/views,
- type-pattern `is` and switch expressions,
- `try` expressions/fallback,
- collection/string/IO ergonomics over Java,
- tuples/result/optional as stdlib types rather than kernel magic.

Each MUST be defined either in the standard prelude/extensions or stdlib with
conformance tests; none should require kernel special cases unless D4 requires
it (§22).

### 17.6 Seed from existing runtime

Existing `lib/hadra-lang` classes/extensions (`HDefaults`, string/list/map/array/
range/tuple helpers, etc.) are an informative seed, but MUST be curated/
restructured against this spec (kernel runtime vs stdlib vs optional packs) and
kept compatible with the latest language/Jeep versions.

---

## 18. Modularity, dependencies, and versioning

- Nuts is the dependency/artifact resolution mechanism.
- A single file may declare project/module identity and dependencies; multi-file
  projects/modules are supported as collections of compilation units.
- Dependency kinds at least: runtime/library dependencies and syntax/extension
  packs (and plugins that contribute providers/config).
- Versioning MUST define compatibility for:
  - HL language/kernel version,
  - extension/grammar API version (Jeep),
  - syntax extension pack versions and dependencies,
  - stdlib/prelude versions,
  - generated/compiled metadata/descriptors.
- Resolved extension/grammar sets MUST be recorded in compile metadata/cache keys
  for reproducibility and incremental builds.
- Locking/offline/cached resolution behavior MUST be available.
- Preprocessor-generated/created extensions MUST record provenance/schema
  versions.

---

## 19. Diagnostics, tooling, and IDE requirements

- Diagnostics MUST include: severity, stable code/ID, message, source file/span
  (line/column), and related origins (expansion/config/dependency) where
  applicable.
- Parser MUST support error recovery while preserving round-trip for untouched
  regions.
- IDE/tooling MUST be able to:
  - load the same prelude/extension/grammar set as compilation,
  - parse/format/edit losslessly,
  - resolve symbols/types using the semantic maps,
  - inquire about construct lowering/origin/expansions and context/factory
    requirements/costs,
  - cache grammar/extension resolution deterministically.
- Unknown future constructs MUST remain editable/format-preserved by older tools.
- Tooling should expose extension activation/dependency provenance and
  resolution conflicts.

---

## 20. Conformance and test requirements

Conformance suites MUST cover at least:

1. **Kernel/CST:** tokenization, roles, spans, round-trip byte equality,
   comments/trivia, opaque unknown constructs, incremental edits.
2. **Preprocessing:** sealed bootstrap control tools, dependency resolution,
   extension loading/creation, grammar delta add/overload/replace/undefine,
   conflict diagnostics, deterministic output/caching.
3. **Constructs:** n-ary clauses, clause scoping/evaluation, overload/replacement
   of prelude constructs, lowering to IR, origin mapping, hygiene.
4. **Types/dynamic:** static verification, explicit dynamic operations, checked/
   unchecked casts/calls, inference determinism, diagnostics.
5. **Conversions/openness:** precedence tiers, ambiguity errors, cost classes,
   openness restrictions.
6. **Factories/context:** declaration-site implicits (`param p();`), static/
   thread-local context precedence, provider/implementation selection, scoping/
   cleanup, timing/lifecycle, missing/ambiguous diagnostics.
7. **Performance contracts:** verified vs directive vs hint behavior, lowering
   reports, violation diagnostics.
8. **Java interop/targets:** Java→HL and HL→Java calls/generics/varargs/
   annotations/reflection/exceptions; each supported bytecode target.
9. **Standard dialect/stdlib:** out-of-the-box constructs and Java parity
   matrix.
10. **Single-file projects/deps/versioning:** project declarations, syntax
    extension activation/version constraints, reproducibility/lock/cache.
11. **Fuzz/property tests:** random source/trivia round-trip identity; parser
    termination/no infinite loops on malformed inputs; grammar conflict
    resolution.

---

## 21. Compile-time safety and reproducibility

- Preprocessing code can load packages and generate/select syntax extensions;
  this is powerful compile-time execution.
- Compiler MUST provide:
  - deterministic resolution/caching keyed by source + dependencies +
    extension versions + environment,
  - provenance/record of generated/loaded extensions and their schemas,
  - offline/lockable modes,
  - failure diagnostics for conflicting/malicious/huge extensions,
  - isolation/sealing of bootstrap control tools from extension redefinition.
- Extensions cannot redefine sealed preprocessing control tools; target grammar
  changes are explicit grammar deltas.

---

## 22. Open decisions register

Status values: **Open**, **Proposed**, **Tentative**.

| ID | Topic | Status | Notes |
|---|---|---|---|
| OD-01 | Exact kernel keyword/delimiter/operator set | Open | `type`/`fun`/`var` are kernel declaration keywords (D13); `val` does not exist (HL-DIALECT-V1-DECISIONS 7.1); `class` is **removed**; `package` stops being a keyword and becomes `def package a.b;`; reserved words are only `import return break continue true false null this super`; `yield` and `new` are soft (constructs/contextual) |
| OD-02 | Kernel IR semantic primitives | Open | Minimal branch/loop/recursion/lambda/binding/exception primitives |
| OD-03 | Preprocessor language concrete syntax/API | Open | Is it a sealed HL bootstrap subset, Java API, or both? |
| OD-04 | Extension definition language | Open | Declarative grammar schema vs Java/Jeep SPI vs HL-authored definitions; bootstrapping/order |
| OD-05 | Grammar delta conflict/scoping rules | Open | Need exact precedence and diagnostics for add/overload/replace/undefine and per-file/block scopes |
| OD-06 | CST node/payload versioning | Open | Extension-specific payload schema and opaque fallback |
| OD-07 | Single-file project/dependency/services syntax | Partly decided | Header constructs `def module`/`def deps`/`def syntax`/`def package`/`def import` (D15, §5.3, GRAMMAR §2); open: service declaration semantics, exact `def syntax` body grammar |
| OD-08 | Main vs top-level script semantics | Open | Allowed together? Initialization ordering |
| OD-09 | Optional semicolon/grammar unambiguity | Open | Standard dialect policy |
| OD-10 | Nullability model (`T?`/flow/annotations) | Partly decided | Suffixes `T?`/`T!`/`T` and reference-only type arguments decided (§12.6, OD-28); open: default for unsuffixed `T`, flow typing, null-safe operators, Java interop |
| OD-11 | Dynamic syntax/type API | Open | Exact syntax for unchecked access/calls/casts and dynamic type |
| OD-12 | Open conversion declaration/resolution details | Partly decided | Resolution phases, no chains, specificity, ties (§13.7) and declared conversions (`@implicit`, §12.8) decided. Open: structural vs nominal, qualifiers, coherence, extension scope |
| OD-13 | Contextual parameter syntax/declaration | Open | Annotation vs keyword vs type/construct parameter kind |
| OD-14 | Static binding declaration mechanism | Open | Annotations/module blocks/services/config files |
| OD-15 | Runtime context scope syntax | Open | `with`/scope blocks, provider registration, thread propagation API |
| OD-16 | Lifecycle/disposal model | Open | Singleton/request/thread/instance semantics |
| OD-17 | Performance contract syntax/semantics | Open | Which guarantees are compiler-enforced, IR representation |
| OD-18 | Java compiler runtime baseline and target range | Open | Candidate JDK runtime 17/21/25; bytecode targets 8..25 |
| OD-19 | Stdlib/prelude packaging/versioning | Open | Standard packs vs runtime library boundaries |
| OD-20 | Selected nice-tricks mandatory in v1 | Open | To be settled with stdlib scope |
| OD-21 | Jeep API changes required | Open | Lossless CST, grammar/construct registry, round-trip edits, spans/trivia, error recovery |
| OD-22 | Construct definition protocol | Partly implemented | `@construct` + `Runnable` parameters as body/clauses, inline expansion, text-scanned registry; value constructs implemented; `if`, `while`, `for`, `switch` (by subject type via `caseOf`) and the `try` resource (via `using`) are redefinable by hooks (`Supplier` value blocks, declarations and assignments); open: value constructs nested in expressions, scoped import, libraries, grammar-level clause declarations; inline vs call vs IR strategy (§9.6); import and scoping of overrides (§8.3); how a definition ships (HL source in the pack) |
| OD-23 | `for` expression and `yield` | Proposed | map/forEach selection, emitter parameter for custom `for`, interaction with Java `yield` (§9.7, §9.8) |
| OD-24 | Quantifiers and expression-tree bodies | Proposed | Binder grammar, domain-type declaration, symbolic hooks, options after `;` |
| OD-25 | Range stepping: `by` vs `step`/`count` | Open | Conflict between DECISIONS §7 and `TODO.md`; double ranges; reversed slices |
| OD-26 | Error/diagnostic code taxonomy | Open | Stable codes/messages/extensions |
| OD-27 | `type` as the only type-declaration keyword | **Decided** (D13); details open | `type X(...) {…}` = class; kinds are annotations (`@enum`, `@interface`, `@record`, `@service`…); alias is `type X = A\|B;` (no `is`; `is` stays a contextual type-test word); `class` keyword removed. Open: how a kind annotation selects the body grammar (enum constants), qualified names (`type a.b.C`), multi-artifact kinds (see §12.7) |
| OD-28 | Capitalised value types, no primitives | **Decided** (D14, §12.6); details open | Only `Int`, `Long`, `Double`, `Bool`, `String`, `Object`, … ; representation inferred; type arguments always references (`List<Int!>`/`List<Int?>` rejected). Open: spelling of the full numeric family (`Int8…Int128`, `UInt*`, `Decimal`, `BigInt`), array allocation syntax, exact primitive-eligibility rules |
| OD-29 | Multi-artifact type kinds | Proposed | A kind (e.g. `@service type`) may produce several artifacts from one declaration: a contract (interface) plus a default implementation used when no other is bound (§12.6) |
| OD-30 | Property syntax | **Proposed** (§12.9) | A plain `var` member is a property (auto accessors); computed/custom accessors `get`/`set`, several typed setters resolved as overloads (§13.7); backing field has the property's name, reached by `.!x`; `@field` = no accessors. Open: Java bean mapping details |
| OD-31 | Default visibility | Partly decided | Plain `var` members are properties with public accessors and a private backing field (§12.9), so no raw public fields; `@private def package p;` hides a package from other modules (§13.6 rule 9). Open: default visibility of types/functions, package-private, constructor visibility |
| OD-32 | Constructors | **Decided** (§12.8) | Primary constructor plus `fun this(…)` constructors (DECISIONS 11.5); no `init`/`constructor` keyword. `T name(args)` = constructors plus **imported** factories, factory wins; `@factory fun T of(…)`; `@implicit fun T of(…)` also converts implicitly (§13); `new` is only the anonymous subclass |
| OD-33 | Import model | Proposed (§13.6) | Package-first imports `a.b.*`, `a.b.@(kinds)`, `a.b.T.name`; `def import`/`def syntax` in a package or module file (no `def export`, no bundle concept); non-transitive; module default environment activated only by `@auto def deps` on the consumer's dependency; `def syntax` activates syntax; block-scoped plain `import`; jar index `META-INF/hl/index.tson`. `import p.*` activates everything including re-exports, narrowed by `@(kinds)`. Open: selector grammar, parameter matching |
| OD-34 | JPMS (Java 9 modules) interop | Proposed (§13.6 rule 9) | Opt-in `module-info` generation (`requires`/`exports`/`opens`/`provides` from HL metadata), multi-release jar for old targets, `Automatic-Module-Name` by default; reading dependencies' `module-info`; `def import` ≠ JPMS `exports`. `@private def package` hides a package (default: exported); `requires`/`opens`/`provides` to be declared later in the module block. Open: exact module-block syntax, `opens` policy |
| OD-35 | Declaration-transforming annotations | Open (direction decided) | Library annotations (e.g. a stdlib `@lazy`, `@memoized`) **rewrite** the annotated declaration at binding/lowering: they may add members, change the declared type and the generated fields; no proxy/wrapper approach (a proxy cannot change the type and needs an interface plus bytecode weaving). The CST/source stays unchanged (INV-2) and diagnostics map back to the original span. Laziness is deliberately not a language feature. Open: the hook API (relation to `@construct`/`@inline`, OD-22; D3/D4) |

---

## 23. Current implementation gaps (informative)

Observed against existing repositories (not part of the normative spec, but
relevant for migration planning):

- `hadra-build-tool` depends on stale `hadra-lang:0.1.1` and `jeep:1.2.9`
  versions; HL must depend on latest compatible versions.
- ~~`HParser.parseMapObject` can loop forever on malformed input~~ **Fixed.** It was worse than
  "malformed": the entry loop ended its `switch` with a `break` that only left the `switch`, had no
  `default`, and never consumed the closing `}`, so **any non-empty map literal** such as
  `{15:"fifteen",1:"one"}` hung the parser (this is what stopped `TestCompilerFail` at example 0042).
  The loop now ends explicitly, every pass that continues consumes a comma, an unexpected token is an
  error, and the closing brace is consumed. `TestParserTermination` pins it and `TestParserFuzz`
  (seeded mutations of every example, bounded time per input, SPEC 20.11) guards against the same
  class of bug elsewhere.
- ~~Source-declared fields and methods could not be created, and `String`/`Object` could not be used as
  types~~ **Fixed**, in Jeep. (1) Three places cast the *copy* returned by `getModifiers()` to
  `DefaultJModifierList` (`ClassCastException` on every top-level `int z;`), and wrote annotations into
  another copy, silently dropping them. (2) `WordListPattern` never stored its `caseSensitive` argument,
  so every keyword list matched case-insensitively: `String` and `Object` were tokenized as the
  reserved words `string` and `object`, which no type rule accepts. Open question left by (2):
  `testCompilerFail0011` (`Object hello=null; int i=hello;`, expects 1 error) passed only because of
  that keyword bug; the documented implicit-cast rules (`A.as(B)`, constructor `B(A)`, static `cast`)
  accept `Object` to `int` through the stdlib's `int(Object)`, so the test and the rules disagree.
- ~~Library functions (`println`, the range and string operators) were never found~~ **Fixed.**
  `HLJTypes` decided `static` and `abstract` from Hadra's own annotation encoding only, so every
  static method of a library class (whose modifiers are real modifiers) was filtered out by
  `UtilClassJResolver` as "not static". The predicates now accept both encodings. With the earlier
  fixes this took the whole Hadra suite from 36 failing tests of 97 to 22, with no test newly failing.
- ~~`String + String` is ambiguous~~ **Fixed.** Two causes. (1) The library had no exact
  `plus(String,String)`; it now has it, plus exact `StringBuilder`/`CharSequence` overloads
  (the cost model ranks every widening alike, so `(Object,String)` and `(CharSequence,String)`
  tie for a `StringBuilder`), and the build tool depends on hadra-lang 1.2.0.0. (2) An exact match
  was not scored exact: the library's `String` (host reflection type) and the variable's `String`
  (index type) are different `JType` implementations and never `equals()`, so
  `JTypeUtils.getAssignationCost` now scores same-named types of different implementations 0.
  `DefaultJTypes` also hands out the already-registered type for an alias. Tests:
  `StringPlusTest`, `TestLibraryStaticFunctions`.
- Existing HL tests/features are a mix of implemented, commented-out, and
  outdated syntax; they must be replaced/curated by conformance suites tied to
  this spec.
- ~~Prefix/target Java 25 indexing fails on legacy `rt.jar` assumptions~~ **Fixed.**
  `HIndexerImpl.indexSDK` now discovers platform classes through Jeep's type repository
  (`jrt:/` for JDK 9+, `rt.jar` for JDK 8, any JDK home, not only the running one): packages are
  indexed up front, a class is decoded the first time a query by full name, declaring type,
  package or package prefix reaches it. This also required ASM 9.9.1 (9.7.1 rejects class file
  version 69). Libraries given to `indexLibrary` are still indexed eagerly.
- Existing Jeep tokenizer/parser is dynamic/extensible but lacks the full
  lossless CST/round-trip and construct-definition registry required here.
- **User-defined constructs (implemented, statement form):** `@construct` on an `@inline` function makes it syntax (`name head { body } clause { … }`), expanded in place; see `STATUS.md`. **Redefinable `if` (implemented):** a non-boolean condition selects the user's `ifElse` for its type, per `else if` branch by the
  type of its own condition. Two strategies exist: *call* (lazy `Supplier`/`Runnable` lambdas; value and statement forms; no non-local exits)
  and *inline* (`@inline fun void ifElse(T c, Runnable t, Runnable e)`; **statement form only**; `break`/`continue`/`return` and mutable
  captures work, §9.6 requirement 3). Missing: inline for the value form (needs statement hoisting), import/scoping, a construct registry,
  user-declared clauses, and `while`/`for`/`switch`/`try` (OD-22).
  Lenient condition split (§5.5) is implemented for `if`/`else if` only.
- Existing `HParser`/stages are monolithic and mix syntax, binding, typing, and
  codegen; the spec's kernel/preprocessor/target/IR boundaries should guide
  refactoring rather than creating parallel compilers.
- Existing runtime `lib/hadra-lang` has useful helper/extension seeds but must
  be reorganized into kernel runtime, stdlib, and optional packs.
- **Sibling documents (aligned).** `HL-GRAMMAR.md`, `HL-DIALECT-V1-DECISIONS.md` (7.1, 7.15, 11.2, 11.4), `HL-SYNTAX-PACKS-DESIGN.md` and `HL-MODULES-DESIGN.md` described `type class X`, `type interface`, `type enum`, `type alias`; they now say `type X`, `@interface type`, `@enum type`, `type X = A|B`. There is no kind word after `type`; kind words remain only after `def` (`def op`, `def lexicon`, …).
- **Migration for D13/D14 (OD-27/OD-28).** The spec examples and Appendix B
  already use the target spelling; the compiler, README, examples and tests
  still use the legacy one. To change together with the compiler:
  1. tokenizer/parser: drop the `class` keyword, accept `type` (+ kind
     annotations), parse `type A = T|U;` for aliases;
  2. remove lowercase type words (`int`, `long`, `double`, `boolean`, `string`,
     `object`, `bool`, …) from the tokenizer and resolve `Int`, `Double`, … as
     prelude types; implement the representation rule of §12.6 (primitive when
     eligible, reference otherwise) and reject `List<Int!>`/`List<Int?>`;
  3. update README, `doc/`, examples and the success/fail test sources
     (e.g. 0011 `Object hello=null; Int i=hello;`, 0042, 0048–0050), and the
     status notes in §22 that still quote the old spelling.

---

## Appendix A — Illustrative examples (provisional)

### A.1 Declaration-site implicit/factory

```hl
type param {
    fun this(DeclarationName name, @context Clock clock) {
        ...
    }
}

param p();
```

- Declaration site defines factory: type `param`, name `"p"`, requires `Clock`.
- Runtime construction under static/test/thread-local context resolves effective
  `Clock` and constructs the object.
- CST round-trips `param p();` exactly.

### A.1b Type kinds and aliases

```hl
type User(String name, Int age);                // class
@enum type Color { RED, GREEN, BLUE }
@interface type Shape { fun Double area(); }
type Id = Int | String;                         // alias/union
fun Int? find(List<Int> xs, Int x) -> ...;      // Int? is a reference; List<Int> arg is a reference
```

### A.2 N-ary construct

```hl
if cond1 {
    ...
} elseif cond2 {
    ...
} else {
    ...
}
```

Construct definition declares two `elseif` clauses (repeatable), lazy branch
evaluation, scoping, and lowering to kernel branch/block IR.

### A.3 Standard prelude override/undefine

Preprocessing declares grammar delta that replaces/undefines standard `while`
for a file/dialect and provides a GPU/vector `while` construct. Preprocessor's
own sealed `while` remains available for preprocessing logic.

### A.4 Dynamic boundary

```hl
var obj = getSomething();          // static type
var result = obj.?someMethod(1);   // explicit unchecked/dynamic call
String s = (String) result;        // explicit return to static type
```

(Exact syntax to be settled in OD-11.)

### A.5 Round-trip/unknown

An older formatter/parser parses and unparses a file containing a newer
construct without understanding its binding; original bytes are preserved.
Compiling that construct without its extension produces a diagnostic rather
than silently dropping it.

---

## Appendix B — Inventory of syntax observed in existing docs, examples, and tests

> Spelling note: type and primitive names are shown in the target spelling
> (`type`, `Int`, `String`); rows citing `package g:a#v`, `import package` or `@project`
> record legacy source forms, superseded by `def module` / `def deps` /
> `def package` / `def syntax` (D15). `init`/`constructor` rows are superseded by
> `fun this(…)` (OD-32).

This appendix is **informative** and exists so the specification does not lose
syntax that has appeared in the README, `doc/v1.0.0/Features.md`, `.hl` tests,
IDE examples, and the example project. The forms are grouped by topic. Each
entry carries an observed status and a **proposed disposition**:

- **Core candidate** — likely belongs in the kernel or standard dialect.
- **Standard/prelude candidate** — likely a default target construct/operator.
- **Stdlib/extension candidate** — likely stdlib or optional extension pack.
- **Experimental/TODO** — appeared in docs/tests but requires design/spec.
- **Conflict/OD** — syntax variants conflict or need an explicit decision.
- **Legacy** — observed implementation syntax unlikely to remain normative.

> Normative status: none of these examples is normative until the relevant open
> decision is resolved. They are inputs to the spec, not silently approved
> syntax.

### B.1 Packages, modules, projects, dependencies, imports

| Observed syntax | Where observed | Proposed disposition |
|---|---|---|
| `package aa.bb:cc#1.0;` | tuple tests, README | **Conflict/OD** — module coordinates in package declaration vs conventional Java `package a.b;` |
| `package net.thevpc.hadralang.test:test09#1215 { ... }` | nulls/arrays/switch/editor examples | **Conflict/OD** — block-scoped package/module carrying vars/imports |
| `package aa.bb:cc;` | tuple tests | Standard/prelude candidate |
| `package net.thevpc.hlexamples;` | example `Main.hl`, tests | Core candidate |
| `import net.thevpc.hadralang.test.pck.*;` | success tests | Core candidate |
| `import java.util.concurrent.atomic.*;` | lambda test | Core candidate |
| `import java.lang.Math.**;` | lambda test | **Conflict/OD** — recursive/static wildcard `**`? |
| `import Complex.*;` | complex test | Stdlib/extension candidate (type import) |
| `import package $"commons-lang:commons-lang#${commonVersion}";` | nulls/array tests | **Experimental/TODO** — dependency import with interpolation |
| `import package "net.thevpc:jeep#1.2.7" for compile;` | IDE example | **Experimental/TODO** — scoped dependency kind |
| `import package ... for test; for compile; for optional build` | IDE example | **Experimental/TODO** — dependency scope syntax (`for optional build`, `break ...`?) |
| `break "toto:titi#2", ...;` inside package | IDE example | **Experimental/TODO** — unclear dependency/facet syntax |
| Package-level variables/imports/blocks inside `package ... { }` | nulls/array/switch tests | **Experimental/TODO** — module body model |
| Top-level `{}` blocks in a module | array-len and module-block tests | **Experimental/TODO** — script/module block semantics |
| Single-file dependencies via `import package ...` / project block | README, tests | Core design requirement (§5), exact syntax OD-07 |

### B.2 Declarations, functions, modifiers, annotations

| Observed syntax | Where observed | Proposed disposition |
|---|---|---|
| `fun Int m(Int x) -> x + 1;` | README, tests | Core/standard candidate |
| `fun m(Int x) -> x + 1;` (omitted return type) | success tests 0006–0008, 0005 comment | **Conflict/OD** — return-type inference |
| `fun Int n(Int) -> value + 1;` (unnamed parameter, implicit `value`) | success 0005 | **Experimental/TODO** — implicit parameter/value |
| `fun void main(String[] args) { ... }` | README, tests | Core candidate |
| `fun main(String[] args) { ... }` (implicit void) | tests | **Conflict/OD** — omitted `void` |
| `fun void sum(Int[] arr2, Int from, Int to, AtomicInteger ai2) { ... }` | lambda test | Core candidate |
| `fun <T> N copy(T o, NameOrEntry... elements) -> ...;` | advanced 0049 | **Experimental/TODO** — generic methods, type params |
| `fun void String.isBlank() { ... }` | extension method test 0046 | Stdlib/extension candidate |
| `static Bool String|null.isBlank() -> true;` | fail 0042 | **Experimental/TODO** — type-union/extension declaration |
| `Bool stringisBlank() -> true;` | fail 0042 | Legacy/experimental |
| `@private fun void main(...)` | for-loop test | Core/prelude candidate (annotations as modifiers) |
| `@private type A { ... }` | const/arrays test 0042 | Core/prelude candidate |
| `@(private static final const) Int[] x = ...;` | 0042 | **Experimental/TODO** — grouped annotation modifier |
| `@const Int[][] a`, `@nonnull String` | 0042, 0049 | Stdlib/extension candidate (annotation types) |
| `public static final type a.b.c.Toto(Int x=5) { ... }` | 0050 | **Experimental/TODO** — qualified class name + primary defaults |
| `public fun Int f(Int x) -> if (...) 1 else (...)` | 0050 | Standard candidate |
| `type const DefaultComplex(...) : Complex { ... }` | 0048 | **Experimental/TODO** — alternate class syntax/colon inheritance |
| `const type Complex { ... }` | 0048 | **Experimental/TODO** — `const` class modifier |
| `type NameOrEntry = String|Map.Entry<String,Object>;` | 0049 (source: `class NameOrEntry is …`) | **Decided (OD-27)** — alias/union with `=` |
| `abstract fun Double real;` | 0048 | Standard/prelude candidate (abstract methods) |
| `static -> println("Matrix initialized");` | 0048 | **Experimental/TODO** — static initializer arrow form |
| `fun Complex operator Double+this -> ...;` | 0048, README | **Experimental/TODO** — operator overload declarations |
| `fun Complex operator this+Complex -> ...;` `this*Double`, `Double*this`, `-this` | 0048, README | **Experimental/TODO** |
| `fun Double this! -> sqrt(...);` | 0048 | **Experimental/TODO** — postfix operator overload `!` |
| `fun Double operator /Complex { ... }` | 0048 | **Experimental/TODO** |
| `private init (...)`, `init(...) -> this(...);`, `constructor(...)` | 0028, 0048, IDE example | **Conflict/OD** — `init` vs `constructor` vs `this` |
| `static fun Identity(Int size) -> this(...);` | 0048 | **Experimental/TODO** |
| `public static fun this(Double real,Double imag) { ... }` | 0048 | **Experimental/TODO** |
| `implicit fun this(Double real) -> this(real,0);` | 0048 | **Experimental/TODO** — implicit conversion constructor |
| `fun this(Int cols,Int rows) -> this(Complex[rows][cols](Complex.ZERO));` | 0048 | Experimental/TODO |
| `set cols { ... }`, `set rows { ... }` | 0048 | **Experimental/TODO** — property setter syntax |
| `@private fun this();` | todo features | **Experimental/TODO** — private/no-construct form |
| `@final var jack = ...`, `@final var olderJack = ...` (legacy `val jack = ...`) | todo features | Standard candidate (no `val` keyword) |
| `var h(3);`, `@final var h(3)=5;` (legacy `val h(3)=5;`) | fail 0002/0005 | **Experimental/TODO** — constructor-call declaration for `var` |
| `var h;` / `var h=...` | fail tests | Core candidate |
| `var (f,g)=n();` / `var (v1,(v2,v3))=p();` | tuple tests | Experimental/stdlb candidate |
| `static var (sf,sg)=n();` | tuple tests | Experimental |
| `(d,e)=m();` tuple destructuring assignment | tuple tests | Experimental/stdlib candidate |
| `(Complex c1,Complex c2)=c.divrem(3);` | 0048 | Experimental |
| `Int a, b=4; Int d,e;` | tuple tests | Standard candidate |
| `Int[10] arr((i)->2*i);` | array selector tests | **Experimental/TODO** — array dimension/fill declaration |
| `Int[10] arr1(2);` | tuple tests | Experimental/TODO |
| `Int[m(3)] h(3);` | README, test 0010 | **Experimental/TODO** — dimension expression |
| `Int[] arr1=3..9;` | array selector test | Standard/extension candidate |
| `Int[30000](i->i)` | lambda test | Experimental |
| `String[] nullArray; String[][] nullArray2 = [[[]],[["12","abc"]]];` | 0050 | **Experimental/TODO** — nested array literals (lowercase `string` is not a type; OD-28) |

### B.3 Class/type/inheritance/constructor-call syntax

| Observed syntax | Where observed | Proposed disposition |
|---|---|---|
| `type Complex(Double real,Double imag) { ... }` | README, tests | Standard candidate (primary constructor fields) |
| `type Clock(Int hours,Int minutes) { ... }` | 0028 | Standard candidate |
| `type RoundClock(Int[] hours,Int minutes) extends Clock() { ... }` | 0028 | Standard candidate (`extends`, optional `()`) |
| `type MyClass(Int a) : Object() { ... }` | IDE example | **Conflict/OD** — colon inheritance vs `extends` |
| `type DefaultComplex(...) : Complex { ... }` | 0048 | Conflict/OD |
| `type SpecialItem(const Int x,Int y,private Int z=f(12+x)) extends Item(a,b) { ... }` | 0050 | **Experimental/TODO** — parameter modifiers, default exprs, `extends` args |
| `type Toto(private Long a=3) extends Titi(a) { ... }` | fail 0042 comment | Experimental/TODO |
| `type Person(String firstName, String lastName, ...)` | 0049 | Standard candidate |
| `type test.ClassExample { ... }` / `type pck.A { ... }` | tuple/nulls tests | **Conflict/OD** — qualified type declaration names |
| `type A { Int x; B b; }` | README/tests | Core candidate |
| `constructor(Int a){ super(); }` | IDE example | Conflict/OD with `init` |
| `Object()`, `A a();`, `StringBuilder s('hello');`, `ArrayList();`, `HashMap();` | many tests/README | Standard candidate (constructor call shorthand) |
| `Person hammadi(...);` / `Person alia = copyOf(...)` | 0049 | Standard/experimental |
| `A a1=(1,(2,3));` tuple-to-class conversion | 0032 | Experimental/TODO |
| `Item i2=Item2(i);` structural cast/check | 0050 | Experimental/TODO |
| `Item a=SpecialItem(12,16);` | 0050 | Experimental/TODO |
| `Class x=ArrayList.class;` / `String.class` | switch tests | Standard candidate (class literal) |
| `Optional<String>`, `String?`, `String!` | todo features | **Conflict/OD** — nullability/optional types |
| `Map<Int,String>`, `List<Map<String,Object>>`, `Tuple<Int,Tuple<Int,Int>>`, `Map<(Double,Double),Complex>` | tests | Standard candidate generics + tuple type syntax |
| `fun Tuple<Int,Int> m() -> (1,2);` | tuple tests | Experimental/stdlib tuple literals/types |
| `var u=(1,2.0); u._1, u._2` | tuple tests | Experimental/stdlib |
| `Int[10]` / `Int[10][10]` / `Complex[rows][cols](...)` | tests/0048 | Experimental/TODO array allocation/type forms |
| `StringBuilder s=StringBuilder("");` | fail 0042 | Standard candidate shorthand |
| `Point p(3,4)` / `param p();` | constructor shorthand concept | Core candidate per discussion |

### B.4 Expressions, operators, literals

| Observed syntax | Where observed | Proposed disposition |
|---|---|---|
| `+ - * / %`, `++ --`, `+= -= *= /= %=`, `== != < <= > >=`, `&& || ! ~ & | ^` | throughout | Core candidates |
| `===`, `!==`, `<>` equality aliases | if test 0023 | **Conflict/OD** — strict/alias semantics |
| Chained comparisons `1<b<3>2`, `2<=x<4>1`, `0.2<x<0.3` | 0023, 0033, 0027 | **Experimental/TODO** — chained relational semantics |
| `|` and `,` as switch alternatives `case 2|3+1..6|10:` | 0026 | Standard/extension candidate (clause separator vs bitwise op ambiguity) |
| `..`, `..<`, `<..`, `<..<` ranges | 0020, 0027, 0034, 0048 | Standard/extension candidate (syntax needed) |
| Descending ranges `3..1`, `s[4..1]` | 0034, array selectors | Standard/extension candidate |
| Range with `$` bounds `s1[0..<$]`, `s[0..($−1)]` | 0022, 0034, 0049 | Experimental/extension |
| Range with `?` bounds `m[0..?]` | 0048 | **Experimental/TODO** |
| `$` special value in index/slice `s1[($/2+1)..$]` | 0022 | **Experimental/TODO** (current length/index placeholder) |
| `?` placeholder `m[?]`, `for(i=0;i<m[?].length;i++)` | 0048 | Experimental/TODO |
| Slice `arr[0..3]`, `arr2[3..5]=arr[1..5]`, `sb[0..4]=sb[8..13]` | array/string tests | Experimental/stdlb candidate |
| Predicate selector `arr2[(i)->i%2==0]=arr[1..4]` | array selector test | Experimental/TODO |
| `s[2..3]="hello"` / `s(2..3)="hello"` | fail 0042 | Experimental/TODO |
| `<=>` swap operator `m[0..?][1]<=>m[0..?][2]` | 0048 | Experimental/TODO |
| `?=` / `::=` / `=+` / `::` list/map operators (comments) | 0023 | Experimental/commented |
| Map `map += {15:"fifteen", 1:"one"};` | 0045 | Stdlib/extension candidate |
| Map literal `{15:"fifteen",1:"one"}`, `{x:1,{y:2,z:3}}` | 0045, todo features | Stdlib/extension candidate (object/map literal ambiguity) |
| List/object literals `[1,2,3]`, `[[1,2,3],...]`, `["name":"alia",...]`, `{name:"alia",...}` | 0042, 0049 | Experimental/TODO |
| Multi-dim array literal `[1,2,3,4 ; 1,2,3,4]` | 0048 | Experimental/TODO |
| Tuple literal `(1,2)`, `(1,(2,3))`, `(a*2,arr1[0..3],b*2)` | tuple tests/README | Experimental/stdlib |
| Named args `User(name = "Jack", age = 1)`, `jack.copy(age = 2)` | todo features | Stdlib/extension or standard candidate |
| Default parameters `fun copy(name: String = this.name, ...)` | todo features | Stdlib/extension candidate |
| Colon-typed parameters `name: String` | todo features | **Conflict/OD** with `Type name` |
| `values[0].length or 0` fallback operator `or` | 0048 | Experimental/TODO |
| `else` fallback in indexing `cached[(real,imag)] else if ...` | 0048 | Experimental/TODO |
| `with` update expression `hammadi with [name="alia",lastName,-age,-...]` | 0049 | Experimental/TODO |
| String multiplication `"*" * 3`, `"/\\" * 30` | 0022, 0030 | Stdlib/extension candidate |
| `func`/operator suffix literal `12.0î+3` / `Complex î` | 0028, README | **Experimental/TODO** — numeric/ imaginary suffix |
| `x²`, `real²+imag²`, superscripts, math unicode `√`, `∛`, `⁴`, `B₂` | README, 0048 | Experimental/math extension candidate |
| `sqrt`, `cos`, `sin` imported math functions | 0048, README | Stdlib/interop |
| `max(...)`, `.sum()`, `.length`, `.matches(...)` | tests/0048/0028 | Stdlib extension/interop |
| `static.varName`, `static.lineNumber`, `static.class`, `static.filePath`, `static.method`, `static.methodName`, `this:className` | todo features | **Experimental/TODO** — preprocessor/compiler context expressions |
| `this:log(...)`, `this:log.warn(...)`, implicit logger | todo features | Experimental/stdlb candidate (context/IoC helper) |
| `$compiler.caller.requireSamePackage();` | 0050 | Experimental/TODO — compiler context API |
| `this.println(...)` / `this(...)` / `super(...)` | IDE/test files | Core candidate (`this`/`super` calls) |
| `this==null | isEmpty()` nullable extension method body | 0046 | Experimental/TODO |
| `"yes am blank"!`, `println("yes am blank"!)` | 0046, tokenizer test 05 | **Experimental/TODO** — postfix `!` semantics |
| `null`, `true`, `false`, int/double/char/string literals | throughout | Core candidates |
| Single-quoted strings `'Hello'`, `'hello'`, `'ok'`, `'s'`, `'\0'` | tests 0003/0012/0022/0028/0038 | **Conflict/OD** — single quotes as string vs char |
| `$"values are x=$x, x+1=${x+1}"` string interpolation | 0029, tokenizer tests | Standard/extension candidate |
| `$"HH$WW.AA"` simple interpolation | tokenizer interpolation1 | Standard/extension candidate |
| `$"a${if{b\}}c.d"` nested/escaped interpolation | tokenizer interpolation2 | Experimental/TODO |
| `t"12:00"` temporal literal | 0028 | Stdlib/extension candidate |
| `p"[0-9]+"` regex literal, `.matches`, `~` match | 0028/0026/tests | Stdlib/extension candidate |
| `d"2012-12-10"` date literal | 0049 | Stdlib/extension candidate |
| `String s = (try? getCurrentUser())?.name ?? "Guest";` | todo features | **Experimental/TODO** |
| `Optional<String> n=try? foo();` / `String? n=try? foo();` | todo features | Experimental/TODO |
| `String! n="non null string"; n=nonnull s; Int n=0; n=nonnull s; n=try s;` | todo features | Experimental/TODO nullability operators |
| `a?.b?.c?.five`, `a?.b?.c?.s ?? "Hello"` | README, nulls test | Standard/extension candidate (null-safe + coalesce) |
| `a?b?c?five`, `a?b?c?s??"Hello"` (no-dot variant) | IDE example | **Conflict/OD** |
| `li?[0] is String s` | if test 0023 | **Experimental/TODO** — null-safe index |
| `a.?charAt(5)`, `o.?real`, `o.?("imag")`, `o.?("/"(c2))` | todo/0048 | Dynamic/reflective boundary candidate (§12.3) |
| `try Int("one")`, `try Int(str) catch 0`, `try Int("one") catch 1` | try test 0038 | Standard/extension candidate (try expression) |
| `try(c=connexion) Int("one") catch (IOException\|IllegalArgumentException x) 2 catch(RuntimeException) 3` | 0038, fail 0043 | Experimental/TODO — try-with-resource decl + multi-catch |
| `try (1) catch(Exception){}` / `try (1) catch(Exception)1;` / `try 1 catch 1;` | 0038 | Experimental/TODO |
| `Int y=0; try { y="one"; } catch(Exception e){...} finally {...}` | 0038 | Core/standard candidate (try statement) |
| `Int x=try(c=connexion) ... catch ...` assignment as declaration initializer | 0038 | Experimental/TODO |
| `cached[...] else` / `value or default` | 0048 | Experimental/TODO |
| Comparison `is`/`!is` with binding `a is String s`, `a !is String`, `is null`, `li[0] is Map<String,Object> m` | 0023/0026 | Standard/extension candidate |
| `in`/`!in` range/pattern tests `x in 0.1..<0.2`, `x !in 0.5<..<0.6`, `e0 !in ['+','-']` | 0027/0049 | Stdlib/extension candidate |
| `x as SomeType`, `x is Type` patterns | Features/README | Standard/extension candidate |
| Casts `(Double[][])[...]`, `Double[][] ([...])` | 0048 | Standard/extension candidate |
| `static` methods/fields access `Math.random`, `Executors.newFixedThreadPool`, `Arrays`, etc. | tests | Core Java interop |
| `Math.random` vs `Math.random()` | 0027 | Conflict/OD (field/method/property syntax) |
| `arr.length`, `list.size()`, `list.get(0)`, `map["Hello"]` | tests | Core Java interop |
| `a[0] = 1` array/collection index assignment | tests | Standard candidate |
| `iarray1[1..3]=iarray2[3..5]` array slice assignment | 0028 | Experimental/TODO |
| `c += 3*î`, `Complex c(3); c=8+3;` implicit conversion/operators | 0048 | Experimental/TODO |
| `Int(str)` conversion syntax (target spelling; legacy `int(str)`) | 0038 | Experimental/stdlb candidate |
| Lowercase `bool`/`string`/`object`/`int`/`long`/`double` aliases | README/HadraLanguage keywords | **Removed (OD-28)** — only `Bool`, `String`, `Object`, `Int`, `Long`, `Double`… exist; `decimal`, `bigint`, etc. remain stdlib candidates (capitalised) |

### B.5 Statements and control constructs

| Observed syntax | Where observed | Proposed disposition |
|---|---|---|
| `if (cond) stmt else stmt` / `else if` | throughout | Standard/prelude candidate |
| `if (cond) expr else expr` expression form | 0028, README, tests | Standard/prelude candidate |
| `if cond ...` no parens (commented/exec examples) | README/exec comment | **Decided** — both accepted (HL-GRAMMAR §5.5 split rule; DECISIONS 7.7) |
| `while (cond) stmt` | 0024, tests | Standard/prelude candidate |
| `for (i=3; i<3; i++) { ... }` | 0025 | Standard/prelude candidate |
| `for (init; cond; update)` with multiple vars/updates `for(i=0,j=0;...)` | 0025 | Standard/prelude candidate |
| `for (i : 1..3) stmt` / `for (j:1..3)` | 0025, 0045 | Standard/prelude candidate (colon iteration) |
| `for (e : map) stmt` | 0045 | Standard/prelude candidate |
| `for (e in elements)` / `for (x in list)` | 0049, todo features | **Conflict/OD** — `:` vs `in` iteration |
| `for (i:1..2, j:4..3; i<j)` multiple range iterators/condition | 0025 | Experimental/TODO |
| `for ((i,j):(1..2,4..3))` tuple iteration | 0025 | Experimental/TODO |
| `for ((i,j)=(0,0); i<3; i++)` | commented 0025 | Experimental/TODO |
| `for (; ; ) { break; }` | 0025 | Standard candidate |
| `for (elem in elements)` + arrow lambda body `for(...){...}` | 0049 | Experimental |
| `for (e <- names) yield e.capitalize` | commented 0025 | **Experimental/TODO** — comprehension/arrow syntax |
| list comprehension `[x*2 | x <- [1..10], x*2 >= 12]` | fail 0042 comment/README | Experimental/TODO |
| `switch (expr) { case ...: ... default: ... }` | 0026 | Standard/prelude candidate |
| switch without parens `switch x { ... }` | 0027, 0049 | Standard/prelude candidate |
| `switch (y = x * 2) { ... }` assignment selector | 0026 | Standard/extension candidate |
| `switch` selector binding `switch(elem y)`, `switch(x)`? | 0049 | Experimental/TODO |
| `case value:` / `case A|B:` / `case range` | 0026 | Standard/extension candidate |
| `case p"regex"`, `case Type:` class/type switch | 0026 | Experimental/stdlib candidate |
| `type body` switch case `case Integer: 1;` in expression | 0027 | Experimental (`case Type:` without `is`) |
| `is Type var:` / `is Type var -> ...` switch clauses | 0027/0049 | Experimental/standard candidate |
| Guarded switch clauses `if x < 0.1 : 1;`, `if x in ...`, `if x !in ...`, `if 0.2<x<0.3 : 4` | 0027 | **Experimental/TODO** |
| `switch` expression `Int r = switch x { ... };` | 0027 | Standard/extension candidate |
| Arrow switch cases `is String a -> { ... }`, `=>` alternatives, `else :` / `else die` | 0049 | Experimental/TODO |
| Switch fallthrough/break semantics; blocks after `case` | 0026/0027 | Need normative semantics (no fallthrough? block? OD) |
| `try { ... } catch (...) { ... } finally { ... }` | 0038 | Standard/prelude candidate |
| `try (decl) expr catch ...` / `try (decl) { ... }` resource form | 0038 | Experimental/TODO |
| Multi-catch `catch(IOException\|IllegalArgumentException x)` | 0038 | Standard/stdlib candidate |
| Catch shorthand `catch(Exception)1;` / `catch 1;` | 0038 | Experimental/TODO |
| `throw`, `return`, `break`, `continue` | tests/todo/README | Standard/prelude candidates |
| `return this;`, `return (this/value,this%value)` | tests | Standard/tuple candidate |
| `yield x+2;` | commented 0025 | Experimental/TODO |
| `break "toto:titi#2"` | IDE example | Experimental/TODO |
| `yield`/`return` inside lambdas/blocks | tests | Experimental/TODO |

### B.6 Collections, tuples, arrays, ranges, maps

| Observed syntax | Where observed | Proposed disposition |
|---|---|---|
| `Int a; Double b; (a,b)=u;` tuple destructuring assignment | 0021 | Experimental/stdlib |
| `var (f,g)=n(); var (v1,(v2,v3))=p();` nested tuple destructuring | 0013 | Experimental/stdlib |
| `(a,arr2[2..5],b)=x;` tuple with slice assign | 0021 | Experimental/TODO |
| `Int[10] arr((i)->2*i);` array fill constructor | 0020 | Experimental/TODO |
| `Int[10] arr1(2);` array fill constant | 0021 | Experimental/TODO |
| `Int[10] arr1(2); Int[] arr2 = ...` mixed array type syntax | tests | Conflict/OD |
| `Int[]` / `Int[][]` / `Char[]` / `String[x[0]][2]` | tests | **Conflict/OD** — Java array syntax vs `Int[10]` |
| `arr[0..3]` / `arr[3..9]` slicing | tests | Stdlib/extension candidate |
| `$` and `?` index placeholders | 0022/0048 | Experimental/TODO |
| `list.add(...)`, `map["key"]`, `sets`, `List<Runnable> tasks();` | 0039 | Standard/Java interop |
| `Map<Int,String> map; map={15:"fifteen",1:"one"}; map+={...};` | 0045 | Experimental/stdlb candidate |
| `List<Map<String,Object>> list=ArrayList();` | 0023 | Standard/Java interop |
| `var x = (a*2, arr1[0..3], b*2);` | 0021 | Experimental |
| `Complex z=12.0î+3;` | 0028 | Experimental/TODO |
| `Int[] arr1=3..9;` range assignment to array | 0020 | Stdlib/extension candidate |
| `t"..."`, `p"..."`, `d"..."`, `$"..."` literals | tests | Stdlib/extension candidates |

### B.7 Functions/closures/lambdas/interop

| Observed syntax | Where observed | Proposed disposition |
|---|---|---|
| `(i) -> 2*i`, `i -> i+1`, `t -> t*2` expression lambdas | tests/README | Standard/prelude candidate |
| `() -> sum(arr, ...)` block/statement lambdas | 0039 | Standard/prelude candidate |
| `(x) -> switch(x) ...` lambda with construct body | 0049 | Experimental/TODO |
| `(i,j)->if(i==j) 1 else 0` lambda returning if expression | 0048 | Standard candidate |
| `((i)->i%2==0)` predicate lambda | 0020 | Standard candidate |
| `list.forEach(v -> println(...))` | tests? | Standard/Java interop |
| Method references? `names.map(e::capitalize)` | commented 0025 | Experimental/TODO |
| `a::b` / `::` operator (comments) | 0025, 0045? | Experimental/TODO |
| `exec("fun Int fact...");` | testGenerateJava comment | Experimental/TODO (compile/run code string) |
| `println`, `print`, `printf`, `readln`, `readInt`, etc. | HDefaults/runtime | Standard/stdlib candidates |
| `String`, `ArrayList`, `HashMap`, `Executors`, `AtomicInteger`, `FileInputStream`, `URL`, `Path`, `Pattern`, `Math`, `Scanner`, etc. | tests/README | Java interop |
| `new`? | mostly absent | **Conflict/OD** — constructor shorthand vs explicit `new` |

### B.8 Special/experimental DSL/parser constructs

| Observed syntax | Where observed | Proposed disposition |
|---|---|---|
| `type Complex(Double real,Double imag)` with `contructor` typo in README | README | Typo/legacy — ignore typo, keep concept |
| `Complex î=Complex(0,1);` global special field | README | Experimental |
| `uplet` terminology | doc Features | Legacy naming; now tuple |
| `Tuple<...>` fields `_1`, `_2` | README/tests | Experimental/stdlib |
| `JSON`/`TSON` matrix manipulation features | Features.md | Stdlib/optional extension |
| `switch` regex patterns `p"..."`, `~` match operator | tests | Stdlib/extension candidate |
| `Class x=String.class; switch(x){ case Integer: ... }` | 0027/0026 | Experimental/TODO |
| `static` compiler context (`static.*`, `this:className`, `$compiler.*`) | todo/0050 | Experimental/TODO |
| `this:log`, implicit logger | todo features | Experimental/stdlib/IoC candidate |
| `implicit` constructor/staticmethod | 0048 | Experimental/TODO |
| `package` interpolation `$"commons-lang:commons-lang#${commonVersion}"` | tests | Experimental/TODO |
| `import ... for test/compile/optional build` | IDE example | Experimental/TODO |
| `nonnull`, `try?`, `?`, `!` nullable modifiers | todo features | Experimental/TODO |
| `operator` overloads / math Unicode / superscript powers | README/0048 | Stdlib/extension/math pack candidate |
| `set`/`get` properties | 0048/Features | Experimental/stdlb candidate |
| `with` updates / object patch syntax | 0049 | Experimental/TODO |
| Reflection unchecked `o.?...` | todo/0048 | Dynamic boundary candidate (§12.3) |
| `$compiler.caller.requireSamePackage()` | 0050 | Experimental/security/contracts |
| `break` inside package dependency block | IDE example | Experimental/TODO |
| `from haskel :: ...` / raw non-HL text in fail tests | fail 0042/cool_features | Not syntax; malformed/DSL examples |
| `Float x=3;` shadowing in nested block (fail) | fail 0040 | Semantics test — scoping rules |
| `Object hello=null; Int i=hello;` implicit narrowing (fail) | fail 0011 | Semantics test — no implicit Object→Int |
| duplicate vars/params/public conflicts | fail 0016–0018 | Semantics tests |
| infinite recursive inference `var h=m(); fun m()->h;` | fail 0009 | Semantics diagnostic requirement |
| duplicate catch ordering `IOException|RuntimeException` then `IllegalArgumentException` | fail 0043 | Semantics diagnostic requirement |
| `static final type`, `static ->`, `const` etc. | tests | Conflict/OD modifier/annotation model |
| `type A = Type|Type` alias | 0049 | Decided (OD-27); legacy `class A is Type|Type` |
| `1î+2` / imaginary suffix `î` | README | Experimental/math extension |
| `A⁴`, `B₂`, `√`, `∛` unicode operators/superscripts/subscripts | README/Features | Standard operator extension candidate (D5) |
| `[1,2,3 ; 4,5,6]` matrix literal with `;` row separators | 0048/README | Experimental/TSON extension |
| `x²` superscript exponent translation | README/0048 | Experimental/math extension |
| `print("The %(foo)s ..." % {...})`| Features.md | Stdlib extension/TODO |
| `new Employee {Name="John"}`-style object initializer | Features.md | Stdlib/extension/TODO |
| `??=`, `a,b,*rest = range(10)`, `as SomeType` | Features.md | Stdlib/syntax extension candidates/TODO |
| `constraints`, `struct`, `record`, `native`, `synchronized`, `volatile`, `transient`, `strictfp` keywords | HadraLanguage keyword list | **Conflict/OD** — reserved vs extension-defined |
| `def` synonym for `fun` (comment) | test 0005 comment | Legacy/experimental |

### B.9 Syntax conflicts and open questions surfaced by the inventory

In addition to §22, the inventory exposes these concrete conflicts that MUST be
resolved explicitly in the spec:

1. **Inheritance:** `extends Base()` vs `: Base()` vs `type A = B` (alias, not inheritance).
2. **Constructor keyword:** `init` vs `constructor` vs primary parameter list.
3. **Function body arrow:** `->` vs `=`; omitted return type; implicit `void`.
4. **Function/construct modifiers:** keyword modifiers vs annotations vs `@(...)`.
5. **Quotes:** single-quoted strings vs chars (`'hello'` vs `'\n'`).
6. **Iteration:** `for (x : iterable)` vs `for (x in iterable)` vs C-style.
7. **Iteration destructuring:** `for ((i,j):(...))` and multiple range iterators.
8. **Array syntax:** Java `Int[]` vs dimension-in-type `Int[10]`; array literals
   `[]`, `[[...]]`, `{...}`, `;` matrix rows.
9. **Switch:** `case` vs `is` clauses; colon vs arrow; block vs expression;
   `case Type:` vs `case is Type var:`; guards `if ...`; alternatives `|`/`,`;
   fallthrough/break semantics.
10. **Nullability/dynamic variants:** `?.` vs `?` chains; `?[`; `??`; `try?`;
    `String?`, `String!`, `nonnull`; `.?` unchecked calls vs nullable access.
11. **Package/module syntax:** Java-like package vs `group:artifact#version`
    vs block bodies vs dependency imports with `for scope`.
12. **Tuple/object/collection literals:** `(a,b)`, `{k:v}`, `{x:1,{y:2}}`,
    `[a,b]`, named args, `with` updates, `Item i2=Item2(i)`.
13. **Operators:** `or`/`else` fallback operators, `<=>` swap, chained
    comparisons, `%` string formatting, `!` postfix, `|` alternative separator
    vs bitwise operator, `**` import wildcard vs power operator.
14. **Parser literals:** `p"..."` regex, `t"..."` temporal, `d"..."` date,
    `$"..."` interpolation, `î` suffix, unicode superscripts.
15. **Preprocessor/caller context:** `static.*`, `this:className`, `$compiler.*`,
    `this:log`.
16. **Property syntax:** `set name { ... }`, `get`, methods without parentheses,
    `.length` vs `.length()`.

Each resolved form should be classified as **kernel**, **standard prelude**,
**stdlib**, or **optional syntax extension**, with conformance tests.

### B.10 Additional documented forms from README and Features.md

These appeared in the top-level README or `doc/v1.0.0/Features.md` and are
recorded separately for completeness:

- **One-file project example:** `package my-appcom.com.mycompany:my-app#1.0 { import package junit:junit#5.0 for test; }` — package/module scope with dependency import.
- **Imaginary arithmetic:** `var a=1î+2; var b=1î+2; println(a+b);` — imaginary numeric suffix/operator.
- **Tuple swap:** `(a,b)=(b,a);`
- **Generator expression:** `String[] t=(for i:[1..10] String(i*2));`
- **Try conversion:** `Int x=try Int(t[0]);`
- **Complex example:** `Complex î=Complex(0,1);` and `type Complex(Double real,Double imag){ contructor(Double)->this(value,0); fun abs -> sqrt(real²+imag²); ... }` (README contains the `contructor` typo; normalize to constructor/init and return-type-inference/`value` questions).
- **Expression-bodied function without explicit return type:** `fun abs -> ...` and `fun m(Int x) -> x+1`.
- **Class/type extension semantics mentioned in Features.md:** enums, `extends`, `implements?`, `properties/getters/setters`, object initialization `new Employee {Name="John Smith", StartDate=DateTime.Now()}`, `as SomeType`, `??=`, tuple/rest destructuring `a, b, *rest = range(10)`, string formatting `print("The %(foo)s is %(bar)i." % {"foo": "answer", "bar": 42})`, arbitrary-size integers, and `for/while yield` (marked WONT DO in Features.md).
- **Reference-style operations mentioned in Features.md:** `a[0..2]=s[3..1]` reversed slice assignment, `StringBuilder s('hello');`, `s[0..2]=s[3..1];` and `(a,b)=(b,a);`.
- **Reserved/future words from the tokenizer/compiler:** `struct`, `const`, `is`, `super`, `this`, `constructor`, `operator`, `record`, `instanceof`, `native`, `synchronized`, `yield`, `_`, `it`, `fun`, `implicit`, `def`, `ref`, `ptr`, `unsafe`, `init`. The tokenizer's lowercase type words (`bool`, `string`, `object`, `decimal`, `bigint`, `bigdecimal`, `date`, `time`, `datetime`, `int8…int128`, `uint8…uint128`, `uint`, `ulong`) are **not** keywords under D14/OD-28: they become capitalised prelude types (`Bool`, `String`, `Object`, `Decimal`, `BigInt`, `BigDecimal`, `Date`, `Time`, `DateTime`, `Int8…Int128`, `UInt8…UInt128`, …). `class` is no longer a keyword under D13/OD-27. This list must be reconciled with D3/D4 (minimal kernel, constructs/annotations defined by extensions) rather than assumed to be permanent kernel keywords.

---

## Appendix D — Material salvaged from the legacy book (`hadra-lang-book.tex`)

The old LaTeX book (Tufte style, `doc/ebook/latex`) was removed as stale; a new
one will be written later. Before removal its content was compared with this
spec and the sibling documents (`HL-CLI`, `HL-MODULES-DESIGN`, `HL-GRAMMAR`,
`HL-DIALECT-V1-DECISIONS`, `TODO`). Examples below use the target spelling
(D13/D14).

### D.1 Already covered (dropped without loss)

Goals/feature list and Hello World (§1, README); single-file projects, packages,
`group:artifact#version`, dependencies with scope (`HL-MODULES-DESIGN`);
`hl` command line, run/build/jar (`HL-CLI`); interpolation, pattern and
temporal literals (§5); `==` null-safe equals vs `===` identity (GRAMMAR,
DECISIONS); `?.` / `.?` unchecked access, `??=` (§12.3, B); tuples,
destructuring, array fill/slices, range (B); `try`/`catch`, multi-catch, catch
as expression, unchecked exceptions (DECISIONS); `for`, multi-iterator, filters,
`for` expressions (§9.7, OD-23); extension functions and constructors,
operator declarations (B, SYNTAX-PACKS); lenient conversion `T?` (§13);
builders `c.{real=0; imag=5}` (GRAMMAR); NetBeans/IDE notes (MODULES §9, `nlsp`).

### D.2 Not in the spec: assessed

| Item in the book | Verdict | Where / action |
|---|---|---|
| **Properties**: `Double real { get; set; }`, custom `get { … }`/`set { … }` with `value`, typed setters `set(Int)`/`set(String s)`, property initial value `init -> 1` (a property initializer, not a constructor), computed `Double abs { get -> sqrt(…) }`, expression property `Double absSquare -> abs*abs` | **Included as proposal** | OD-30, §12.9: a plain `var` is a property; computed/custom accessors; raw field via `.!x`. Typed setters vs conversions still open. |
| **Default visibility is public; no package-private.** Primary-constructor parameters become public fields, the constructor is always public, `private Double imag` narrows a field | **Partly resolved** | OD-31: plain `var` members become properties with accessors, so no raw public fields. Still open: default visibility of types/functions, package-private (Java interop, D4). |
| **Conversion strategies**: cast-first, factory-first, new-first order; `(Apple?)f`, `Apple?(f)` lenient forms | **Partly resolved** | §12.8: `T(args)` = constructors plus imported factories (factory wins); `@implicit` factories/constructors are the declared conversions. Ordering/cost among competing candidates stays in OD-12. |
| **Numeric literal suffixes**: `L` Long, `b` Byte, `S` Short, `B` BigInt, `f` Float, `d` Double, `D` BigDecimal; `0b…`, `0x…`, octal `020`, `_` separators | **Deferred to TSON** | Do not invent a suffix set: adopt TSON's number-literal syntax (`12_s64`, `12_sN`, `0o755`, `4i`, unit suffixes), see D.4. The legacy single-letter set (`L b S B f d D`) and octal `020` are dropped. |
| Origin: language born as the scripting language of the *Hadrumaths* algebra library, hence operator overloading, implicit conversion, Unicode operators | **Include** (one line) | Provenance sentence added to §1 background. |
| Optional-call member operator `p?address?street` (single `?` between members) | **Exclude** | Superseded by `?.` (DECISIONS 7.4). |
| Keywords `def`, `constructor`, `implements`/`instanceof`/`throws` struck out | **Exclude** | Superseded by `fun`, `fun this(…)`, §22 reserved-word reconciliation. |
| `class`, lowercase primitives (`int`, `double`, …) in all examples | **Exclude** | Superseded by D13/D14. |
| Install via `nuts 0.7.0`, Java 8, `nuts -y install hl` | **Exclude** | Stale versions; baseline is OD-18; CLI is `HL-CLI`. |
| Future features: JS/TS transpiler (JSweet), C (j2c), native (GraalVM), language server | **Roadmap only** | Backends are already open via the target layer (`--c/--cpp/--cs` flags in CLI); an LSP exists as `nlsp`. GraalVM native and JS/TS go to the roadmap of the new book. |
| Empty/`TODO` chapters (lambda, annotations, apply `()`, indexed `[]`, standard library, Java integration, IDE chapters) | **Exclude** | No content to keep. |
| Tufte/listings/syntax-package LaTeX scaffolding, `HadraLang` listings language definition | **Exclude** | Re-create with the new book (consider generating listings from the spec examples). |

### D.4 Numeric literals: what TSON offers (`nuts/documentation/specifications/tson.md` §1.2)

| TSON form | Meaning | Candidate HL type |
|---|---|---|
| `42`, `3.14`, `1e6`, `1_000` style digits, `.25`, `1.` | untyped int / float | `Int` / `Double` (by context, §12.6) |
| `0xFF`, `0b1010`, `0o755` | hex, binary, **octal with `0o`** | same; no bare `020` |
| `12_s8`, `_s16`, `_s32`, `_s64` (underscore optional: `12s64`) | signed N-bit | `Byte`, `Short`, `Int`, `Long` |
| `12_u8 … _u64` | unsigned N-bit | `UInt8…UInt64` (value types; the JVM has none, OD-28) |
| `12_sN`, `12.0_sN` | arbitrary precision | `BigInt`, `BigDecimal` |
| `1.2_f64` / `_f32` | float width | `Double`, `Float` (TSON text also says `s64` for doubles: inconsistency to settle) |
| `4i`, `3+4i` | imaginary / complex (bonded without spaces) | matches HL's `1î` use; `î` is a letter suffix |
| `100ms`, `50%`, `100Ω`, `1.2_f64_GHz` | free unit suffix (letters, `%`, `_`; **no digits**) | extension-registered literal suffix (GRAMMAR `NumSuffixLit`) |
| `0max_s8`, `0min_s16`, `0pinf_f64`, `0nan_f64` | typed constants | `Int8.MAX`-style constants or literals |

Consequences if HL adopts this: one lexer rule shared with TSON (round-trip with
`nlsp-tson`, TSON configs inside `module.hl`); Java's `L`/`f`/`d` suffixes
disappear; TSON stays semantically neutral, so HL (not the lexer) maps
`_s64` → `Long`. Open: keep Java `L`/`f` as aliases for Java users? (Proposal:
no, one spelling.)

### D.3 Open decisions created from the book

Added to §22: **OD-30** (property syntax), **OD-31** (default visibility), **OD-32** (constructors and
factories, decided) and, from the same review, **OD-33** (imports/exports), **OD-34** (Java modules).

