# ShopKit — what the example covers and what writing it exposed

`shopkit.hl` is a single-file order-management project written in the Standard Dialect v1 as
decided (declaration heads `var` / `fun` / `type` / `def`, DECISIONS §11) in `HL-DIALECT-V1-DECISIONS.md` and `HL-GRAMMAR.md`. Its module block, directives and pom are read and tested by the compiler
(`TestModuleBlock`, `TestExamplesCompliance`), and the body **compiles and runs** (`TestExampleShopkit`: templates, lexicons, contracts, receiver lambdas, the dynamic
call, patterns; see `doc/STATUS.md` §1 for what each construct becomes). Its purpose was to stress the spec; the second half of this
file lists what the spec could not answer, and it is still the list to read.

## 1. Feature coverage

| Feature | Where in `shopkit.hl` |
|---|---|
| Single-file project, `def module` with `deps … for test`, `@nullsafety`, `@locale` | header |
| `@const` immutability family, no `val` | `VAT` |
| Value class, `def op` operator patterns, implicit `value`, `===` vs `==` | `Money`, `OrderLine`, `main` |
| Extension function, secondary constructor `fun this(…)` | `String.capitalized`, `Product` |
| Open enum (`@enum type`), `default` required, `+=` extension in another module | `OrderStatus` |
| `:` inheritance, superclass call plus interface by type, primary-constructor fields | `Product`, `Customer`, `Person` |
| Nullability: `T?`, `?.`, `??`, default `null` | `Customer.email`, `Order.describe` |
| Qualified constructor shorthand, no `new`; `Type name(args);` declaration | `ArrayList()`, `Customer ana(…)` |
| Initializer block (`T name(args) { … }`) | `Order o1(…) { add(…) }` |
| Unparenthesised conditions, `!==`, chained comparison | `Order.add`, `Order.discounted` |
| Switch expression, ranges as patterns, tuple result and destructuring | `Order.discounted` |
| String interpolation with nested quotes | `Order.describe` |
| Prefixed literal | `d"2026-12-23"` |
| Template with a static type parameter, a value parameter with lexicon default, name splicing, `\for` / `\if` over `E.fields` | `Repo` |
| `def lexicon … +=` (append-only), `@export type X = …` instance alias | `def lexicon plural`, `CustomerRepo` |
| All-static template with value parameter and fixed-size array declarator | `Window` |
| Mixed erased/static parameters | `Cache<K, V, Int Size>` |
| Receiver lambdas, trailing lambdas, DSL | `ReportBuilder`, `report`, `main` |
| Dynamic call `.#` | `readProperty` |
| `try` expression with a typed catch | `parseQty` |
| Array allocate-and-fill, generator, slices, `$`, `step`, `for (x : …)` | `quarters`, `main` |

Not covered (no good place in this domain): precedence groups, `@concept`, labels, text blocks,
anonymous classes with `new T() { … }`, parameter packs, `\{plural(...)}` sugar, `@readonly`.

## 2. Gaps and contradictions found while writing it

*After the rewrite to the `var`/`fun`/`type`/`def` heads (DECISIONS §11), items 1, 5, 7, 9 and 12 are fixed; the others remain. New gap: 15. the `OpToken` set of a `def op` pattern and operator-word registration for ternary forms are undefined (DECISIONS §11, open).*

Each of these is something I had to guess or work around. They are the real output of the exercise.

1. ~~**`@locale(…)` is not a listed directive.**~~ **Fixed** (DECISIONS §10.1). §8.8 mentions it at file level; the `Directive`
   production in `HL-GRAMMAR.md` §2.1 has no entry for it.
2. **`\for` / `\if` generating *members*.** The grammar defines `CompileTimeStmt` over statements,
   but `Repo` needs members inside the bodies. Member-position grammar and rules (can a `\for`
   body contain fields, nested types?) are unspecified.
3. **Compile-time reflection API is unspecified.** `E.fields`, `f.name`, `f.type.base.name`, whether
   inherited fields are included and in which order, and what `String?` reports as its base.
   Without them the generated finder set (including an inherited `findById`) is not predictable.
