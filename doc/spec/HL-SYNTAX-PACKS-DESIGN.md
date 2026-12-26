# Syntax registry, `def precedence`, `@use syntax` packs, anonymous classes (design, 2026-12-26)

Status: **built (2026-12-26/27)**: anonymous and local classes, user infix/prefix/postfix symbols with `def precedence`, L2 syntax forms (optional and repeated clauses, hygiene) with class-path, folder and coordinate packs, and L3 Java hooks (`HSyntaxHook`). STATUS.md has the details and the remaining limit (a column-exact source map for expansions). Written after measuring what the compiler does today, so each section says what is
missing in the code, not only what is wanted. Decisions of the owner are marked **[decided]**.

## 0. One mechanism behind three requests

`def precedence`, user operator symbols, `@use syntax` packs (LINQ, DSL forms) all need the same thing: **the grammar the parser uses is
data, built per project**, not the fixed grammar `HadraLanguage` builds once.

Measured today:

* The tokenizer is built from word lists (`OperatorsPattern extends WordListPattern`): an operator symbol the language does not list is
  lexed as separate characters. `a <+> b` fails with `invalid right operand for <` before any rule of ours runs.
* Operators and their precedence live in `HadraLanguage.operators()`, declared once; `JOperatorPrecedences` is a fixed table of 20 levels.
* The v1 front end (`HDialectV1`) is a hard-coded list of text rewrites (`doWhileLoops`, `newExpressions`, …) run before the real
  parser. It can add *postfix* (`n!`) and *around* (`|x|`) operators, because those are found by spelling, but not an infix symbol,
  which needs a precedence to know where its operands end.

So the plan is a **SyntaxRegistry** (per project, built before the first token is read):

```
SyntaxRegistry
  symbols      the operator/punctuation spellings the tokenizer may produce (longest match)
  operators    spelling -> fixity (prefix | infix | postfix | around | mixfix), group, method name
  groups       precedence groups: name, level, associativity (the 20 standard ones are pre-registered)
  forms        statement/expression forms (see §3), each with a pattern and an expansion
  rewrites     the existing HDialectV1 passes, registered under a name so a pack can order itself before/after
```

`HadraLanguage` becomes the *default registry*; a project registry is that plus what the module header, `def` declarations and
`@use syntax` packs add. The tokenizer and `DefaultJParser.parseExpressionBinary` read the registry (the parser already asks
`operators().getOperatorPrecedence(...)`; the two new hooks added on 2026-12-26 — `isRightAssociativeOperator` and the
prefix-strength cast — are the first steps). Determinism (INV-2) holds: the registry is fixed before parsing, so the tree depends only
on spelling and the active packs, never on types.

## 1. `def precedence` **[decided: option A, numbers accepted]**

```hl
def precedence pipe  { above add+1 ; assoc left }        // just above `+`, a new group of its own
def precedence merge { below or ; assoc right }
def op Money (this <+> Money other) in pipe { … }        // an operator is placed in a group
```

My opinion on `add+1`: yes, with these rules, so numbers cannot couple a pack to the internal table:

* A number is an **offset in slots from a named group**, never an absolute level. `add+1` is "the first slot above `add`", `add-1` "the
  first slot below"; `add` alone means "the same group". Nothing prints or stores the internal level.
* Each standard group is separated from the next by a fixed gap of 10 internal levels (today `PRECEDENCE_n = n * 100`), so up to 9 slots
  fit between two neighbours; a group declared at an occupied slot keeps declaration order and a diagnostic if two *different packs* claim
  the same slot (`HL-E-PRECEDENCE-CLASH`), asking for an explicit `higherThan/lowerThan` between them.
* `above` / `below` / `with` (same level) plus an offset cover everything the spec sketch's `higherThan/lowerThan` did; those two words
  stay as the long form.
* `assoc left | right | none`; `none` makes `a <+> b <+> c` an error, which is what comparison-like operators want.

Needs: SyntaxRegistry `groups`, tokenizer symbols for user spellings, `JOperatorPrecedences` made instance-level (it is a static table
today), `HDialectV1.operator()` extended from "existing token → method name" to "any spelling → method name" (the name scheme
`symbolName` already exists).

## 2. `@use syntax "coords#version"` **[decided: common syntaxes must be possible, LINQ wireable; local source and jar both]**

What a pack may contain, in three layers, each usable without the next:

| layer | contents | written in | trusted? |
|---|---|---|---|
| L1 lexicon | symbols, operators, precedence groups, keywords for forms | HL (`def …` declarations) | declarative, safe |
| L2 forms | `def syntax name { pattern } => expansion` : a pattern over tokens/expressions and the HL it expands to | HL | safe: expansion is HL source, checked like user code |
| L3 hooks | a Java class (`ServiceLoader` SPI) that may parse a form itself and build the AST | Java | trusted, jar only |

LINQ is L2: the pack declares clauses as forms and the expansion is a stream pipeline.

