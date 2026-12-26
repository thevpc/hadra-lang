# HadraLang: features to support

**Status tags:** `[DECIDED]` is a settled requirement. `[PROPOSED]` is a suggested design: flag conflicts with the existing grammar before implementing. All syntax below is a target and may not exist yet.

## Instructions for the agent

- Read the current grammar, compiler and examples in `thevpc/hadra-lang` first.
- Report what already exists, then give a plan. Implement one phase at a time, with tests.
- Reuse existing range, tuple, lambda and operator-overloading features.
- Don't silently change the meaning of existing programs.

## 1. Overridable control structures `[DECIDED]`

`if`, `for`, `while` and `switch` can be overridden.

`[PROPOSED]` implementation:

- Resolve statically to a method protocol (`for` → `forEach`, `map`, emitter form).
- Conditions and branches are lazy, and declared so in the signature.
- `break`, `continue` and `return` keep their normal meaning inside overridden bodies.
- Mutable captured locals keep working in the generated Java.
- Overrides are explicitly imported and lexically scoped.

## 2. `for` as an expression and `yield`

```
x = for i:[1..10] String(i*2)      // map
for i:src print(i)                 // forEach

x = for i:a {
    for j:b { yield i*j }          // flat
}
```

- `[DECIDED]` `yield` is retained.
- `[PROPOSED]` A used value means `map`; a discarded value means `forEach`. An explicit `void` return type means `forEach`. An inferred result position means `map`.
- `[PROPOSED]` `yield` targets the nearest enclosing `for` whose value is used; otherwise it is a compile error.
- `[PROPOSED]` A body uses either `yield` or its last expression, never both.
- `[PROPOSED]` `yield x` emits one element, `yield *xs` splices a collection.
- `[PROPOSED]` `break` keeps what was already emitted. `yield` cannot cross a lambda.
- `[PROPOSED]` `for i:a for j:b e` is nested; `for i:a, j:b e` is flat.
- `[PROPOSED]` A custom `for` opts in to `yield` through an emitter parameter.

## 3. Quantifiers: sum, product, integral, etc.

`[DECIDED]` One syntax with from/to bounds, conditions and an expression, usable for sum, integration and similar operators.

`[PROPOSED]` form:

```
op([type] var : domain [if condition] [, ...]) -> expression
```

```
∑(i : 1..n) -> i²
∑(i : 1..n if i % 2 == 0) -> 1.0/i
∏(k : 1..n) -> k
∑(i : 1..n, j : i..n if gcd(i,j) == 1) -> 1.0/(i*j)
∫(x : 0.0..π) -> sin(x)
∫(x : 0.0..1.0, y : 0.0..x) -> x*y
max(t : 0..<len) -> signal[t]
∀(i : 0..<len-1) -> a[i] <= a[i+1]
```

ASCII aliases: `sum`, `prod`, `integral`, `forall`, `exists`.

Rules:

- `domain` is any expression: a range (`a..b`, `a..<b`), a stepped range, or a collection.
- `by` is an overloadable operator on ranges, giving a stepped range: `n..1 by -1`. It binds looser than `..` and arithmetic, so `0..n-1 by 2` is `(0..(n-1)) by 2`. It works everywhere ranges do, including `for`.
- In loops and quantifiers the default step is 1, so `n..1` is empty when `n > 1`; descending needs `by -1`. A step pointing away from `to` gives an empty range; a zero step is an error.
- `double` ranges need `by` to be iterated. Compute `from + k*step` from an integer `k` to avoid accumulated error.
- Integration accepts an interval, not a stepped range, so `by` there is a type error.
- The variable type comes from the range unless declared (`∑(long i : 1..n)`). The result type follows the body: use `BigInteger(i)` for big products. An `int` body assigned to a `BigInteger` is a compile error.
- Open question: slicing such as `s[3..1]` reads a reversed range as descending. Keep that specific to slicing, or align it with the rule above.
- A binder is visible in its own condition, in later binders and in the body.
- Multiple binders nest left to right.
- The body extends as far as possible: `∑(i:1..n) -> i+1` sums `i+1`.
- Empty discrete domain: sum 0, product 1, `∀` true, `∃` false; `max` of nothing is an error.
- **A range is a value holding its bounds, never pre-expanded.** So `∫(x : b..a)` equals `-∫(x : a..b)`.
- A condition in an integral means the integrand is zero where it is false. Numerical quadrature loses accuracy at such jumps, so prefer variable bounds.
- Options go after `;`: `∫(x : 0.0..∞; tol = 1e-9) -> exp(-x)`.

