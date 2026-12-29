# HL Standard Dialect v1 — surface-syntax decisions

**Status:** Proposal, resolves the conflicts listed in `HL-SPEC.md` Appendix B.9.
**Rule used throughout:** minimize keywords (D4), reuse one symbol per *role family*, and keep
Java parity (§17.4) unless a parity form collides with a DSL-friendly form. Every collision is
recorded below with the winner. Entries marked **[DECIDED]** come from the maintainer;
entries marked **[PROPOSED]** are my suggestion and need a yes/no.

---

## 1. Decisions

| # | Topic | Decision | Status |
|---|---|---|---|
| 1 | Inheritance | `type A(Int x) : Base(x), Iface1, Iface2` — `:` replaces `extends`/`implements`/`is`. Elements written with `( … )` are the superclass call; a bare name is resolved **by type at binding time** (class ⇒ superclass with its no-arg constructor, interface ⇒ interface). Generic bounds also use `:` — `<T : Comparable<T>>`, several bounds with `&`: `<T : A & B>`. `is` stays only as the type-test operator; the alias form `type X is A|B` is removed (see §4.4). | DECIDED (bounds, resolution rule PROPOSED) |
| 2 | Iteration | `for (x : xs)`. `in` survives only as the membership operator (`x in 1..5`, `x !in set`), never as a loop keyword. Destructuring: `for ((i,j) : pairs)`. | DECIDED |
| 3 | Arrays | `Int[10] x;` declares **and allocates**; `Int[] x(1,2,3);` declares and initializes with elements; `Int[10] x(0)` fills; `Int[10] x((i)->2*i)` generates. Rule: **dimension present ⇒ the one argument is a fill value or generator; dimension absent ⇒ arguments are the elements.** A dimension is legal only on a variable/field declarator (it desugars to `Int[] x = new Int[10]`); in parameters, returns, generic arguments and casts it is an error. Java's `Int x[]` form is not supported. | DECIDED (rule PROPOSED, see §4.2) |
| 4 | Null safety | `a?.b`, `a?[i]`, `a ?? d` (no dot-less `a?b?c`). Ternary `c ? a : b` stays. Lexer rule: `?.` is one token **unless** followed by a digit (`c ?.5 : 1`). | DECIDED (lexer rule PROPOSED) |
| 5 | Switch alternatives | `case 2, 3+1..6, 10:` — comma separates alternatives; `..` binds tighter than `,`; `\|` stays bitwise OR. Alternatives that bind variables are only legal when every alternative binds the same names with the same types (Java rule). | DECIDED (binding rule PROPOSED) |
| 6 | Chained comparisons | Allowed: `a < b <= c`, `1 < b < 3`, mixed directions too. `a < b < c` ≡ `a < b && b < c` with `b` evaluated once. Disambiguation against generics is in §3.2. | DECIDED (you were right, see §3.2) |
| 7 | Declaration vs call | `Type name(args);` / `Type name(args) = …` is a variable declaration with constructor-call initializer; `fun … name(params) {…}` / `-> expr` is a function; `name(args)` alone is a call. Details in §3.1. | DECIDED |
| 8 | Function bodies | `->` introduces an expression body, `{ }` a block body; `=` is never a body marker. Return type may be omitted only with an expression body (inferred; recursive inference is an error). A block body with no return type means `void`. | PROPOSED |
| 9 | Modifiers | Annotations are the one mechanism (`@private`, `@static`, `@(private static final)`). The Java spellings `public/private/protected/static/final/abstract/synchronized/volatile/transient/native` are prelude aliases of the same annotations, so both forms mean the same thing. | PROPOSED |
| 10 | Quotes | `"…"` string, `'c'` char, exactly as Java. `'hello'` as a string is **not** supported (README/test examples must be updated). | PROPOSED (parity wins) |
| 11 | Package/project | **`def package` is optional** (decided): a file with no `def package` and no qualified type name takes the package of its folder under the source root (`src/main/hl/a/b/c/X.hl` → `a.b.c`). `def package a.b;` is a Java package, nothing else (`package` is a kind word after `def`, not a keyword). Coordinates and dependencies live in the module header block (`def module "g:a#1.0" { deps {…} }`, see HL-MODULES-DESIGN.md and HL-GRAMMAR.md §2.3); syntax extensions stay a directive (`def syntax …`). The former `@project` / `@deps` directives and `package g:a#v { … }` are retired. | PROPOSED |
| 12 | Imports | `import a.b.*;`, `import a.b.Math.*;` (members when the qualifier resolves to a class, no `static` keyword needed). `**` is **not** a wildcard, so it is free as the power operator. | PROPOSED |
| 13 | Literals | tuple `(a,b)`, list `[a,b]`, map `[k:v, k2:v2]` (empty `[:]`), matrix `[1,2 ; 3,4]` (built: the array of rows `[[1,2],[3,4]]`). Maps do **not** use `{ }`, so a `{` in expression position is never ambiguous with a block. Prefixed literals (`p"…"`, `t"…"`, `d"…"`, `$"…"`) and numeric suffixes (`î`) are one mechanism: an extension registers a prefix/suffix; a prefix is an identifier **immediately** adjacent to the quote. | PROPOSED |
| 14 | Fallback operators | `or` / `else`-as-operator are dropped in favour of `??`. `<=>` (swap) and `%` formatting are stdlib operators declared through the open-operator mechanism (D5), not kernel. | PROPOSED |
| 15 | Methods/properties | `x.length` is a field access only where Java has a field (arrays); `Math.random` without parentheses is not a call. Property syntax (`get`/`set`) is a stdlib extension. | PROPOSED |
| 16 | Compiler context | `static.*`, `this:className`, `$compiler.*` are replaced by the typed declaration-site context of §14 (`DeclarationName`, `Caller`, …). No ad-hoc pseudo-namespaces. | PROPOSED |

---

## 2. Role map of `:` (so one symbol stays readable)

`:` now carries five roles. They never share a syntactic position, which is what keeps this
safe, but tooling and docs must name them:

| Position | Meaning |
|---|---|
| after a class header `class A : …` / after type parameter `<T : …>` | inheritance / bound |
| inside `for ( … : … )` | iteration |
| after `case …` / `default` | switch label |
| `c ? a : b` | ternary |
| inside `[k : v]` | map entry |

