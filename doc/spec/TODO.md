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