Extensibility:

- Quantifiers are library-defined, not hardcoded keywords. Each declares which domain types it accepts, and receives the domain, condition and body.
- A library may request the body as an expression tree instead of an opaque lambda, to allow symbolic integration and simplification.

## 4. Candidate constructs `[PROPOSED, not yet selected]`

Do not implement these without confirmation.

| Construct | Purpose |
|---|---|
| `for ... yield` over non-collections | Futures, Option, parsers, transactions |
| Overridable `try`/`catch`/`finally` | Retry, circuit breaker |
| `using (r = ...)` | Resources, locks |
| `await` / `async` | Custom schedulers |
| Pattern extractors in `case` | Regexes, shapes, ASTs |
| Trailing blocks with receiver | Builders |
| Tagged strings | SQL, regex, LaTeX |
| Literal suffixes (`10ms`, `2.4GHz`) | Units |
| Pipeline `\|>` | Data flows |
| `by` delegation | Lazy or observable variables |
| Query syntax | Collections, databases |
| `unless`, `guard`, `defer` | Flow clarity |

## 5. Suggested phases

1. Protocol for overridable `if`/`for`/`while`/`switch`.
2. `for` expressions and `yield`.
3. Quantifiers: discrete (`sum`, `prod`), then logical and `min`/`max`, then numerical integration.
4. Expression-tree bodies and symbolic support.

## 6. Modules, workspaces and Maven interop `[DECIDED]`

Design: [HL-MODULES-DESIGN.md](HL-MODULES-DESIGN.md) (D1 to D34), grammar HL-GRAMMAR.md §2.3, CLI [HL-CLI.md](HL-CLI.md). The compiler today implements `package g:a#v` and `import package` (see STATUS.md); nothing parses `def module` yet. Implement one phase at a time, with tests, keeping the old forms working with a deprecation warning.

1. **Header parsing.** `def module "g:a#v" { deps { … } }` as a kernel header construct before extensions load, with the lexing of `=`, `?=` and `!` (needs the Jeep review). Single-file project builds with it; `package g:a#v` still accepted. Code pointers (current compiler, `hadra-build-tool`): operators are declared in `core/HadraLanguage.java` (assignment operators at the `PRECEDENCE_1` line next to `??=`, where `?=` is added); `package` and `import` are hard-coded keywords there, and the project header is read through `core/HProject.java` and `stages/HStage03Indexer.java`.
2. **Folder-derived packages.** Package from the folder; absolute qualified names; explicit `package a.b;` wins; info-level log on mismatch.
3. **Per-file deps and conflicts.** Union of deps over the files of a module, test scope from `src/test/hl`, `for runtime|provided|test|optional`, `without`, classifier and `?packaging=pom`; direct conflicts are errors, transitive ones follow Maven nearest-wins; `hl deps`.
4. **Workspaces.** `modules { … }` with paths, NGlob patterns and `!` exclusions, stable order, reactor ownership rules, root discovery by walking up; `hl build --module`.
5. **Props and versions.** `props`, `versions` (BOM imports), `=` and `?=`, precedence, `module.*` / `caller.*` / reserved `hl.*`, `${}` expansion with `\${`.
6. **Repositories.** `repositories` block with `@id`, `@releases`, `@snapshots`, `@publish`, `!` exclusions, flow from the caller; then `@groups` (descendants, longest claim wins, exclusive).
7. **Outputs.** `target/sbom.json` (CycloneDX), `META-INF/hl/module.tson`, per-module jars.
8. **Maven.** `hl sync-maven` and `hl check-maven`: poms, `info` mapping, `maven` block merge and flow, plugin and Surefire versions, `@groups` allowlists (`hl.maven.resolver`); verify the `.mvn/maven.config` properties.
9. **CLI.** Subcommands `new`, `build`, `run`, `test`, `clean`, `deps`, `check`, `publish`, with the legacy flag form mapped (HL-CLI.md §7).
10. **Later.** `info`/`publish` details, unquoted coordinates, JSON schemas, exports and `private` deps together.

## 7. Reified type parameters (runtime type arguments) `[PROPOSED]`