```hl
def syntax query {
    from \x in \src { where \cond } { orderby \key [desc] } select \out
} => \src.stream().filter(\x -> \cond).sorted(Comparator.comparing(\x -> \key)).map(\x -> \out).toList()
```

L2 needs: a small pattern language (token literals, `\name` captures typed as `expr | ident | type | block`, optional `{ … }` and
repetition `{ … }*`), hygiene for names the expansion introduces, and expansion-site error mapping (a type error inside an expansion
points at the user's clause, not at generated text; the registry keeps a source map, like `HDialectV1.MappedText`).

Loading:

* **Jar / coordinates**: `@use syntax "g:a#v"` is resolved by the module system exactly like a dependency (`deps {…}`), the jar's
  `META-INF/hl/syntax/*.hl` carries L1/L2, its `ServiceLoader` entries L3.
* **Local source**: `@use syntax path "./syntax/query"` (a folder of `.hl` files containing only `def` declarations; compiled first, in
  its own phase with the *default* registry, so a pack cannot depend on a pack it is defining). Local packs may not carry L3.
* Order: packs apply in the order written; a clash between two packs on one spelling in one scope is `HL-E-SYNTAX-CLASH` (SPEC §8.3).
* A pack's version is part of the compile cache key; a file records the packs it was parsed with so tools (LSP) re-parse identically.

## 3. Anonymous classes **[decided: must be supported; BUILT 2026-12-26, see STATUS.md]**

Decision taken: a mutable captured `var` is **auto-boxed** (a `Cell<T>`), not refused. The section below records the analysis the build followed; the
built design differs in one point: the anonymous class is parsed as a class declaration and printed in place, local *named* classes are not part of it.

Syntax: the grammar already says so (§6.5): `new T(args) { members }` and call style `T(args) { members }`.

### What is different from Java, and what is hard

Measured on 2026-12-26 with `type class Local(String m) : Runnable { … }` declared in a function body:

1. **The backend has no local types.** `HNBlock.findDeclaredTypes()` returns top-level statements only, so the indexer sees 0 classes; the
   definition stage casts the type to `JTypeFromHIndex` and throws `ClassCastException`; and a call `Local(msg)` cannot find the type,
   because name lookup knows imports and the index, not the types declared in an enclosing block. (The code that names a type declared in
   a block `Module.$1Local` exists, which shows it was planned.) An anonymous class is a local class with no name, so this is the work.
2. **Captured variables.** Java requires them effectively final. HL has `var` everywhere, so a mutable capture is the common surprise.
   Choice for the owner (below): refuse it with `HL-E-CAPTURE-MUTABLE`, or box it automatically (`AtomicReference`-like cell).
3. **`this`.** Inside the body `this` is the anonymous object; the enclosing instance is `Outer.this`. HL has `HNDotThis` already.
4. **Super constructor arguments** for a class (`new Base(1, 2) { … }`), not for an interface.
5. **Generic supertypes**: `new Comparator<String>() { … }` needs the type arguments kept on the supertype. This was fixed for named
   classes (`: Visitor<Int>`, §10 of the decisions) and is reused.
6. **Resolving the supertype kind**: interface or class decides whether `args` are allowed and whether `extends` or `implements` is printed;
   the generator already makes that call from the resolved `JType`.
7. **Class files / stack traces**: Java names them `Outer$1`; the generated Java does this for free if we print a Java anonymous class.

### Recommended implementation (largest correct piece, smallest hack)

Do **not** hoist textually in the front end (it cannot know the types of captured `var`s, nor `Outer.this`). Do it in the backend:

* Stage 3/4: collect local `HNDeclareType` nodes of a block (give `findDeclaredTypes` a recursive variant), create their `HType`s, and add
  the fields/methods through `DefaultJType` instead of `JTypeFromHIndex` (the cast is the first thing that breaks).
* Stage 5: a block scope entry for a local type name, so `Local(…)` and `new Local(…)` resolve; an anonymous node resolves its supertype
  and its members against the enclosing scope (locals, `this`, outer members) — the same resolution a lambda body already gets.
* Stage 9: print a **Java local/anonymous class in place** (`new T(args) { … }`), so javac performs capture, `Outer.this` and naming.

Extra beyond Java, all optional and cheap once the above exists: `object : Runnable { … }` as a shorthand for an anonymous class of a
single interface; a lambda stays the way for a functional interface.

### Decisions needed from the owner

1. Mutable captured `var`: **error** (Java rule, simplest, predictable) or **auto-box** (friendlier, hides a heap cell)? Recommendation: error with a
   hint to use an array/`AtomicInteger`, same as lambdas today.
2. Do local *named* classes come with it (`type class Local … ` inside a function)? Recommendation: yes, it is the same machinery.
3. Add the `object : T { … }` spelling, or only `new T(args) { … }` / `T(args) { … }`? Recommendation: only the two the grammar has.