Not used: type annotations (`name: String` is rejected, parameters stay `Type name`), labels
(use `label@` or keep Java's `label:` only before `for/while/do` — **open**).

---

## 3. Disambiguation rules

### 3.1 Declaration versus call

Decision is made **after the closing parenthesis**, with a pair `Type name` as the trigger:

1. At statement or member start, if the tokens are `QualifiedType [<…>] [ [] … ] Identifier (`
   then it is a declaration, never a call. (`p()` has one identifier, so it is a call.)
2. After the balanced `( … )`:
   - `;`, `,`, `=` → variable with constructor-call initializer: `param p();`, `StringBuilder s('hi');`.
   - `{` or `->` → function **only if** it carries `fun` (see below), otherwise error.
3. **`fun` stays mandatory for functions. DECIDED.** Without it, `Int f();` and `Int f(x);`
   (no typed parameter, hence no parameter shape to tell them apart) cannot be told from a
   variable with constructor arguments, such as `Int size(5);`, and body-less interface or
   abstract members would need their own `;`-terminated rule. A typed parameter list, `(Int x)`, is
   never an expression, so that shape alone would already be a function; `fun` is kept anyway for
   one uniform rule, and so that `Type name(args) { … }` stays free (item 4).
4. **Reserved for later:** `Type name(args) { … }` is *not* given a meaning now; it is the natural
   spelling of an object initializer / anonymous subclass (`Employee e(…) { Name = "J" }`, from
   Features.md), and spending it on functions would block that.

### 3.2 Chained comparison versus generics

You are right that an expression like `1 < b < 3 > 2` is not a declaration. The only places where
`a < b > c` can be misread as a generic type are:

- **statement/member start:** `x < y > z;` — a declaration of `z : x<y>`. A bare comparison is not
  a valid statement, so the parser tries a declaration first and falls back; no ambiguity.
- **call or constructor shorthand in an expression:** `f(a < b, c > (d))` and `A<B>(x)`.
  Use the C# rule: after parsing `Ident<…>` speculatively, treat it as generic arguments only if
  the next token is one of `( ) ] } : ; , . ?` or an identifier at declaration position.
  `a < b > (c)` is therefore a generic call, and users write `(a < b) > (c)` if they mean the
  comparison — a rare case.
- **casts:** `(a < b > c)` is only a cast/declaration when followed by an expression start.

So: manageable with a stated lookahead rule, not a collision. Add the rule to the grammar chapter
and fuzz-test it.

### 3.3 Arrays

- `Int[10][20] m;` allocates 10×20; `Int[10][] m;` allocates the outer dimension only (jagged).
- `Complex[rows][cols](Complex.ZERO)` fills all cells.
- Indexing `x[10]` versus a declarator `Int[10] x`: distinguished by the trailing identifier; same
  trick as 3.1.

---

## 4. Contradictions and risks found while checking your decisions

### 4.1 Wildcard generics need a new spelling (consequence of `:`)

Java's `List<? extends Number>` / `List<? super Number>` cannot keep `extends`/`super` as
keywords once inheritance uses `:`. **Decision (proposed, accepted for v1 pending confirmation):**

| Meaning | HL spelling | Java alias (same meaning) |
|---|---|---|
| upper bound | `List<? : Number>` | `List<? extends Number>` |
| lower bound | `List<Number : ?>` | `List<? super Number>` |
| unbounded | `List<?>` | `List<?>` |

- `:` keeps its "is a subtype of" meaning (`class A : B`, `<T : Bound>`): `? : Number` is "some
  subtype of Number", `Number : ?` is "Number is a subtype of some type".
- `extends`/`super` are recognised **only inside type arguments**, as aliases, for Java parity and
  ported code; a formatter may normalise them to the symbol form. They are not keywords elsewhere.
- Type-argument position has no other use of `:`, so there is no ambiguity. The lexer must not
  define a `?:` token (no Elvis operator); `?` and `:` stay separate tokens.

### 4.2 Array fill versus elements (`Int[10] x(2)` vs `Int[] x(2)`)

Under your rule these mean different things: the first is ten 2s, the second a one-element array.
The dimension-present/absent rule in §1 makes it deterministic, and it is how the README already
behaves, but it is a readability trap. Mitigation: a lint warning for `T[] x(single)` and a hard
error when a dimension and more than one argument are given. Also note `Object[] x(lambda)`:
with no dimension the lambda is an element, not a generator — correct but surprising.

### 4.3 Dynamic call `.?` looks like `?.`

`a.?foo()` (dynamic, §12.3) and `a?.foo()` (null-safe) differ by two swapped characters and have
opposite risk profiles. Recommend renaming the dynamic form (candidates: `a.@foo()`, `a!!foo()`,
`a~.foo()`). Cheap to change now, expensive after code exists.

### 4.4 The type-alias/union feature lost its spelling

`class NameOrEntry is String|Map.Entry<String,Object>;` used `is`. With `is` reserved for the
type test, aliases need another form. Candidate: `type NameOrEntry = String | Map.Entry<…>;`
(adds one construct, but through the prelude, not the kernel). **Needs your decision**, or defer
unions entirely.

### 4.5 `:` for superclass versus interface lists

Resolved by type at binding time (§1.1). Consequence: the *parser* cannot know which parent is the
superclass, so the CST must keep the list flat. Good for round-trip (INV-1); costs nothing else.

### 4.6 Switch forms

Java has two: `case x:` (fall-through) and `case x ->` (no fall-through). **DECIDED: keep both forms, but neither falls through** (`break` optional, never required; shared bodies are `case a, b:`; an empty `case x:` body is `HL-E-FALLTHROUGH`); pattern clauses `case is String s [if cond]:`/`->`.
README-style guard-only clauses (`if x < 0.1 : 1;`) become a separate **subject-less `switch`**
(`switch { if x < 0.1 : 1; … }`) — also resolves the missing-subject case. **Open.**

---

## 5. Java parity matrix (starting point)

Legend: **F** full support · **P** partial (what is missing is stated) · **R** supported with a
different, DSL-friendly spelling (interop is full) · **X** not planned (reason). Everything here is
**proposed** and should become a conformance test per row (§20.8–9). I derived the rows from JLS
chapter order; please correct any wrong status.

| Java feature | Status | Note |
|---|---|---|
| Classes, interfaces, abstract classes | F | `:` replaces `extends/implements` (R for syntax) |
| Enums (with bodies/fields) | F | Features.md lists as planned |
| Records | R | primary constructor `type P(Int x, Int y)` covers it; `@record type` is a kind annotation, not a keyword |
| Sealed types (`sealed`/`permits`) | P | `@sealed` + permits list; exhaustive switch over sealed — later |
| Annotations (declare and use) | F | `@interface` declaration spelling open |
| Generics, bounds, wildcards | P | see §4.1 for the wildcard spelling |
| Varargs `T...` | F | `...` token vs range `..`: longest-match lexing |
| Primitive types / boxing | F | |
| Arrays (`Int[]`, multi-dim, `.length`) | R | `Int[10] x` form; `Int x[]` is rejected with `HL-E-ARRAY-DECLARATOR` (X): it clashes with the initializer forms |
| Inner / nested / local / anonymous classes | F | anonymous-class spelling pending, see §3.1.4 |
| Static / instance initializer blocks | R | `static -> …` / `static { }` (OD) |
| Constructors, `this(...)`, `super(...)` | R | primary constructor + `init(...)`; `constructor` word rejected |
| `new` operator | R | constructor shorthand `Foo(args)`; `new Foo(args)` accepted as alias for parity and decompiled code |
| `instanceof` with patterns | R | `a is String s` |
| Casts | F | `(T) x` plus `x as T` |
| Ternary `?:` | F | |
| `switch` statement / expression / patterns | P | §4.6 |
| `for`, enhanced `for`, `while`, `do-while` | F | enhanced `for` spelled `for (x : xs)` — same as Java |
| `break` / `continue` / labels | P | labels spelling open (§2) |
| `try/catch/finally`, multi-catch | F | |
| try-with-resources | F | `try (r = open()) { … }` |
| `throw`, checked exceptions | F | checked-exception inference for constructs: OD (§12.5) |
| `assert` | P | via prelude construct |
| `synchronized` blocks/methods | P | prelude construct + modifier alias |
| `volatile`, `transient`, `native`, `strictfp` | F | modifier aliases |
| Lambdas, method references `::` | F | |
| Functional interfaces / default & static interface methods | F | |
| `var` (local inference) | F | |
| Text blocks `"""` | F | |
| Switch-on-strings/enums | F | |
| Operator overloading | — | **not Java**; HL addition (D5) |
| Bitwise/shift ops (`>>>`) | F | `\|` stays bitwise OR (§1.5) |
| Static imports | R | `import a.Math.*;` (§1.12) |
| Modules (`module-info`) | X | Nuts coordinates replace it; interop with JPMS jars stays full |
| Interop: call any Java, be called from Java | F | §16 |

---

## 6. Next steps I suggest, in order

1. Resolve §4.1, §4.3, §4.4, §4.6 (four short decisions).
2. Fold §1–§3 into `HL-SPEC.md` as a normative "Standard dialect v1" chapter; shrink Appendix B
   to a historical inventory pointing here.
3. Turn each row of §1 and §5 into a conformance test (positive and negative) and delete the
   outdated `.hl` tests that contradict them.
4. Update README examples to the decided syntax (`'hello'`, `a?b?c?five`, `extends`, `contructor`).
5. Only then start the kernel decisions (OD-02 IR primitives, OD-01, OD-04).

---

## 7. Round-2 decisions (resolving the grammar's open items)

| # | Topic | Decision |
|---|---|---|
| 7.1 | Contextual words | `in`, `is`, `as`, `step`, `count` are operator words (operators only in infix position); `type` is a construct head; `var` is a keyword only before a name or tuple target; `val` does not exist (only `var`; `@final`, alias `@val`, and `@const` are annotations). |
| 7.2 | Immutability | Annotations, not keywords: `@final` (alias `@val`), `@readonly`, `@const` (deep, checked), `@immutable` on types. `@const var x = 3;`. Array immutability is static-only (the JVM cannot enforce it). |
| 7.3 | Type alias / union | `type Name = A \| B;` via the `type` construct head. Open semantic question: alias is transparent (same type). A union type erases to the common supertype; members of the union are accessible only if common. |
| 7.4 | `T?`, `T!`, `x!` | The syntax was never the issue: the issue is the **default** for unannotated types. Proposal: HL-declared types are non-null, `T?` nullable; Java types are platform types (unknown, usable as either with no marker, so calling Java never needs `?`); `?.` is allowed everywhere and only warns on provably non-null; postfix `x!` asserts non-null. Noise control: strictness is a per-file/module pragma (`off` = Java behaviour, `T?` accepted and ignored; `warn`; `on`), with scripts and ported Java defaulting to `off`/`warn`; `var` infers `T?`; flow typing narrows after null tests, so `?` lives mainly in signatures and fields. Naming-convention alternative (lowercase = non-null) was considered and rejected: lowercase Java classes, caseless scripts, invisible one-letter semantics, and Java's own `T!`/`T?` direction. **DECIDED**, including the directive `@nullsafety off|warn|on;` (default `warn`). **No primitives in the language:** `Int`, `Long`, `Short`, `Byte`, `Float`, `Double`, `Char`, `Bool` are ordinary value types (`Integer`, `Character`, `Boolean` are accepted aliases of the same types). `Int?` is nullable, `Int!` explicit non-null, plain `Int` is non-null in HL code under `warn`/`on` and unknown under `off` or for Java declarations. The backend lowers `Int!` to JVM `int` where possible and `Int?` to `Integer`; **plain `Int` lowers to `int` in every nullsafety mode** (the mode only changes what is checked, never the generated type; decided: Java parity for scripts and ported code, which default to `off`), except as a type argument, a qualifier (`Int.MAX_VALUE`) or an `Int?`, where it is the box; generics box invisibly; overloads differing only by nullability or generic arguments are allowed and given distinct JVM names (§7.16). Java's lowercase `int`, `long`, `double`, `boolean`, `char`… are **not types of the standard dialect** (decided): a file in the standard dialect that spells one is rejected with `HL-E-PRIMITIVE` and a hint to write `Int`, `Long`, `Double`, `Bool`, `Char`. Primitive arrays are `Int![]` / `Int[]` (`new Int![]{1,2}`, `new Int![3]`, `Int[3] x`). **Arrays show like lists** (decided): `println(a)`, `"v=" + a`, `{0}` formatting and the `toString` of `@data` all render an array as `[1,2,3]` (nested arrays, lists and maps likewise, via `HDefaults.format`), never as `[I@1b6d3586`. The earlier lowercase non-null aliases (`string`, `object`, …) are dropped. |
| 7.5 | Range step / count | `1..9 step 2`, `1..9 count 3` (soft operator words). Bare `:2` is rejected (ternary and `case` collisions). `:/3` was unambiguous lexically but asymmetric with `:2`. |
| 7.6 | Placeholders | `$` = length inside `[ ]`; open ranges `a[2..]`, `a[..5]`; no `?` placeholder. |
| 7.7 | Conditions | **DECIDED (lenient):** parentheses are optional everywhere, for statements and for the value-producing form: `if a b else c`, `x = if a > 0 10 else 20`, `while n > 0 { … }`, `switch v { … }`. The condition is the **longest** expression after the head word such that the rest parses as a body (and, for `if` as a value, as `body else body`). Where several splits are valid (`if a - b - c else d`: cond `a-b` + body `-c`, or cond `a` + body `-b - c`) the longest condition wins and the compiler emits warning `HL-W-COND-SPLIT` naming the split it chose; parentheses (or braces) force another reading. A body that begins with a token which can also continue an expression (`-`, `+`, `(`, `[`, `++`, `--`, `<`) is read as the continuation first; if that leaves no body the parser retries with a shorter condition, so `if x -1 else 2` and `if b (3) else 4` work. No trailing lambda inside an unparenthesised condition (a `{` after the condition starts the body block). Grammar §5.5. |
| 7.8 | Trailing lambda | `f(a) { x -> … }` / `f(a) { … }` with implicit `it`; receiver lambdas `T.() -> R` for DSL builders. |
| 7.9 | Qualified names, initializers | `class a.b.C` (package-qualified; nested if `a.b` is a local type). `static { }` and `{ }` initializer blocks; `static ->` dropped; bare statements in class bodies are errors. `init(...)` is the constructor. |
| 7.10 | Operator precedence | Fixed per operator spelling via **precedence groups** (user-definable, relative to existing groups). Never by operand type (parse must not depend on typing); types choose overloads and conversions. Use distinct symbols for distinct semantics (`*` vs `.*`). |
| 7.11 | Interpolation | `$ident`, `${ expr }` with a lexer mode stack, `\$` escape, no format spec in v1. |
| 7.12 | Labels and identity | Labels allowed on any statement (Java parity). **DECIDED:** `==` is `Object.equals` (null-safe, i.e. `Objects.equals(a, b)`; numeric comparison for primitives), `===`/`!==` are the strict forms, defined **uniformly for every type** (no primitive/reference split, to prepare for value objects): `a === b` holds iff `a` and `b` have exactly the same type and are *substitutable*. For an identity object that means the same reference; for a primitive or a value class it means the same state, compared field by field (floating-point fields bitwise, so `NaN === NaN` is true and `0.0 === -0.0` is false). Different types never compare: `1 === 1L` is a compile error, and `Object === String` is allowed only because the static types are related and is false unless the dynamic types match. This is the same rule Java's Valhalla gives `==` on value objects, so the later switch to real value classes changes nothing for `===` users. `<>` dropped. Deliberate parity break: Java `==` on references is identity; a Java-to-HL port must change it to `===` where identity was meant. |
| 7.13 | Dynamic call | `a.#foo(1)`, `a.#("name")(args)`; the result type is `dynamic`; a value of declared type `dynamic` is unchecked on `.` with no extra spelling. `.?` is retired (too close to `?.`). |
| 7.14 | Initializer blocks | `Employee e("x") { name = "John"; }` = construct, then run the block with the object as receiver. `new T(args) { members }` stays the Java anonymous class. |
| 7.15 | Value classes | **DECIDED:** `@value type …` (annotation, not keyword). Implies `@immutable`, no identity: `===` is field-wise, `==` defaults to generated field-wise `equals`. `synchronized`, `wait`/`notify`, `System.identityHashCode` and weak/soft references are compile errors on value types (`HL-E-NO-IDENTITY`). Primitives are the built-in value types; no primitive/reference distinction in the language, boxing is visible only at Java interop. Until the JVM has value classes the backend emits a final class with generated members. Grammar §3. |
| 7.17 | Type extensions (`@data`, `@builder`, `@immutable`, `@value`) | **DECIDED:** annotation-driven, written against `net.hl.compiler.ext.HTypeExtension`, included in the compiler as the reference for later extensions. They run on the text of the file after `normalize` and before the dialect rewrite, so their members are ordinary source (found by the resolver). Prelude extensions are always on; others are wired by importing their package, or by a dependency that provides it. `@value` (and `@record`) is a Java record: reading a component from another class calls its accessor, `m.cents` is `m.cents()` in the Java. `@exclude` keeps a field out of `@data`. See Grammar §3. |
| 7.16 | JVM overload mangling | **DECIDED:** overload resolution is compile-time on the full HL signature (nullability, generic arguments). Only members whose erased JVM descriptors clash are renamed: within a clash group the member with the most default nullability (`T` before `T!` before `T?`) keeps the plain name, the others become `name$hl$<8-hex hash of the canonical HL signature>`, so names never depend on declaration order. Ties mangle all members and warn; `@JavaName("…")` overrides. Each mangled method carries `@HlSignature("foo(String?)")` (run-time visible) plus the generic `Signature` attribute, which HL compilers read for separate compilation. Overrides reuse the same mangled name; widened parameter nullability gets a bridge method. Constructors cannot be renamed: a clash adds a synthetic trailing marker parameter (`$HlNull`, caller passes `null`). `a.#foo(x)` resolves a clash group by runtime arguments or fails naming the candidates. `$hl$` is reserved in user names. `Int?` and `Int!` normally do not clash (`Integer` vs `int`), but Valhalla will change descriptors, which is why mangled names derive from the HL signature. |

---

## 8. Two parameterization mechanisms: generics and templates (proposal)

HL has **generics** (erased, one class, Java-compatible) and **templates** (a structure that is
instantiated, generating specialised code per distinct argument tuple, C++-style). They coexist;
neither replaces the other.

| | Generics | Templates |
|---|---|---|
| Declared as | `class Box<T>` | `@template class Vec<T, Int N>` |
| Parameters | types (bounds with `:`) | types **and compile-time values** (`Int N`), defaults allowed |
| Code | one class, erased, Java sees `Box` | one class **per instantiation**, no erasure, no boxing |
| Checked | once, at the definition | at the definition against declared constraints, **and** again per instantiation |
| Specialisation | none | full and partial: `@specialize class Vec<Bool, Int N>` |
| Compile-time `if` | no | yes (`\if`, proposed spelling) |
| Java sees | the normal class | only exported instances (below) |

The call site is identical (`Box<String>`, `Vec<Int, 3>`); the declaration decides.

### 8.1 Rules

1. **Instantiation is by canonical arguments.** `Vec<Int!, 3>` and `Vec<Int, 3>` are distinct
   when the nullability differs; type aliases are resolved first. Each distinct tuple generates one
   class, named `Vec$tpl$<hash>` where the hash covers the template, the argument tuple, the
   template's own version and the compiler version (INV-3). The readable `Vec<Int!,3>` is stored in
   `@HlSignature`, so tools and stack traces show it through the source map.
2. **Arguments must be concrete.** A template cannot be instantiated with a type variable of an
   enclosing *generic* (`class Box<T> { Vec<T,3> v; }` is `HL-E-TPL-NOT-CONCRETE`), because the
   generic is erased and the type is not known. Remedies: make the enclosing declaration a
   template too (templates compose upward), or instantiate with a concrete type.
3. **Value parameters** are compile-time constants: literals, `@const` values, or a parenthesised
   constant expression (`Vec<Int, (N+1)>`). Inside a template `T[N]` is a legal declarator
   dimension, so fixed-size arrays are expressed in the type.
4. **No boxing, no erasure.** `Vec<Int!, 3>` stores `int` fields/arrays and is a verified
   zero-cost contract (`@noBoxing`, SPEC §15). This is the main reason templates exist next to
   generics.
5. **Constraints.** A parameter may carry a nominal bound (`<T : Number>`) and a structural
   requirement. Structural requirements are a named `@concept` listing members and operators
   (`@concept Addable<T> { fun T +(T) }`); an unsatisfied requirement is reported **at the
   instantiation site** with "required from" lines, never as an error deep in the expanded body.
   A body is also re-checked after expansion, but errors there carry the expansion trace
   (SPEC §11.2, INV-5).
6. **Two-phase binding** (as C++): names that do not depend on a parameter are bound at the
   definition; dependent names are bound at instantiation. Hygiene (SPEC §11.2) holds: expansion
   cannot capture the user's names.
7. **Specialisation** selects the most specialised matching declaration; two equally specific
   candidates are an error. A specialisation may have a different member set.
8. **Overloads and mangling.** Template function instances are static methods of a synthetic
   holder; the instance arguments are part of the canonical signature that §7.16 hashes, so
   mangling and templates use the same machinery.
9. **Distribution.** A library template ships its definition (a versioned, serialized form of the
   CST/IR) in the jar under `META-INF/hl/templates/`, like a C++ header; instances are created in
   the consuming compilation unit. Identical instance names across jars carry identical bytes
   (same hash inputs), so duplicate classes on a class path are harmless; a different compiler
   version produces a different name, never a silent mismatch.
10. **Java interop.** Java sees an instance only through an alias:
    `type Vec3i = Vec<Int!, 3>;` generates `Vec3i` with a stable Java name (an alias of a template
    instance always names the generated class; `@private type Vec3i = …` keeps it internal).
    Instances without an alias have hashed names and are internal. There is no `@export` annotation for this.
11. **Limits (SPEC §21).** Per-template instance count, instantiation depth and expansion size
    are bounded by compiler settings with deterministic diagnostics.
12. **Generics inside templates and the reverse** both work: `Vec<List<String>, 3>` is legal
    (the argument is a concrete erased type); a generic class may hold a *concrete* template
    instance as a field.

### 8.2 Grammar impact

`TypeParam` accepts a value parameter (`Type Identifier [= ConstExpr]`) and `TypeArg` accepts a
`ConstArg` (a literal or a parenthesised expression, which avoids the `<` / `>` ambiguity of
`Vec<Int, N+1>`). Whether the declaration is a template is carried by the `@template`
annotation, not the grammar.

### 8.3 Scope of v1, and the layer above it

v1 templates are: type and value parameters, defaults, constraints, specialisation, a compile-time
`if`, exported instances. The thing you called "more abstract than generics, defines the structure
and generates the appropriate code" can go further than type substitution: *generating members
from a description* (fields from a schema, accessors, visitors) needs compile-time reflection and
hygienic code quotation. I would not put that inside templates. It belongs to the extension
layer (SPEC §9, D3: constructs that bind and lower to IR), where it is already planned, and
templates would be one of its building blocks. **Decided:** name generation ships with v1 (§8.5);
full reflection-driven member generation follows in the same compile-time language (§8.5.5).

### 8.4 Open

1. `@template` as an annotation versus a dedicated declaration head.
2. Spelling of the compile-time conditional (`\if` proposed).
3. Concept syntax and whether bounds and concepts merge.
4. Whether `fun` templates may be implicitly instantiated from argument types (deduction), as C++.

### 8.5 Templated names (decided in principle)

A template may build identifiers from its parameters, so one definition yields API-visible names:

```hl
@template class Service<T> {
    fun T create\{T}(T t) { … }        // Service<User>  has  createUser(User)
    fun List<T> find\{T}s() { … }       //                     findUsers()
}
class \{T}Repo { … }                    // class name built from T
```

1. **Splice token.** `\{ ConstExpr }` is a lexical splice. An identifier containing at least one
   splice (`create\{T}`, `\{T}Repo`, `get\{n}By\{m}`) is a *templated identifier*: its fragments
   and splices are adjacent with no trivia. `\` is not otherwise a token outside strings, so this
   cannot clash with identifiers, `$` (an identifier character) or `${ }` interpolation. In the CST
   the splice keeps its own role, so a file round-trips (INV-1) and a tool without the template
   still unparses it (INV-4).
2. **What a splice yields.** A type parameter splices as its **simple name without type
   arguments** (`User`); `\{T.mangled}` gives a flattened form for arguments (`List_String`);
   a string constant splices as is; an integer value parameter splices in decimal. Name functions
   are pure compile-time library calls: `\{lower(T)}`, `\{capitalize(s)}`, `\{T.fullName}`. The
   result must be a valid identifier, else `HL-E-TPL-BAD-NAME`.
3. **Where.** Any name position: declaration names (classes, functions, fields, parameters,
   enum constants) and references inside the template, so the template can call what it
   generates (`create\{T}(x)`). Never inside keywords, operators or literals.
4. **Names are intentionally not hygienic.** A generated name is a public API: user code calls
   `service.createUser(u)`. What is hygienic is the *rest* of the body (SPEC §11.2). Two
   instantiations of the same declaration that produce the same name in one scope are
   `HL-E-TPL-NAME-CLASH`; a generated name colliding with a hand-written member is an error, not
   an overload. Mangling (§7.16) applies after splicing.
5. **Repetition and reflection (the same compile-time language).** To generate several members
   from a list, a template takes a **parameter pack** and a compile-time loop:

   ```hl
   @template class Service<T...> {
       \for (U : T) { fun U create\{U}(U u) { … } }     // createUser, createOrder
   }
   @template class Bean<T> {
       \for (f : T.fields) { fun f.type get\{capitalize(f.name)}() -> this.\{f.name}; }
   }
   ```

   `T.fields`, `T.methods`, `T.annotations` are compile-time views of the *type model*, read only,
   deterministic, in declaration order. The evaluator (`ConstExpr`) is a **sealed subset of HL**:
   pure, no I/O, no reflection into the running program, bounded steps (SPEC §21), so a template
   cannot read the file system or change the grammar. It runs in the binding phase on typed
   information; the preprocessing layer (SPEC §8) still runs earlier and is the only place that can
   change syntax.
6. **Tooling.** The IDE must expand a template to resolve `service.createUser`; completion shows
   the instantiated names. Because the CST is lexical this does not weaken round-trip, but name
   resolution through a templated member requires the instance (an expansion is a compile-time
   artifact cached by the §8.1 key).
7. **Java.** Generated members are ordinary methods with their spliced names, so an exported
   instance (§8.1.10) shows `createUser(User)` to Java.

On your `Service[T] { create\{T}(T t) }`: I used `<…>` for template arguments, not `[…]`, because
`Foo[3] x` is already an array declarator (§3.4) and `a[i]` an index; `Vec[Int, 3] v;` would be
ambiguous with them. If you want template instantiation to look different from generics, a
dedicated marker is possible (for example `Vec#<Int, 3>`) — **open**.

### 8.6 Open (additions)

5. Spelling of the splice (`\{ }` proposed, from your example) and of `\for` / `\if`.
6. Parameter-pack syntax (`T...`) and pack expansion in argument lists.
7. The exact sealed subset and library of the compile-time evaluator (`ConstExpr`).
8. Whether template instantiation gets a call-site marker (`Vec#<Int,3>`).

### 8.7 Mixed parameters: erased and static in one declaration (proposal)

Replaces the all-or-nothing reading of §8 (one `@template` for the whole declaration).

1. Every type parameter is **erased** (generic) or **static** (template). Value parameters
   (`Int N`) are always static. `@template` on a declaration is shorthand for "every type
   parameter static".
2. **Marking** a static type parameter: `class Vec<T, \G>` or `class Vec<T, @static G>` — **DECIDED**, two
   spellings of the same thing (§8.8: `\` is the compile-time sigil and pairs with the splice
   `\{G}`). The grammar allows annotations and a `\` on a `TypeParam`. A value parameter needs no marker
   because it can only be static (a constant has no erased form; run-time values are
   constructor parameters): `class Vec<T, Int N>` has `T` erased and `N` static. `@static` on a
   value parameter (`@static Int N`) is accepted and means the same; no lint, and the formatter
   leaves it as written.
3. **The call site never changes**: `Vec<String, Int!>`. The declaration decides, so no
   call-site marker is added (answers the earlier open question).
4. **Instantiation key = the static arguments only** (plus template and compiler versions). The
   generated class `Vec$tpl$<hash>` is still generic in its erased parameters, so
   `Vec<String, Int!>` and `Vec<Order, Int!>` share one class; Java sees an ordinary generic
   `Signature`.
5. **Concreteness (§8.1.2) applies to static parameters only.** An erased argument may be a type
   variable of an enclosing generic: `class Box<T> { Vec<T, Int!> v; }` is legal when `Vec`'s
   static parameter is the second one.
6. **Name splices (§8.5) use static parameters only**; splicing an erased parameter is
   `HL-E-TPL-ERASED-NAME`. `Service<\T> { fun create\{T}(T t) … }`.
7. **Specialisation** selects on static parameters; erased ones are never part of a pattern.
8. **Mangling (§7.16)**: erased parameters follow normal erasure, static ones are part of the
   canonical signature that is hashed.
9. **Zero-boxing contract (§8.1.4)** holds for the static parameters. `Vec<T, \G>` with `G = Int!`
   is unboxed in `G`-typed fields while `T`-typed fields remain references.

### 8.8 The `\` compile-time sigil, and plurals

**`\` family (proposed spellings, idea decided):**

| Use | Spelling |
|---|---|
| static type parameter | `<T, \G>` (alias `@static G`) |
| name splice | `create\{G}`, `\{G}Repo` |
| compile-time conditional | `\if (cond) { … } else { … }` |
| compile-time loop | `\for (U : T) { … }`, also in a class body to generate members |

`\` is not otherwise a token outside strings, so the family cannot clash with identifiers, `$`
or `${ }`. `@static` stays only as the Java modifier alias and the long form of `\G`.

**Plurals and other name functions** (§8.9 supersedes the resolution order below with lexicons). Names such as `findUsers` come from compile-time functions
in the sealed evaluator (§8.5.5): `find\{plural(U)}`; `\{@plural U}` is possible sugar for the call.
`plural(x)` resolves in this order, first match wins:

1. an explicit `@plural("People")` annotation on the type (`@plural("People") class Person`);
2. a template argument override: a value parameter with a default,
   `Service<\U, String Us = plural(U)>`, so the caller may write `Service<Person, "People">`;
3. the rule table for the current locale, with an irregular-word dictionary; English by default,
   `@locale("fr")` at file level selects another table;
4. otherwise append `s`.

No rule engine is correct for English, French or Arabic (broken plurals), which is why an
explicit override exists at levels 1 and 2. The rule tables are part of the standard library
version and therefore of the instantiation key (INV-3). Companion functions: `singular`, `camel`,
`snake`, `capitalize`, `lower`, `upper`.

**Open:** whether `\{@plural U}` sugar is wanted besides the call form; locale table format.

### 8.9 Lexicons: dictionaries for generated names (proposal)

Plural forms and similar name transformations are **data**, held in named dictionaries
(*lexicons*) that the template author ships and that later code may extend.

```hl
def lexicon plural = ["Person": "People", "Datum": "Data"];     // define (the stdlib ships one)
def lexicon plural += ["Child": "Children"];                     // extend later, at use time
def lexicon Verbs  = ["Order": "Place"];                         // a template author's own lexicon
```

`plural(U)`, `singular(U)` and `Verbs[U]` look words up in the lexicon of that name. Keys are a
type (`Person`) or a plain word (`"datum"`).

1. **Append-only (decided).** An entry, once defined by any source — the type's own
   `@plural("People")`, a lexicon of the stdlib, a library, a module or the application — is
   final; code already depends on it. `+=` may only add keys that no visible source defines yet.
   Re-adding a key with the **same** value is a no-op; a different value is `HL-E-LEX-DUP`. There
   are no override layers, so layer order does not matter. Lookup order is: the type's annotation
   or a lexicon entry (unique by construction), then the locale rule table, then plain `+s`.
   A template argument override (`Service<Person, "People">`) is not a lexicon edit; it makes a
   distinct instance (item 3).
2. **A word resolved by fallback counts as defined.** When a compiled artifact resolved a key
   through the rule table or `+s`, that lookup and result are recorded in its metadata. A later
   `+=` for that key would rename already generated members, so it is `HL-E-LEX-CONFLICT`
   naming that artifact. Authors add entries **before** first use, and a library ships entries
   for its own types. All `def lexicon` declarations of a compilation are collected before any
   template expands, so declaration order inside a module never changes the result.
3. **Instance identity** hashes the *resolved names* (§8.1.1), not the dictionary: applications
   with different lexicons that produce identical names share instances.
4. **Evaluation.** `def lexicon` is an ordinary top-level declaration in the sealed compile-time
   language, not a bootstrap directive; it needs no knowledge while parsing. Entry values must be
   valid identifier fragments (`HL-E-TPL-BAD-NAME` otherwise).
5. **Determinism (INV-3).** Lexicon contents consulted are part of the build record; stdlib
   lexicon and rule-table versions are part of the compile key.

**Decided against:** replacing or shadowing an entry (it would split the identity of
`Service<Person>`). **Open:** lexicon file format for large dictionaries (a resource file merged
with `+=`).


---

## 9. Open registries: the append-only principle (proposal)

**Principle.** A *registry* that other code compiles against may **grow** but never changes what
it already says. Anything the compiler derived from it is recorded in the artifact as
*consumed*, and a later compilation may add only what does not contradict a consumed fact
(`HL-E-OPEN-CONFLICT`, naming the artifact that fixed the fact). Instances today: lexicons (§8.9,
duplicates are `HL-E-LEX-DUP`) and open enums (below). Consequences recorded, not yet specified:
a template specialisation added after an instantiation it would change is rejected, and open
type conversions (SPEC §13) follow the same coherence rule.

### 9.1 Open enums

```hl
@open enum Color { RED, GREEN }                  // in module core
enum Color += { TEAL, ORANGE }                   // in module extras: adds constants, nothing else
```

1. **Append-only.** Existing constants cannot be removed, renamed or redefined; a name defined
   twice is `HL-E-ENUM-DUP`. An extension uses the enum's own constructor and may give a constant
   a body. It cannot add fields, methods or an `implements` list (that would change the type).
2. **Visibility.** A constant exists for code only if the extending module is in its dependency
   graph; `Color.TEAL` needs that module.
3. **No ordinals.** The order depends on the module graph, so `ordinal()` on an open enum is a
   compile error; compare and persist by name. `Color.find(name)` returns `Color?`.
4. **`switch` is never exhaustive** over an open enum: `default`/`else` is required.
5. **Compile-time iteration** (`\for (c : Color.constants)`) consumes the set as seen; an addition
   in any later-compiled module is `HL-E-OPEN-CONFLICT`, as for a lexicon fallback.
6. **Runtime.** `values()` lists the constants registered by the started modules, in module
   dependency order and then declaration order; registration happens when the module starts.
7. **JVM lowering.** An open enum cannot be a `java.lang.Enum` (the JVM forbids extending one), so
   it compiles to an ordinary class implementing the marker `hl.OpenEnum`, with static constants and
   a registry. `EnumSet`, `EnumMap` and Java enum `switch` do not apply; `hl.OpenEnumSet` and
   `hl.OpenEnumMap` are provided. A closed `enum` stays a real `java.lang.Enum`.

**Open:** the `+=` spelling for the extension (consistent with `def lexicon +=`); whether an open
enum may be extended by a module *not* in the owner's dependency direction (proposed: yes, that is
the point, provided the extension module depends on the owner).

---

## 10. Quick fixes from the ShopKit example (decided)

| # | Fix |
|---|---|
| 10.1 | `@locale("tag");` is a file/module directive (grammar §2.1). |
| 10.2 | Type patterns are spelled `case is Type [name]` everywhere (switch and destructuring); a bare name is a value pattern. Java-style `case Type name` is rejected with a hint. Reason: it keeps the CST independent of name resolution (INV-2): `case Customer c` and `case DRAFT` look alike otherwise. |
| 10.3 | A declaration whose last initializer ends in a block (`Order o("x") { … }`) needs no `;`; a `;` is still accepted. |
| 10.4 | `override` is a prelude modifier alias (`@override`); Java's `@Override` is the same annotation. Optional; if present and nothing is overridden, `HL-E-NOT-OVERRIDE`. |
| 10.5 | **Tuple patterns bind.** `case (0, Int y) -> { … }` matches a tuple whose first element is `0` and declares `y` (typed, from the element) in the arm; `_` and values/ranges/regexes match without binding. A pattern that binds needs a block arm (`HL-E-PATTERN-BIND` otherwise); the subject is typed `Object` for a statement `switch`. |
| 10.6 | **`T?` is checked by a textual flow rule under `@nullsafety on`.** A `T? x` declared once and used as `x.member` before any test of `x` (`!= null`, `== null`, `is`, `??`, an assignment) is `HL-E-NULL`; `x?.member` is always allowed. It is an approximation (no branches or loops are followed, a name declared twice is skipped), a first line of defence, not the flow typing of §7.4. |
| 10.7 | **Explicit type arguments on construction:** `Repo<Customer>()`, see HL-GRAMMAR.md §6.5. |
| 10.8 | **A typed for-each declares the element type:** `for (String p : items)`. |
| 10.9 | **Packages are per file; the module's top-level functions and variables are visible from every file** (HL-MODULES-DESIGN.md, Packages). |
| 10.10 | **Primary parameters are fields; `@param` or forwarding to the superclass makes one constructor-only.** Decided against the earlier wording ("an unmarked parameter is constructor-only"): data classes are the common case and `var` on every field is noise, while the Java-record and Scala case-class reading (parameter = field) matches how every example is written. `var` is not the opt-out because it already means a mutable field with a default (`var String? email = null`); `@param` is spelled like the other markers. See HL-GRAMMAR.md §3.4. |


---

## 11. Declaration heads: `var`, `fun`, `type`, `def` (decided)

Supersedes the declaration-related parts of §1 (items 1.7 and 1.9), §3.1, §5.1–§5.2 of the grammar
as first written, and the `@lexicon` spelling of §8.9 (now `def lexicon`).

| # | Decision |
|---|---|
| 11.1 | Every declaration starts, after annotations, with one of four soft **heads**: `var` (values), `fun` (functions, constructors), `type <kind>` (types), `def <kind>` (other definitions). Annotations come before the head. |
| 11.2 | Reserved words: `import return break continue` and the literals `true false null this super`. Heads are soft: legal identifiers everywhere except at declaration position (`input(type = "text")`, `x.type`). Kind words (`package op lexicon precedence`, extension kinds) are meaningful only right after `def`, so `op` stays usable as a name; `type` has no kind word (11.4). |
| 11.3 | `var [Type] name [= init \| (args) [block]]`. The Java form `Type name = …;` is gone; a statement that starts with a type name is an expression. Parameters keep `Type name`. A primary-constructor parameter becomes a field when annotated or prefixed with `var`. |
| 11.4 | Types: only `type X`. A plain `type` is a class; every other kind is an annotation before the head: `@interface type`, `@enum type` (extension `@enum type E += {…}`), `@record type`, `@value type`, `@data type`, `@service type`, …; alias is `type X = A \| B`. There is no `class`, `interface`, `enum` keyword and no kind word after `type` (this also avoids the Haskell reading of "type class"). Primitive spellings are gone: `Int`, `Double`, … (spec D13/D14). |
| 11.5 | Constructors: `fun this(…)` (`this` cannot be a method name, so `init` stays free for Java lifecycle methods). |
| 11.6 | Operators: `def op ReturnType (pattern) body`, pattern operands `this` or `Type [name]` plus operator tokens, so binary, prefix, postfix, ternary, mixfix (`m[i, j]`) and around (`\|x\|`) all share one syntax. Chosen over symbol-named functions because those cannot express n-ary or around forms. |
| 11.7 | `def` covers operators, lexicons (`def lexicon plural += […]`), precedence groups, and extension kinds that are not types. |
| 11.8 | Modifiers are annotations only (`@public`, `@static`, `@final`, `@override`, …); no bare modifier keywords. Immutability family unchanged (`@final`, `@readonly`, `@const`, `@immutable`); `@final var` is Java's own `final var`. |
| 11.9 | `throw` is a construct, not reserved. |

Consequences: the declaration-vs-call and generics-vs-comparison lookahead at statement start is
gone (grammar §5.1–§5.2); an unknown extension kind after `type`/`def` still parses as a generic
declaration with kind, name and body, so older tools keep the CST (INV-4).

**Open:** whether extensions may register a *bare* kind head (`entity Customer { … }`) as DSL
sugar; the exact `OpToken` set for operator patterns; operator-word registration for ternary forms
such as `between … and …`.


---

## 12. Architecture contracts (proposal)

Layering and dependency rules are enforced **by the compiler** from declarations that live next to
the code, ship inside libraries, and cannot be silently weakened. Two examples that motivated this:

- *Controllers may use only services and unmarked classes (so no repositories); repositories may
  not see services.*
- From the Protos repository's own rules: `billing` and `customer-contracts` must never depend on
  each other; a module never depends on a driver; a bridge never names the core module's classes.

### 12.1 Roles: naming a set of classes

```hl
def role Controller = @controller or in "..web..";          // annotation or package
def role Service    = @service    or in "..service..";
def role Repo       = extends Repository<_> or named "*Repo";   // supertype or name glob
def role BillingCore = in module "net.thevpc.protos:protos-module-billing";
```

A role is a boolean expression (`and` binds tighter than `or`; `not` and parentheses) over
selectors:

| Selector | Matches |
|---|---|
| `@name` | classes annotated with `@name` |
| `in "pkg.."` | classes in a package; `..` means any depth, `*` one segment |
| `in module "coords"` | classes of an artifact (glob over `group:artifact`) |
| `extends T` | subtypes of `T`, transitively (interfaces included); `_` is a wildcard argument |
| `named "glob"` | simple-name glob |

Selectors only read information present in class files and source (package, annotations,
supertypes, artifact coordinates), so a role resolves identically for compiled libraries and for
the module being compiled. A class may match several roles. Within one contract the implicit role
**`Plain`** (spelled `unmarked` in messages) is every class that matches none of that contract's
named roles; Java library classes are `Plain` unless a selector matches them.

### 12.2 Contracts: rules over roles

```hl
def contract Layers {
    Controller may use only (Service, Plain)        because "controllers talk to services";
    Service    may use only (Service, Repo, Plain);
    Repo       may use only (Repo, Plain)           because "storage must not see business logic";
    Plain      must not use (Controller, Service, Repo);
}

def contract Modules {
    BillingCore      must not use CustomerContracts;
    CustomerContracts must not use BillingCore;
    slices "org.example.(*).." must be acyclic;
}
```

| Rule form | Meaning |
|---|---|
| `A may use only (R1, R2…)` | a class in `A` may refer only to classes in the listed roles (a whitelist; `A` itself is **not** implied, list it) |
| `A must not use (R1…)` | no reference from `A` to those roles |
| `A must be in "pkg.."` / `A must extend T` / `A must be @x` | placement and shape |
| `slices "pattern" must be acyclic` | the packages matched by the capture `(*)` form no dependency cycle |
| `… because "text"` | appended to every diagnostic from that rule |

**`use`** means any static reference: a supertype, field, parameter, return or type argument, an
import, a construction, a call, a field access, or an annotation. Only the dependency direction
counts (a class referring to itself or its own role is allowed when listed).

Layer sugar for the common stack, **strict** (each layer may use only the next one down, plus
`Plain` and itself) or **relaxed** (any lower layer):

```hl
def layers App strict { Controller > Service > Repo }
```

### 12.3 Semantics

1. **Checked at compile time**, after binding and before lowering, over the whole module and the
   metadata of dependencies. Diagnostics (`HL-E-CONTRACT`) carry the offending reference's span,
   the rule's name and span, the `because` text, and the roles of both ends (INV-5).
2. **Contracts only grow.** They follow the open-registry principle (§9): a contract exported by a
   dependency applies to every class of its dependents that matches; a dependent may **add**
   contracts or tighten, never remove or loosen one. An `@export`ed contract is part of a
   library's public surface and is recorded in its metadata.
3. **Waivers are explicit and counted.** A violation is accepted only by
   `@allow(Layers, "reason", until = d"2027-06-30")` on the class or member; the reason is mandatory,
   the date optional but warned when past, and every waiver appears in the build report.
4. **Severity** is `error` by default; `@warn` on the contract downgrades it to a warning for
   adoption in an existing code base (compare `@nullsafety`).
5. **Templates.** An instance is checked as the code it expands to; roles derive from the
   template's annotations and supertype (carried to every instance) and from the instance's
   package. A violation inside generated code is reported at the template and at the
   instantiation site (INV-5, SPEC §11.2).
6. **Dynamic boundaries.** `.#` calls and reflection cannot be checked statically. A contract may
   say `A must not use dynamic;` to forbid the escape in a role, and the report lists dynamic call
   sites per role. Run-time enforcement is out of scope for v1.
7. **Java interop.** Java classes are classified by the same selectors; contracts never alter Java
   code, they only judge references from the module being compiled.
8. **Tooling.** `hl check --contracts` prints the role of every class and the dependency edges
   between roles (for CI and review); the IDE shows violations inline with the rule text.
9. **Complements, not replaces, visibility** (`@private`, JPMS-style exports): visibility is a
   per-declaration language rule, contracts are architecture policy over sets of classes.

### 12.4 Open

1. Roles for top-level functions and values: they have no class, so they take the role of the
   implicit file class (proposed) or of the package.
2. Whether `use` should have finer relations (`call`, `construct`, `extend`, `import`) — proposed as
   an optional `via` suffix (`Repo must not use Service via import`).
3. Rule forms beyond dependency and placement (for example "must not declare `var` fields");
   proposed for a later version so the compile-time evaluator stays small.
4. Whether contracts may be defined in the sealed compile-time language (`ConstExpr`) for custom
   selectors.

### 12.5 Relation to C++ `friend`, and template instances

`friend` and contracts are related but sit on different axes:

| | C++ `friend` | HL contracts |
|---|---|---|
| Direction | **grants** access to non-public members | **restricts** (or whitelists) which roles may refer to which |
| Declared by | the class being accessed | a policy declaration, outside the classes |
| Names | specific classes or functions | roles: sets chosen by package, annotation, supertype, module |
| Judges | access to non-public members | any reference, public ones included |

Where they meet is a *role-scoped* grant, the tuned friend: a declaration may be visible to a role
instead of a named class, `@visibleTo(Storage) var Long rowVersion;`. A waiver is the opposite
tool: an explicit, reasoned, counted exception to a restriction. `@visibleTo` is **open** (§12.4);
it would be checked with the same role resolution, so the two features need no new machinery.

A template instance is matched by the **template's** annotations, supertype and simple name
(`Repo` matches `named "*Repo"` for every `Repo<…>` instance), and by the package of the
instantiation for `in "…"` selectors.

### 12.6 Packaging: an opt-in, first-party extension pack (decided in principle)

Roles, contracts, layers, `@allow` and `@visibleTo` are **not core syntax**. They ship as the
first-party pack `contracts` (illustratively `net.thevpc.hadralang:hl-contracts#1.2.0`), activated
per project or file with the existing directive:

```hl
def syntax "net.thevpc.hadralang:hl-contracts#1.2.0";
```

**Tiers of extension.** The SPEC's extension packs (§9) now come in two kinds:

| Tier | Versioned with | SPI it may use | Examples |
|---|---|---|---|
| prelude | the compiler, always on | internal | `if`, `for`, `switch`, operators, `step` |
| first-party pack | the compiler release, opt-in | the **internal** SPI (tightly coupled) | `contracts`; candidates: lexicons, open enums |
| third-party pack | its own release | the **stable** SPI only | user DSLs |

A first-party pack may be released only with a compiler that implements the internal hooks it uses,
which is what "tightly coupled" means; a third-party pack never sees them.

**What the core must provide so the pack can exist** (the hooks, not the feature):

1. **Kind registration** for `def <kind>` and its grammar (the `ExtKind` slot already in the grammar),
   active only where the pack is activated; an inactive pack leaves `def role …` an unknown kind,
   which still round-trips as a generic declaration (INV-4) and is reported as "activate the pack".
2. **Symbol-model queries** for selectors: a class's package, annotations, supertypes, module
   coordinates, and its references (the dependency graph), for source and for class files.
3. **A verification phase** after binding and before lowering (SPEC §4 stage 5) that packs may add
   checks to, with stable diagnostic codes and spans (INV-5).
4. **A visibility hook** in member resolution, consulted when a reference targets a member the
   normal rules reject (needed by `@visibleTo`).
5. **Persistent metadata**: a place in the class-file metadata for roles, exported contracts,
   waivers and visibility grants, so separately compiled code is judged by the same facts
   (the open-registry principle, §9).
6. **Coherence queries** over dependency metadata (contracts only grow, §12.3).

### 12.7 `@visibleTo` (specified, belongs to the pack)

`@visibleTo(Role)` on a declaration lets classes in that role refer to it although its normal
visibility would forbid it: the role-scoped friend.

1. **The owner grants.** The annotation is on the member (or class) being exposed, as `friend`
   is declared by the class that is accessed. A contract elsewhere cannot widen another class's
   visibility.
2. **It widens, never narrows,** and only to the named role. It applies to `@private` and
   default-visibility members; the role must be declared (`def role`) and in scope.
3. **Checked like any reference:** an access from outside the role is the usual visibility error,
   reported with the grant in the message ("visible only to role Storage").
4. **JVM lowering.** The JVM has no friend, so a granted member is emitted with a mangled name
   (`rowVersion$hlv`, the same idea as §7.16 and Kotlin's `internal`) plus `@HlVisibleTo("Storage")`
   metadata; HL compilers resolve it through the metadata, and Java callers do not stumble on it.
5. **Not a waiver.** A waiver is an exception to a restriction recorded by the *accessor*, with a
   reason and optional expiry; a grant is a standing, owner-declared widening. Both are listed in
   the build report.
6. **Interplay with contracts.** A grant does not override `may use only` / `must not use`: a
   role that is forbidden to use a class stays forbidden, with or without the grant.


## 13. Constructs are defined by libraries (decided direction, from `TODO.md`)

| # | Item | Decision |
|---|---|---|
| 13.1 | Goal | The language provides the **means** to define constructs; `if`, `for`, `while`, `switch`, quantifiers, `try`-like blocks are instances of it. Authors must be able to add their own later without compiler changes. **DECIDED** |
| 13.2 | Overridable standard constructs | `if`, `for`, `while`, `switch` are overridable by static type of the subject; branches and conditions are lazy and declared lazy in the signature; `break`/`continue`/`return` and mutable captured locals keep working; overrides are imported and lexically scoped. **DECIDED** (SPEC §9.6) |
| 13.3 | Lowering | Definitions declare a strategy: **inline** (target default; bodies expanded, so non-local exits and captures work), **call** (lambda thunks; no non-local exits; implemented for `if`), **IR template** (needs OD-02). **PROPOSED** |
| 13.4 | `for` value | `x = for i:src body` maps when used, forEach when discarded; `yield` retained; `yield *xs` splices; custom `for` opts in via an emitter parameter. **DECIDED:** `yield` stays; the rest **PROPOSED** (SPEC §9.7) |
| 13.5 | Quantifiers | One library-defined syntax `op(v : domain [if c], … ) -> body` with `;` options; ASCII aliases; bodies optionally as expression trees. **DECIDED** (one syntax); details **PROPOSED** |
| 13.6 | Ranges | A range is a value holding bounds; `by` stepping, default step 1, `n..1` empty; zero step an error. **PROPOSED**; spelling conflict with `step`/`count` (7.x) is **OPEN** (OD-25) |
| 13.7 | Conditions | `if a b else c` allowed (7.7, lenient split rule); the same rule applies to `for` heads and the other constructs |


## 10.11 Caret, power and the compile-time constructs outside templates (2026-12-26, decided)

- `^` is **xor** (integers and booleans), `^^` is **power**, right-associative, binding tighter than `*`. `**` is reserved for a scalar
  (dot) product and is not an operator yet. `^=` is xor-assign. Power of two integers is exact (`2 ^^ 10` is `1024`), any `double`
  operand makes it `Math.pow`. Both the v1 dialect and the legacy dialect follow this (the legacy `real^2` meant power: it is `real^^2`
  now). The superscript form `x²` is `x ^^ 2`.
- `\for (x : list) { … }` and `\if (cond) { … } \else { … }` are evaluated **everywhere** (plain class bodies, function bodies, top of a
  file), with no parameters: the lists are literals `[1, 2, 3]`, ranges `1..3` / `0..<n`, and `Cls.fields` of any class in the project;
  the splice is `\{expr}` inside the block. Outside a `\for`/`\if` an ordinary `\{` is left alone.
- Decided, not built yet (see HL-SYNTAX-PACKS-DESIGN.md): `def precedence` with relative levels and numeric offsets (`add+1`),
  `def syntax` packs from a jar or a local source folder, and anonymous classes.