Goal: a signature's type arguments are not erased at run time where the code asks for it. Today `[DECIDED]` §7.16 of [HL-DIALECT-V1-DECISIONS.md](HL-DIALECT-V1-DECISIONS.md) keeps them at compile time and in metadata (overloads on `List<Int>` vs `List<Long>`, `@HlSignature`), and §8 gives templates (one class per instantiation, static arguments only). Neither tells a *running* object or function what `T` is. Do not implement anything here without confirmation of the open points in 7.8.

### 7.1 Principles

- **Opt-in per parameter, never global.** Erased generics stay the default, so Java parity and interop are unchanged (D8).
- **Declaration decides, call site is unchanged.** `Vec<String, Int!>` reads the same whether a parameter is erased, static (`\G`, §8.7) or reified.
- **A token is a value.** It is passed like a contextual parameter (SPEC §14), so resolution is deterministic and diagnosable.
- **Unknown is a first-class answer.** A missing token means "unknown", exactly as a Java type has unknown nullability under `@nullsafety`. Nothing is silently guessed.
- **Cost is declared and verifiable** (D7, SPEC §13.4, §15): a reified parameter has a cost class, and a hot path can forbid it.

### 7.2 Three kinds of type parameter

| Kind | Declared | Runtime | Per-instance cost | Needs concrete argument |
|---|---|---|---|---|
| erased | `<T>` | none | none | no |
| static | `<\G>`, `@static G` | one class per instantiation (§8) | none | yes (§8.1.2) |
| **reified** | `<@reified R>` (spelling open) | token passed to the function or stored in the object | one reference per object, classes only | no: a token can be passed down at run time |

`@reified` on a template parameter is a conflict (static already implies knowledge). Marking is per parameter, like §8.7.

### 7.3 The token

- `HType`: immutable, interned, built from the canonical HL signature that §7.16 already hashes (nullability included: `List<Int?>` ≠ `List<Int!>`).
- Equality is identity after interning. `isSubtypeOf` honours variance and wildcards (`? : Number`).
- Interning is class-loader aware (weak keys) so tokens never pin classes. Serialised form is the canonical string, never the object.
- Call-site tokens for concrete arguments are `static final` constants of the call-site class. Tokens built from another token (`List<R>` when `R` is a reified parameter) are cached on the parent token.

### 7.4 Phases

**Phase 1: reified parameters on functions** (cheapest, no per-instance cost).
- `fun <@reified T> parse(String s): T`, usable inside the body as `T.class`, `new T()` (when constructible), `x is T`, `x as T`, `T[]`, and as an argument to another reified function.
- Lowering: inline when the call can be inlined (`@inline`), otherwise a hidden synthetic parameter, so it also works on virtual and interface methods. The token is part of the §7.16 canonical signature, so mangling stays order-independent and overrides carry it.
- Call site: the token comes from the **static type at the call site**. It is therefore available for *any* argument, including Java objects: `fun <@reified T> sum(List<T> l)` called with a Java `ArrayList<Int>` receives `Int`. This is what makes `List<T>` work without changing `List`. It fails only when the static type itself is erased and unreified in the caller (see 7.5).
- Java callers get a generated overload that takes the token (or a `Class<?>`/`java.lang.reflect.Type`) explicitly.
- Tests: `parse<Int>` vs `parse<Long>`; reified call through an interface and an override; reified function called from non-reified generic code (must produce "unknown" or a diagnostic, per pragma); Java caller with explicit token; `@HlSignature` unchanged for non-reified members.

**Phase 2: `HType` runtime and `is`/`as`/`#`**
- `x is List<Int>`, `x as List<Int>`, `case is List<Int> l`, and `a.#foo(x)` (§7.16) resolve clash groups by tokens when the arguments carry them.
- A value carries a token only if its class is reified (Phase 3) or it is an HL literal or collection (Phase 4). Otherwise the check is **unchecked** (7.5).
- Tests: runtime dispatch between `sum(List<Int>)` and `sum(List<Long>)`; empty list; mixed list; token equality across class loaders.