4. **Receiver-lambda calling convention.** `this.body()` was used; the spec does not say whether
   `body()` with an implicit receiver works, nor how names inside a trailing block resolve
   (`row(…)` in `section(…) { … }`): lambda receiver first, then enclosing scope?
5. ~~**`case Type name ->` versus `case is Type name ->`.**~~ **Fixed** (DECISIONS §10.2: `case is T x`). `HL-DIALECT-V1-DECISIONS.md` §4.6 uses
   `is`, `HL-GRAMMAR.md` §7 `TypePattern` has none; the example used the Java form but neither
   document commits to one.
6. **Numeric literal typing in patterns.** `case 0..<100` against a `Long` subject needs literal
   widening rules; none are written.
7. ~~**`;` after `Type name(args) { … }`.**~~ **Fixed** (DECISIONS §10.3). The grammar requires it; it reads oddly after a
   block, and it is unclear whether a block-terminated declaration may omit it.
8. **Standard library is assumed, not specified.** `require`, `filter`, `join`, `sum`,
   `Map` indexing `m[k]` / `m[k] = v`, `+=` on array elements, `println`, the `d"…"` and `$"…"`
   literal registrations. HL-SPEC §17 lists areas but no contents.
9. ~~**`@override`**~~ **Fixed** (DECISIONS §10.4). is not in the prelude annotation list.
10. **`T[N] buf;` with a reference `T`.** For a static `T = Long` the array fills with `0`; for a
    non-null reference type there is no default value. A rule is needed (require a nullable `T`
    or reject the declaration).
11. **Result type of `.#`.** `readProperty` returns `Object?` from a `dynamic` call; the
    conversion rule from `dynamic` to a declared type is only described informally.
12. ~~**Primary-constructor semantics are by modifier.**~~ **Fixed** (a primary-constructor parameter is a field when annotated or prefixed with `var`, grammar §3.4). `public String? email = null` makes a
    field, `String id` does not; this is easy to get wrong. A lint, or a clearer marker, may be
    warranted.
13. **A lexicon entry can already exist in the stdlib.** `"Person": "People"` is probably defined
    there; the spec says the same value again is a no-op, a different one `HL-E-LEX-DUP`, so the
    line is harmless, but it shows that authors cannot know what the stdlib already defines
    without tooling (a `lexicon list` command).
14. **Top-level `var` / `@const var`** (`VAT`) mixes with script mode; initialisation order is
    OD-08 and still open.

## 3. What this suggests

- The syntax decisions hold up: this file is readable and needed no second spelling for any
  construct. The gaps are almost all in the **compile-time layer** (items 2, 3, 4, 8) and in
  standard-library contracts, not in the surface grammar.
- Priorities before building a parser: (a) specify the compile-time evaluator and the type-model
  API, (b) write the minimum standard-library contract that the example relies on, (c) decide
  items 1, 5, 7 and 9, which are one-line edits.
- A good next step is to turn each of the 14 items into an issue in the spec, fix them, and then
  use this file as the first conformance test: it should parse and bind with zero errors.

## 4. Added with the architecture contracts (DECISIONS §12)

`shopkit.hl` section 7 declares three roles and a contract. Checking it against the file by hand
found three real problems, now fixed in the example, and three open gaps:

- Fixed: `may use only (Domain)` was wrong, because `Money`, `OrderLine` and the Java collections
  are `Plain`; the rule needs `(Domain, Plain)`. This is the easiest mistake to make with a
  whitelist, so tooling should warn when a role's whitelist excludes `Plain` and the role references
  Java library types.
- Fixed: `Plain must not use dynamic` was violated by `readProperty`; the example now carries a
  counted `@allow(…)` waiver with a reason and an expiry.
- Fixed: an `@export type X = …` alias is not a class, so roles select the instance class; instances are
  matched by the template's name (§12.5).
- Gap 16: top-level functions and values have no class, so their role is unspecified (proposed:
  the implicit file class).
- ~~Gap 17: `@visibleTo(Role)`~~ specified in DECISIONS §12.7, as part of the opt-in `contracts` pack (§12.6); `shopkit.hl` now activates it with `def syntax`.
- Gap 18: whether `use` should distinguish import, call, construct and extend (`via`), §12.4.