**Phase 3: reified parameters on classes**
- `class Box<@reified R>`: `new Box<String>()` passes a token to the constructor, stored in a hidden field (excluded from `equals`, `hashCode` and `toString`). Subclass chains pass the token up the constructor chain (`Box<R> : Base<R>`).
- Free baseline, no token field: `class StringList : List<String>` already has `String` in its class-file `Signature`, so reflection can answer for concrete subclasses and anonymous classes. Phase 3 only needs to cover generic instances.
- A compiler-generated subclass per concrete instantiation (the `TypeToken` trick) is an alternative with no per-object cost but no support for tokens computed at run time. Evaluate against the field before choosing (7.8).
- Constructors cannot be renamed (§7.16), so the token is a trailing synthetic parameter, like `$HlNull`. Java callers get a factory or an explicit-token constructor.
- Tests: field excluded from `equals`; copy, clone and deserialisation (token must be restored from the canonical string or be "unknown"); subclass chain; Java construction.

**Phase 4: standard library**
- `net.hl.lang` collections and `[1,2,3]`, maps and tuple literals are reified, so HL-to-HL code gets exact element types by default. Java collections stay unreified.
- Cost classes recorded (SPEC §13.4): `token-field`, `hidden-param`, `inline`. `@noReifyCost` fails compilation when a hot path would pay one (SPEC §15).

### 7.5 Existing types such as `List<T>` and Java objects

A Java `List` cannot gain a token field, and an `ArrayList` coming from a library has none. Three tools, in order of preference:

1. **Static-type tokens (Phase 1).** For functions, the token is read from the type the *caller* sees, not from the object. This covers `List<T>` parameters with no change to `List`.
2. **Reified view (open adaptation, D6, SPEC §13).** A declared adaptation `List<T>` → `RList<@reified T>` wraps the object with its token, with cost class "wrapper/allocation", explicit and reported by the compiler.
3. **Weak identity side table `Object → HType`** for objects HL itself creates. Opt-in only (`@tagged`): lookups are slow, it can leak, and it is unsound after a Java library copies or mutates the object.

An object whose class is not reified and whose static type is erased in the caller has **unknown** arguments:
- `@reify off|warn|strict`, file or module pragma, default `warn`, same shape as `@nullsafety`.
- `off`: `x is List<Int>` on unknown checks the raw class and ignores the argument. `warn`: the same, plus a warning. `strict`: it is a compile error, or must be written `x is unchecked List<Int>`.

### 7.6 Interaction with other features

- **Overload resolution** stays compile-time on the full HL signature (§7.16). Tokens never take part in choosing a candidate, only in run-time `a.#foo(x)`.
- **Templates (§8)** are unchanged. A template may take a reified token as an erased argument through a function it calls.
- **Contexts (SPEC §14)**: a token is a typed context key with the call site as provider. Missing provider is a diagnosed error, not a silent null (`HL-E-REIFY-NO-TOKEN`, name open).
- **Valhalla**: tokens and mangled names derive from the HL signature, not the JVM descriptor, so a descriptor change does not invalidate them.
- **Jeep and the CST**: a reified marker is a parameter modifier in the CST, round-tripped like `\G`.

### 7.7 Pitfalls to design for

- Token propagation through non-reified generic code (the "unknown" path must exist from Phase 1).
- Raw types and unchecked casts forging a token.
- Objects created without our constructor (Java serialisation, reflection, Jackson, `Unsafe`): token is null, so unknown.
- Interned token memory, and thread-safety of the intern table.
- Variance: a `List<Int>` token and `is List<? : Number>` need `isSubtypeOf` before `is` ships.

### 7.8 Open points

1. Spelling of the marker (`@reified`, `\` family, a keyword).
2. Field versus generated subclass for classes (Phase 3).
3. Hidden parameter versus contextual parameter for the call-site token.
4. Default of `@reify` and whether `strict` should be the default for HL-declared types.
5. Whether `T.class` and `new T()` are allowed when `T` has no accessible constructor, and the error.
6. Whether reified parameters are allowed on templates' erased parameters, and on interface methods with default bodies.
7. Interaction with `@value` classes (§ structural equality) and the token field.

### 7.9 Suggested order

1. Token type `HType` with interning, canonical string and `isSubtypeOf` (no syntax yet, unit-tested).
2. Phase 1 (functions), inline then hidden parameter, with the `@reify` pragma and "unknown".
3. Phase 2 (`is`, `as`, `case is`, `#`).
4. Phase 3 (classes), field first.
5. Phase 4 (standard library) and cost classes.
