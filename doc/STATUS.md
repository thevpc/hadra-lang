# Hadra Lang — status, measured (2026-12-24)

Read this before starting a project. It says what was *run*, not what the specs promise.

## 1. Which language is implemented

The compiler in `build/hadra-build-tool` implements the **legacy dialect** (the one in
`src/test/resources/net/hl/test/compiler/success`): `fun`, `init(...)` constructors,
`class A : B`, `$"…"` interpolation, `int[10] a(2)`, `@(private static)`, … .

**Standard Dialect v1** (`spec/HL-DIALECT-V1-DECISIONS.md`, `spec/HL-GRAMMAR.md`, `spec/HL-MODULES-DESIGN.md`) is being brought in **as a front end that rewrites the source text into the
legacy dialect before parsing** (`HDialectV1`). A project is v1 when any of its files starts with a header construct (`def module`, `def deps`, `@auto def deps`, `def package`, `def import`, §2.3) or declares `@dialect prelude;` (§2.1);
then all its files are (a module shares a dialect), otherwise nothing is touched. **All the examples in `doc/examples` are v1** and are checked by `TestExamplesCompliance`
(module block first, poms in sync, none of the replaced syntax left). What is read today:

| v1 | read as |
|---|---|
| `def module "g:a#v" { deps {…} props {…} versions {…} repositories {…} info {…} modules {…} maven {…} }` | parsed completely (`HModuleBlock`: scopes `for test/runtime/provided/optional`, `without`, classifiers, `?packaging=pom`, `?=` defaults, `!` exclusions, text blocks, `\${`); a bad coordinate or a repeated section is an error. The backend gets `package <pkg>:<artifact>#<v> { import package g:a#v for scope; … }` (the `package a.b;` statement, else the group, is the Java package; a dependency with no version, i.e. managed by `versions`, is not imported; `-Dhl.skipDeps=true` imports none, for offline builds) |
| `hl sync-maven` / `hl check-maven` | `HSyncMaven sync|check <dir>` (`java -cp … net.hl.compiler.module.HSyncMaven`): a standalone `pom.xml` beside every file whose module block has coordinates: GAV, `jar`/`pom` packaging (`pom` + `<modules>` for an aggregator), props, BOM imports and managed versions in `dependencyManagement`, repositories (`@id`, `@releases(false)`), `info`, `hadra-maven-plugin`, and the raw `maven { … }` fragment merged (its plugins join the generated ones); `check` lists the poms that drifted. The examples' poms are committed. `${name}` in a dependency coordinate is expanded from the module's `props` (and `project.version/group/artifact`; an unknown name is `HL-E-PROP`) for the backend header; the blocks of all the files of a project are one module: their dependencies merge (widest scope wins), two versions of one `group:artifact` are `HL-E-DEP-CONFLICT` naming both files, two identities `HL-E-MODULE-IDENTITY`. `hl deps [dir]` prints the merged list with the file of each entry (a directory with its own `module.hl` below is another module); `hl sync-maven`, `hl check-maven`, `hl deps` and `hl check --contracts <files>` (the role of every class and the edges between roles) are subcommands of the `hl` tool (`build/hl`, `HLMain`) |
| `type A(..) : B {…}`, `@interface type I`, `@enum type E`, `@record type R(..)`, `@value type V(..)` | `class` / `interface` / `@enum class` / `@value class`: the kind is an annotation, `type` is the only declaration head (SPEC D13); `type class`, `type interface`, `type enum`, `type alias` are `HL-E-OLD-SYNTAX` |
| `type Id = T;` | an alias: the declaration goes and every use of the name is the target type |
| `def package a.b;` | `package a.b;` (the backend's header; `package a.b;` is `HL-E-OLD-SYNTAX`) |
| `def deps "g:a#v";`, `def deps { … }`, `@auto def deps …` | a module fragment (any number, any file, merged with `def module`); a project made of `def deps` alone is an anonymous module `hl.script` |
| `def import a.b.*;` in a package file, `def syntax X;` | package: whoever writes `import p.*;` also gets the `def import` lines of `p`; module file: the default environment of the module, written to `META-INF/hl/env.hl` of its jar and applied to a project that depends on it with `@auto def deps` (`HLCli`) |
| `var Map<K, V> m();` | the default implementation of an interface type: `Map`→`HashMap`, `List`→`ArrayList`, `Set`→`HashSet`, … (SPEC §12.8 rule 7) |
| `fun this(Int x) -> this(x, 0);` and `fun this(…) {…}` | `init(int x) { this(x, 0); }` |
| `var Int b = 4, c = 5;`, `var Customer ana("c1");`, `var List<Int> xs = …`, `var (a, b) = …` | one declaration per variable; `var x = …` unchanged |
| `Int Long Bool Double Float Char Byte Short Void` | the primitives (`Integer`, `Boolean`… as a type argument or a qualifier: `Double.parseDouble`) |
| `String? s` | `String s` (nullability is not checked) |
| `def op Money (this + Money other) body`, `(this * Int)`, `(this < Money)`, `(-this)`, `(Int * this)` | `fun Money plus(Money other)`, `mul`, `lt`, `minus()`, `_reverse_mul(int)` (an unnamed operand is `value`) |
| `fun Bool String.isBlank() -> length() == 0;` | an **extension function**: the module function `isBlank(String $this)`; `s.isBlank()` finds it, `this` is the receiver and what is not found in scope (`length()`) is looked up on it |
| `c ? a : b` (nested too) | `(if (c) a else b)` |
| `switch (x) { case A, B -> e; case 0..<10 -> f; default -> g }`, as a value or a statement; `case 2, 3:` | arrow cases never fall through; a value switch tests each case in order (`==`, `contains` for a range, `equals`) |
| `@static @abstract @final @private @public…`, `@(private final)`, `@override` | the modifier words; `@override`/`@Override` is validated (`HL-E-NOT-OVERRIDE`) |
| `@const @readonly @export`, `@nullsafety`, `@locale` | `@const` rejects mutable library and project types, `@nullsafety` checks branch-scoped textual flow, `@locale` is still dropped; `@value`, `@open`, `@template`, `@allow` do something, see below |

* **Merge and follow-up (2027-01-01, built)**: the compiler update and the module-split/IDE branch were reconciled (the strict `HDialectV1.normalize(text, strict)` overload, `PROJECT_HAS_IDENTITY`, implicit imports and the extension pass all coexist). Compiler features added on top: **`by` ranges** (`a..b by n`, rewritten to `HDefaults.rangeBy`; positive/negative steps select the direction, a step pointing away is empty, zero is an error; works in ranges, loops and quantifier domains; `HDefaults.appendAll` supports collection and array splices) and **`yield *xs`** in a `for` expression (splices an `Iterable`, array, `CharSequence`, `IntRange` or stream; tests `forExpressionSplicesYieldedCollections`, `dialectV1RangeBySupportsDirectionAndPrecedence`, `quantifierDomainAcceptsByRanges`). The LSP now locates `HL-E-OLD-SYNTAX` diagnostics on the offending token and offers rewrite quick fixes (`package`→`def package`, `type class/interface/enum/alias`, `@use syntax`, `import package`), used automatically by both IDE plugins. The NetBeans plugin prepares Standard Dialect v1 in its local parser/indexer with source-offset mapping (diagnostics, semantic highlights and AST completion stay exact), indexes v1 project types, and completes primary constructor fields; the IntelliJ plugin advertises the complete Hadra semantic token legend and maps the extra token types. The compiler-backed IDE model moved to a shared `hadra-lsp-core` module (`ide-support/lsp-core`) used by both the LSP server and the NetBeans plugin, keeping LSP4J out of the IDE plugin runtime. The NetBeans plugin now has compiler-backed Refactor > Rename (symbols, packages, files; multi-file edits, file moves and undo), Find Usages (editor and file nodes), Go to Declaration / Type Definition / Implementation actions, and fallback Go to Symbol / Go to Type providers when no LSP session is active; the LSP server also resolves workspace symbols from `module.hl` anchors.

* **SPEC-completion batch (2027-01-01)**: `@override`/`@Override` is checked (`HL-E-NOT-OVERRIDE`); optional-parentheses/C-style `for`, tuple-of-iterables loop targets, multiple iterable binders, for-expression last-expression bodies, typed quantifier binders and glyph aliases (`∑ ∏ ∫ ∀ ∃`) work; branch-scoped null-flow checks and `hl.nullsafety` (`on`) apply; `@const`/`@immutable` reject mutable project-declared types; mixed switch clause forms are rejected (`HL-E-SWITCH-MIXED`); module jars carry `META-INF/hl/module.tson` and `META-INF/hl/index.tson` and a `Main-Class` when one main exists, and module builds write `target/sbom.json`; `@publish` repositories become `<distributionManagement>`; collection-of-tuples loop targets, no-parentheses `for` value forms, generic array literals, null-safety `warn` mode and `@locale`/`hl.locale`/`@plural` template plural rules work; a generated workspace module runs its HL JUnit test through `hl test` and publishes to a local `@publish` repository; deep `@const`/`@immutable` checks follow type aliases and inferred `@const var` constructors; value `for` expressions accept several iterable binders with a filter and work nested inside larger expressions; switch expressions require a default arm (`HL-E-NO-DEFAULT`) unless an enum switch covers every constant, and enum switches accept comma-separated labels; quantifier declared binder types are checked against the domain (`HL-E-QUANTIFIER-BINDER-TYPE`); `@final` inherited methods reject overriding (`HL-E-FINAL-OVERRIDE`); module SBOMs include purls, resolved hashes and origin/version-source metadata, and workspace builds emit a merged SBOM.

**What the front end does beyond the table** (each is a test in `TestEndToEnd`, `dialectV1*`, and all together run in `TestExampleShopkit`):

* **`@value type class N(…)`** implements `net.hl.lang.ValueObject` and gets `equals`/`hashCode` over its constructor fields; `a === b` is `HDefaults.identical`: the same object, or two values of a `@value` class that are equal.
* **Standard Dialect v1 of 2026-12-28 (built; `TestStandardDialectSyntax`, `TestHLCli`)**: the surface of SPEC D13 to D15 is **normalised** (`HDialectV1.normalize`, strict on what the user wrote) into the spellings the passes below read: `type X` is a class, kinds are annotations, `def package`, `def deps` / `@auto def deps`, `def import`, `def syntax name;`; the old spellings are errors with the replacement named. `yield` gives the value of a switch arm (arrow blocks and `case A: yield v;`). `var Map<K,V> m();` builds the default implementation. Annotations of libraries (`@Test`) resolve through the imports; annotation values of type `char` and primitive arrays are indexed. `HL` accepts `JAVA` alone (generation without javac) and indexes the class path items it is given.
* **The `hl` command line (built; `HLCli`, doc/spec/HL-CLI.md)**: `new`, `build`, `run`, `test`, `clean`, `deps`, `check`, `sync-maven`, `check-maven`, `publish`, exit codes 0/1/2/3; a workspace builds its modules in dependency order (the output of a module is on the class path of those that depend on it); the dependencies of a module or a script are resolved by Maven (`dependency:build-classpath`) and put on the class path; `hl test` and `hl publish` generate the poms and run Maven (JUnit Platform through Surefire, `hadra-maven-plugin` goals `hl` and `hl-test`; reports in `target/surefire-reports`). The generated pom depends on the runtime library and binds both goals. The flag-only form still works with a deprecation warning. **Not tested here**: `hl publish` (no repository), `hl new --workspace` then `hl test` of every module, the shell completion.
* **Batch of 26 feature snippets (2026-12-27, `TestSnippets`, `src/test/resources/net/hl/test/snippets/*.hl` + `.out`)**: try-with-resources, a `@value` record, enum constants with bodies, sealed-like `is` switches, regex, `java.time`, executors/atomics/`@synchronized` threads, `Optional`, nested collectors, interface default `A.super.m()`, inner classes, bounded generics, `StringBuilder`, `BigDecimal`/`BigInteger`, exceptions with multi-catch, sized arrays (`Arrays.deepToString`), labels, strings, chars, map operations, static initializer blocks, `instanceof` patterns, curried lambdas. Fixed on the way: **a `static { … }` block did not compile**; **curried lambdas (`a -> b -> a + b`) crashed the resolver**; **`Char` arithmetic** (`c + 1` was ambiguous among int/long/float/double, `Int i = 'a'` had no conversion); **`int[][]` was not an `Object[]`** (`Arrays.deepToString(m)`); **a variable-arity instance method lost every argument but the first** (`"%d-%s".formatted(3, "z")`); **`java.math.BigDecimal("1.1")`** (a constructor called by its qualified name; the name becomes an import); **enum constants with a body** (`ADD { fun Int apply(…) … }`); **`A.super.m()`**; **`Outer.this`** was not transformed by the Java stage; **`ArrayList(list)` / `TreeMap(m)` / `new TreeMap<>(m)`** infer their type arguments from the constructor argument (they were raw: elements were `Object`); nested collectors (`groupingBy(…, mapping(w -> …, toList()))`) type the inner lambda; a `@value` class gets a record-style `toString` (`Pt(x=1, y=2)`) unless it declares one. Known limit: `Comparator.comparing(String::length).reversed()` (a method reference with no target type: write `(String w) -> w.length()`).
* **Eleventh stress project (2026-12-27)**: static members, a nested class used from top-level code, `List<? extends Shape>`, `<K, V extends Comparable<V>>`, varargs of `Object`, an interface with a static method, a `Char +=`. Two real bugs: **any class that declares a nested class made the indexer loop for ever** when top-level code used it (`HIndexedClass` walked `type.getDeclaringType()` instead of the enclosing class's: the compile never ended, so a program with a nested class could not be compiled at all), and `long big = Integer.MAX_VALUE;` generated `Integer.((Number)MAX_VALUE)` (a dot and its right operand share one element, so the implicit conversion was applied twice; now once, around the dot). `val` does not exist (HL-GRAMMAR §3): `@final static var String PREFIX`.
* **Tenth stress project (2026-12-27)**: a tokenizer and an expression parser written with local classes (`Num`, `Bin : Node` declared in the parsing function), lambdas that share and assign a captured `Supplier`, an enum-keyed `groupingBy(…, TreeMap::new, counting())`, a `switch` over a `Char`. Two fixes: `default -> throw X(…);` (a switch arm that throws, HL-GRAMMAR §7) did not parse; and the receiver of a call (`expr` of `expr.get()`) is not among its node's children, so a local captured only through such a receiver was never boxed (the analysis now walks `HXInvokableCall.getBase()` too). Array creation is the declarator form (`var T[n] x`), `new Supplier[1]` is not HL.
* **Closing the open list (2026-12-27, built)**: **local named classes** (`type class Local(…) : Parent { … }` in a function body: found by name in its block, printed as a Java local class that captures the enclosing locals, no access modifier; the empty primary constructor `Twice() : Step("t")` now calls the parent's constructor); **call-style anonymous classes** (`Runnable() { … }`, `Comparator<String>() { … }` after `= ( , ? -> return` or a `:` that is not a class header); **assigned captured parameters** live in a `Cell` too (the parameter arrives as `name$p`, the body starts with the cell); **user prefix operators** (`def op Bits (~~ this)`, method named by its characters, level of the prefix operators) and every postfix spelling (`(this ???)`); **hygiene** (`\$tmp` in an expansion is `tmp$hN`, one `N` per expansion); **Java hooks** (`HSyntaxHook`, loaded through Nuts' `NServiceLoader`, the JDK's only when there is no workspace to ask: `pack()`, `trigger()` word, `expand(text, start)` returning the covered end and the replacement, enabled by `def syntax "pack"`); **pack versions** (`def syntax "name#1.2"` is checked against an optional `// @version 1.2` line of the pack; a coordinate the class path lacks is fetched through Nuts); a subclass instance reaches the **fields of its parent** (`b.n` where `n` is a primary parameter of the parent: it was refused unless the child redeclared it). User operator declarations also reach the language server (it goes through the same `preprocessSourceTexts`). Error positions inside a form's expansion are exact to the line (the lines a form spanned are kept) and to the expansion's text for the column.
* **Ninth stress project (2026-12-26)**: the new features together (user operators in a precedence group, a `def syntax` form, an anonymous `Handler<String>`, a mutable captured local, `do … while`, a text block, `^`/`^^`) compiled and ran as predicted on the first attempt. Two fixes it prompted: `for (x in xs)` was a parser `NullPointerException` (the head has no `:` or `=`); it is `for (x : xs)` now (the front end reads `in`), and a malformed head is `X154`. A user operator spelling may not contain `.` (the backend's operator names have no word for it). A form's captured expression stops at `;`, so an expansion that wraps a statement writes its own `;` (`{ if (!(\\c)) { \\body; } }`).
* **Syntax forms and packs (2026-12-26, built: layers L1 partly, L2)**: `def syntax query { from \x:id in \src [where \cond] [orderby \key] select \out } => { \src.stream()\?cond{.filter(\x -> \cond)}… };` declares a form (`HSyntaxForms`, a pre-pass on the raw texts, before the dialect rewrite and the template expander). Pattern: literal words/symbols, `\name` an expression (up to the next literal the pattern may continue with, or a `; , ) ] }` of its own depth), `\name:id` one identifier, `[ … ]` optional; the first element is the trigger and must be a literal. Expansion: `\name` is the captured source, `\?name{ … }` is kept only if that capture was present; forms expand inside each other (depth 12). The lines a form spanned are kept as blank lines. **Packs**: `def syntax "name";` reads `META-INF/hl/syntax/name.hl` from the class path (a jar), a coordinate `g:a#v` is looked up by its artifact (`a`), `def syntax path "dir";` reads every `.hl` of a folder; a pack holds `def syntax` declarations (and nothing else yet); an unknown pack is `HL-E-SYNTAX-PACK`, a first-party `net.thevpc.hadralang:*` coordinate that has no resource is the compiler's own (`hl-contracts`). User infix symbols and `def precedence` (the L1 lexicon) are in the previous entry. **Repetition**: `{ where \\cond }*` in a pattern matches the group zero or more times, and `\\*{ .filter(\\x -> \\cond) }` in the expansion is repeated once per pass with that pass's captures (one repeating group per form). A pack named by a coordinate the class path does not carry is fetched by the module system (Nuts `NFetch`, not exercised by the tests, which run with `hl.skipDeps`) and read through a loader over its jar; `-Dhl.syntax.jars=a.jar:b.jar` adds pack jars that are in no repository (tested with a generated jar, including the `// @version` check). The offset maps of the expansion are composed with the dialect's (`MappedText.composeWith`), so the language server's positions after a form are exact; inside an expansion they point at the form. **Not done**: mapping a position inside an expansion to the captured source it was copied from.
* **User infix operators and `def precedence` (2026-12-26, built)**: `def op Money (this <+> Money other) in pipe { … }` declares a binary operator with a spelling of the user's own (any run of `& | + - * / ^ ~ ! < = > $ # % : ?` that is not a standard operator); the method is named by its characters (`<+>` is `ltplusgt`, the backend's own scheme) and the use `a <+> b` parses like any operator. `def precedence pipe { above add; assoc left; }` positions a group: `above X` / `below X` / `with X` (or `at X`), `X` a standard group (`or and bitor xor bitand equality relational shift add mul power`, with aliases) or another group of the project, with an offset in slots of 10 (`add+1`, `mul-2`); `assoc left|right|none` (`none` parses as left). A symbol with no `in G` parses at the level of `+`. Mechanism: `HDialectV1.beginProject` collects groups and spellings, `HadraLanguage.declareUserInfixOperators` puts them on every language (a pattern of its own, `UserOperators`, ordered before the standard operators: a word added to the standard list would shift the token ids the parser knows), `DefaultJParser.isRightAssociativeOperator` is the grouping hook. Limits: the declaration is global to the JVM's languages (a later project declaring the same spelling at another level replaces it; two files of one project declaring it in two groups is `HL-E-PRECEDENCE-CLASH`); prefix/postfix user symbols other than the existing `postfix`/`around` shapes are not done; the LSP path does not declare them.
* **Anonymous classes and captured variables (2026-12-26, built)**: `new T(args) { members }` (v1: the front end keeps `new` only when a body follows; legacy `new` is not a keyword) is parsed as the class `Anon$N : T(args) { members }` wrapped in `HNAnonymousNew`, typed as its parent (`var r = new Runnable() {…}` is a `Runnable`), and printed **in place** as a Java anonymous class, so javac does the capturing, `Outer.this` and the naming. Works in function bodies, field initializers, arguments, and nested; class parents take constructor arguments, generic parents keep their type arguments. A local that a lambda or an anonymous class captures **and** something assigns (`=`, `+=`, `++`) lives in a `net.hl.lang.Cell<T>` (`n.value` everywhere, decided: auto-box); parameters and loop variables are not boxed. Local named classes and call-style `T(args) { … }` are built too (see the entry of 2026-12-27).
* **Decisions of 2026-12-26 (built)**: `^` is xor and `^^` is power (right-associative, above `*`; `**` is kept for a scalar product): integers exact, `double` through `Math.pow`; `^=` and boolean `& | ^` exist; `>>` and friends were already there. A default precedence for `^= &= |= <<= >>= >>>=` was missing in jeep, so a compound xor never generated. `\for`/`\if` are evaluated outside templates too (`HTemplateExpander.renderStatic`): list literals `[1,2,3]`, ranges `1..3`/`0..<n`, `Point.fields`, `+ - *` and comparisons inside the expressions. `s += x` on a `String` was refused (`failed to match method +=(String,String)`); it is Java's own compound assignment now. `groupingBy(s -> s.length())` keeps its key type: a call that is an argument of another call waits while its own result still has a variable only its lambda can bind, receiver type arguments (`Stream<String>.collect(…)`) feed the argument's expected type, and the update reaches the enclosing dot node.
* **Eighth stress project (2026-12-26)**: `"""` text blocks (the content starts on the line after the opening delimiter, common indentation and trailing blanks go, a closing delimiter alone on its line ends the text with a newline; rewritten to an ordinary literal, the block's lines kept as blank lines so error positions hold). An expression lambda is compatible with a `void` functional interface whatever it returns (`bus.on("k", e -> seen.add(e))` for a `Consumer`); when both a `void` and a value-taking interface fit (`submit(Runnable)` against `submit(Callable)`) the value-taking one wins by a cost penalty on the void one (jeep `getAssignationCost`). An interface-typed receiver answers the methods of `Object` (`set.toString()`, `Set` does not declare it). `List<E>` with an `E` nothing bound (`List.of()` as an argument) is assignable to any `List<X>` (jeep `AbstractJType.isAssignableFrom`). `init` is a keyword (`fun void init()` does not parse).
* **Seventh stress project (2026-12-26)**: `a.b()[i]`, `a.f[i]` and `a.f[i][j] = v` did not compile at all (the postfix bound to the member name, `a . (f[i])`): `HFactory.createDotMember` now applies the postfix to the dotted expression. `throws X, Y` after a parameter list is accepted and dropped (HL has no checked exceptions). A user exception that derives from `Exception` is generated as a `RuntimeException`: bodies rethrow checked exceptions wrapped, so `catch (MyError e)` could never match and javac refused it. A primary parameter is only constructor-only when it is the whole argument of the superclass call (`: Account(id, balance)`): `: Exception("short by " + missing)` computes from it and the parameter stays a field. `for (Int x : Countdown(4))` over a source-class constructor call crashed the Java generator (null element). `-Dhl.trace=1` prints the stack of an `X000 unexpected error`. Type patterns are `case is Integer i if i > 10 ->` as the grammar says (Java's `case Integer i when …` is not HL).
* **Sixth stress project (2026-12-26)**: `do body while (c);` (front end: `{ boolean __doN = true; while (__doN || (c)) { __doN = false; body } }`, so `continue` still reaches the test; the copied condition does not get the other rewrites) and labeled loops (`outer: for … break outer;`, rewritten to the backend's numeric form). The numeric form `break N`/`continue N` was parsed but **printed as a bare `break`**; it now leaves/continues the loop N+1 levels up (`break 0` is the plain one) through a Java label the generator adds to the target loop (`HL-E-LEAP` when fewer loops enclose it). `: Visitor<Int>` keeps its type arguments in the type model (`HIndexedClass.getSuperTypeArguments`, `JTypeFromHIndex.resolveParents`), so `l.accept(this)` infers `R` from the supertype; a primitive return type that implements a method returning a type variable is boxed (`fun Int num(Int v)` of `Visitor<Int>`). A cast binds like a prefix operator (`(Int) c + 1` casts `c`; before it cast the whole rest of the expression). `var m = stream.collect(Collectors.groupingBy(s -> s.length()))` no longer crashes: a library type variable no argument bound is erased to Object when the variable's type is declared (full nested inference of the lambda result is still missing), and a type argument that names nothing is Object in `DefaultJTypes.forNameOrNull`. `print(x)` exists, `println()` prints the newline.
* **Fifth stress project (2026-12-26)**: a generic supertype without arguments (`: Comparable<Point>`) is parsed (the type arguments are kept as text on `HNExtends` and printed by the Java generator); `HashMap<String, Int>()` drops its type arguments for any type-like name, not only project generics (template classes stay excluded); `fun Boolean|Integer|Character` return types are the primitive so `fun Boolean equals(Object o)` overrides; `& | << >> >>>` exist on `int`/`long` (`HJavaDefaultOperators`; `^` is `pow` in HL, there is no integer xor spelling yet); `Long` literals keep their `L` (`1L << 40` was an int shift) and `Float` literals their `f`; a field initializer that reads a primary parameter (`var Int[h][w] cells;`) now runs in the constructor after the parameters are assigned (before, `h` and `w` were still 0). Sized arrays are the declarator form `var T[n][m] x;`; `new int[h][w]` is not HL.
* **Primary constructors**: every primary parameter is a field (decided: HL-DIALECT-V1-DECISIONS §10.10). A parameter is constructor-only when it is marked `@param` (the front end rewrites it to the backend's `@ctorparam`) or forwarded to the superclass constructor (`type class Savings(String id, Int balance, Int rate) : Account(id, balance)`: the superclass owns the field, a second one shadowed it). The initializers of the instance fields of a class with a constructor-only parameter run in the constructor (Java field initializers cannot see constructor arguments). Naming a `@param` parameter inside a function body is `HL-E-PARAM-MEMBER` (textual check; a function parameter of the same name shadows it). `: E(id)` calls the superclass constructor first; an explicit `fun this(…)` of the same shape wins over a generated defaults overload; `type class P(…) : E(id);` is a class with an empty body.
* **Default parameters** `fun f(Int a, Int b = 2)` become overloads that call the full function (member functions, top-level functions, constructors; not extension functions). `[@export] type alias N = T;` is replaced at its uses (same file).
* **Method references** `Type::name`, `Type::new`: the arity is read from the declaration (the classes of the project, else reflection on the imports) and the result is a lambda `($a1, …) -> …`.
* **Receiver lambdas** `R.() -> V body` (parameter type `Consumer<R>` / `Function<R,V>`; `x.body()` calls it), **trailing blocks** `f(args) { … }` / `f { … }`, and **initializer blocks** `var T x(args) { … }`: inside the block a bare call to a method of the receiver's class is made on the receiver, the innermost receiver that has the method winning.
* **Prefixed literals** `d"…"` `t"…"` `p"…"` (date, time, regex pattern), **dynamic call** `o.#("get" + n)(args)` (`HDefaults.dynamicCall`: by name and arity at run time; `getX()`/`isX()`/`setX(v)` fall back to the field), **range modifiers** `a..b step n`, `a..b count n` (`step` and `count` stay names elsewhere), **index placeholder** `$` and open ranges `a[2..]`, `a[..5]`, `a[..]` (also inside `${…}` of an interpolated string).
* **Patterns**: `x is T v` binds `v` (Java's flow rules), `case is T v [if guard] -> …` in a switch statement or expression, subject-less `switch { if cond -> … }`; chained comparisons `0 < r <= 10`. `case p"[0-9]+" ->` (regex, `p"…"` is a `java.util.regex.Pattern`), `case null`, `case _` (the wildcard is `default`) and range labels work in statements and expressions; a call may be a case label. Tuple patterns `case (0, _, 1..5) ->` (value, `_`, range, regex per element; no bindings) and tuple types `fun (Int, Int) f()` (`Tuple<Integer,Integer>`) work.
* **Open enums**: `type enum X += { C("c") }` in another file of the project is merged into the `@open` enum's constant list; extending an enum that is not `@open`, or one that is not in the project, is `HL-E-OPEN-CONFLICT`.
* **Templates**: `@template` makes every parameter static; `\E : Entity` bounds are read (not yet checked); a value parameter may have a default computed at compile time (`String Es = plural(E)`); `\for (f : E.fields) { … }`, `\if (cond) { … } \else { … }` and `\{expr}` (`f.name`, `f.type.base.name`, `.capitalized()`, `plural(E)`, `==`, `!=`, `&&`, `||`, `!`) are evaluated per instance (`HTemplateEval`); `E.fields` is read from the class declaration in the sources (primary parameters, `var` members, then the superclass). `def lexicon plural += ["Person": "People"];` feeds `plural()`. A static type argument used as `T[N]` becomes a primitive array.
* **Architecture contracts**: `def role R = …` (`@ann`, `in "pkg.."`, `extends T`, `named "glob"`, `and`/`or`/`not`), `def contract C { A may use only (…); A must not use (… | dynamic); A must be in "pkg.." / extend T / be @x; … because "…" }`, `def layers App strict { A > B > C }` and `@allow(C, …)` waivers are checked before template expansion (`HContractChecker`): a class uses another when its text names it; library classes are `Plain`; top-level functions are not judged; `slices "org.x.(*).." must be acyclic` is checked on the packages the classes declare. A violation is `HL-E-CONTRACT`.
* **Fixed on the way in the backend**: `x -= y` on a member was read as a lambda; `?.` and `??` had no code generation (`HHelpers.applyOrDefault` / `nonNull`); interpolation used `MessageFormat` (grouping separators, `'` and `{` in the text): it is `HDefaults.interpolate` now; a user `main(String[])` next to top-level statements registered `main` twice; lambdas whose parameter type depends on another argument (`items.filter(e -> …)` with `<T> filter(Collection<T>, Predicate<T>)`) are typed from it; a functional interface that inherits its method (`BinaryOperator<T>`) is recognised; a switch value returned from a method is built in the method's declared return type; `HDefaults`/extension additions: `require`, `lengthOf`, `identical`, `rangeStep`, `rangeCount`, `dateLiteral`…, `long[n] a(v)` and `long[n] a(f)` fills, `Collection.filter/map/join`, `long[]`/`double[]` slices and sums, `IntRange.contains(long)`.

* **Operator shapes**: besides binary, prefix and reverse, postfix `def op Num (this !)` (`n!` is `n.postfixBang()`, declared in any file of the project), around `(| this |)` (`|x|` is `(x).aroundBars()`) and mixfix `(this [ Int , Int ])` (`m[i, j]` is `getAt(i, j)`; the index operator takes any number of indexes).

**Tuple pattern bindings**: `case (0, Int y) -> { … }` declares `y` at the start of a block arm (an expression arm is refused with `HL-E-PATTERN-BIND`); the subject must be typed `Object`, a `Tuple`-typed statement switch only allows `case v:`.

**Not done**: flow-sensitive `T?` checks beyond a textual approximation (`@nullsafety on;` also refuses a `T? x` declared once and dereferenced with `.` before any test of it — `!= null`, `== null`, `is`, `??`, an assignment — and refuses a `null` literal given to a non-nullable declaration, parameter default, return or reassigned name — `HL-E-NULL` — and nothing else), `\for`/`\if` outside a class template.

**Explicit type arguments on construction and `List.of`**: `var r = Repo<String>()` is accepted (arguments move to the declaration; template classes are left to the template expander), and a reflective generic method reached through its varargs form (`List.of("a","b")`, `List.of(1,2,3)`) is typed from its elements — it used to be `List<Object>`, and a single-element `List.of(x)` used to fail with an unresolved `E`. The spec is updated: HL-MODULES-DESIGN.md (Packages), HL-GRAMMAR.md (§6.5, typed for target), HL-DIALECT-V1-DECISIONS.md §10.5–10.9.

**Third stress project** (enums with fields, interface default methods, varargs, `switch` over ranges, streams, `TreeMap.merge`) found four more defects, all fixed: a user function with a variable-arity parameter (`fun Int sum(Int... xs)`) could not be called at all (the signature lost its arity in stage 04 and the Java declaration printed `int[]`, since a copy of the argument forgot `T...`); `getClass()`/`hashCode()` by simple name inside an interface's default method; `List.of(Circle(), Rect())` was typed from its first element (`List<Circle>`), it is now the closest common supertype (`List<Shape>`); and a nested library type (`Map.Entry`) was imported as `java.util.Map.Entry` while written `Map.Entry`, so javac said `package Map does not exist` — the outermost class is imported now. An array handed to a variable-arity parameter is now the parameter itself, as in Java (`String.join("-", strings)`, jeep `JInvokeUtils.getMatchingMethodCost`); reference arrays only, so `println(long[])` does not become `println(Object...)`.

**Fourth stress project** (inheritance with `super.m()`, `Optional`, `Comparator.comparing`, `try/finally`, `static var`, `StringBuilder`, string `switch`) found: `new T(args)` was a parse error although the spec calls it a legacy alias — it is now accepted (`new ArrayList<String>()` too, the arguments moving to the declaration as for `Repo<String>()`); an anonymous class `new T(args) { … }` does not exist in the backend and now says so (`HL-E-ANON-CLASS`: use a lambda or a named class); and the constructor-only/shadow-field issue above. Not done: anonymous classes.

**Typed for-each**: `for (String p : items)` (the declared type is the element's) works as well as `for (p : items)`; before, the declared type was applied to the collection (`length(char)`, `new String(List)`).

**One Java package per file**: a file's `package a.b;` is kept for its own types — the front end leaves a `/*@v1pkg a.b*/` tag in place of the header the backend cannot take, and `HStage03Indexer` gives that file's types the package (`HDialectV1.declaredPackage`). The types of a package see each other without an import: the file imports its own package (`import a.b.*;`, only when some file of the package declares a type). Top-level functions and variables live in the one module class (the keeper's package); a function declared in another file is found by a last-resort lookup in that class (before this, a class in one file could not call a top-level function of another file, even in one package), and a file that wants another package's types imports it as in Java. Top-level variables of another file are found the same way (qualified with the module class in the generated Java), also across packages.
`examples/shopkit/shopkit.hl` **compiles and runs** (`TestExampleShopkit`).

## 2. What is verified: programs compiled, run, and their output compared

`TestEndToEnd` (75 programs, all passing) compiles HL to Java, compiles that with
`javac` against the library, runs `main` and checks stdout (helper: `RunHelper`). Passing:

| area | verified |
|---|---|
| basics | top-level statements, `fun` (expression and block bodies), recursion, `main`, `if/else`, `while`, `for`, nested loops + `break`, `switch` (`case n:`), compound assignment (`+= -= …`) |
| values | `int`/`double` arithmetic, casts (`(int)3.9`, `double d=7/2`), strings, `+` on `String`/`StringBuilder`, `$"…${}"` interpolation, arrays (`int[] a=[1,2,3]`, `a[i]=…`, `.length`), tuples |
| JDK | `List`/`Map` (`l[i]`, `l.add`, `m.put`), `for(x : list)`, `Math.max`, `Integer.MAX_VALUE`, `Integer.parseInt`, `String` methods, `StringBuilder` |
| lambdas | `Function<Integer,Integer>`, `IntUnaryOperator`, `Runnable`, `list.forEach(x->…)`, `list.sort((a,b)->b-a)`, lambda passed to a user function, explicit `(Integer x)->…` |
| classes | fields, `init(...)` constructors, primary constructors `class Point(int x,int y=0)` (with defaulted trailing parameters), methods, `static` methods and fields, inheritance `class A : B`, interfaces (`interface I{…}` or `@interface class I{…}`) and their implementation |
| generics | own generic classes and methods (`fun <T> T first(List<T> l)`, `fun <T extends Comparable<T>> T biggest(T a,T b)`, a generic method inside a generic class); own generic classes `class Pair<A, B extends Number>` (fields, methods, constructors, bounds, `Pair<String,Integer> p=Pair("k",5)`) |
| templates | `class Vec<T, \\G, int N>` with static type/value parameters, name splicing `\\{G}`, one generated class per argument list (see §7) |
| projects | several source files compiled together: same package, and across packages with `package`/`import` |
| errors | `throw`, `try/catch` (typed), exceptions crossing functions |

## 3. Known gaps (each is a real defect, not a spec question)

* **Generics in generated Java:** declared types keep their arguments (`List<String> l`) and generic classes are built with the diamond (`new ArrayList<>()`); own generic classes **and methods** work, including bounds and return-type inference (`fun <T> T first(List<T> l)`; `first(l).length()` knows it is a String). A method bound written `T extends Comparable<T>` is emitted as the raw `Comparable` in the Java (compiles, unchecked).
* `if` is also an expression (`fun int sign(int x)-> if(x>0) 1 else if(x<0) -1 else 0;`, `int y=if(c) 1 else 2;`), emitted as a Java conditional; it needs an `else` and expression branches (a block branch is a statement). There is no `?:` ternary in this dialect.
* **Conditions need no parentheses** (decided, HL-GRAMMAR §5.5): `if a b else c`, `x = if a>0 10 else 20`, `else if a>1 { … }`. Implemented in
  `HParser.parseConditionWithSplit` for `if`/`else if`: longest condition first; when it swallows the body (what follows cannot start
  one) shorter conditions are tried silently (the log is muted, a token limit ends the stream) and the best is replayed for real;
  a split that leaves a body starting with a name/literal is preferred over one starting with `-`/`+`/`(`/`[`; several valid splits
  give warning `HL-W-COND-SPLIT`. **Not yet** for `while`, `switch`, and the loops.
* **Redefinable `if`** (HL-SPEC §9; implemented as the *method* lowering strategy): a condition that is not a boolean selects the
  user's `ifElse` for its static type. Define `fun <R> R ifElse(T c, Supplier<R> then, Supplier<R> otherwise)` (value) and/or
  `fun void ifElse(T c, Runnable then, Runnable otherwise)` (statement); `if c A else B` becomes `Owner.ifElse(c, () -> A, () -> B)`.
  Each branch of an `else if` chain is resolved by the type of its own condition (boolean and custom conditions mix); later
  branches sit inside the else lambda, so they are evaluated lazily. Overloads are chosen like any call, by the condition type
  (`Maybe`, `Count`, ... each get their own). The name `if` is an alias of `ifElse` (Java has no method called `if`).
  **Two lowering strategies** (SPEC §9.6): without a marker the hook is *called* with lambdas (value and statement forms; a branch cannot
  assign a captured local or leave the construct with `return`/`break`/`continue`). Mark the definition `@inline` and the statement form is
  *expanded in place*: `{ T $c = cond; $label: { <your body> } }`, your `t.run()`/`e.run()` replaced by the caller's branch code generated in the
  caller's scope, your own `return` becoming `break $label`. So branches keep `break`, `continue`, `return` and mutable locals. An `@inline`
  definition must be in the same project (its body is expanded from source) and must have a block body and the shape
  `(T c, Runnable t, Runnable e)`; otherwise the call strategy is used. The value form is always the call strategy.
  **Not yet:** inline for the value form (needs hoisting), `while`, `for`, `switch`, `try`, the `for` expression and `yield`, quantifiers,
  user-declared clauses and import/scoping of overrides, a construct registry (TODO.md, SPEC §9.6-9.8).
* **Your own constructs** (SPEC §9.6, DECISIONS §13): any `@inline` function whose `Runnable` parameters are given lambdas is **expanded at the call**
  (statement position, `void` result). `@construct` makes such a function also *syntax*:
  ```
  @construct fun void retry(int times, Runnable body, Runnable else_){ for(int k=0;k<times;k++){ body.run(); } else_.run(); }
  retry 3 { work(); } else { giveUp(); }      // = retry(3, () -> { work(); }, () -> { giveUp(); }), expanded inline
  ```
  Non-`Runnable` parameters are the head (one expression, or several in parentheses: `between (3, 4) { … } below { … }`); the first `Runnable`
  is the body block, the others are optional clauses named by the parameter (a trailing `_` is dropped, so `else_` is the clause `else`);
  an absent clause is an empty block; `@construct("name")` aliases the syntax. Inside the blocks `break`, `continue`, `return` and assignments
  to the caller's locals mean what they say. The registry is a text scan of the project's sources (`HConstructRegistry`), shared by all of them.
  **Value constructs:** a `Supplier<…>` parameter is a *value block* `{ expr }` (no `;`, exactly one expression) and the construct may sit in
  expression position: `int a = firstOr 7 { calls++ };`, `r = firstOr 9 { 3 };` — expanded inline into a result variable, so the
  body keeps `return`/mutable captures (tests `userConstructWithAValue…`). Value constructs are expanded in declarations and assignments only.
  **Not yet:** scoped import of constructs (all are project-wide), value constructs nested inside larger expressions (`1 + firstOr 7 {…}`),
  clause words that are not plain tokens, user constructs in libraries (the definition must be source of the same project), and
  overriding the *standard* `while`/`for`/`switch`/`try`.
* **`for` as an expression, and `yield`** (TODO.md §2, legacy spelling): `var ys = for(x : xs) -> x*2;` is a `List` of the values (a map), and
  `var zs = for(x : xs) -> { for(w : ws) { yield x*w; } };` collects every `yield e;` of the body, nested loops included (flat);
  the element type is the common type of the yields, a filter (`for(x : xs; cond)`) selects. It is expanded in place into a list filled
  by a loop, so `break`/`continue`/`return` keep their meaning. Only as a whole declaration initialiser or assignment right-hand side;
  `yield` targets the nearest value `for` (not through lambdas). `yield *xs` splices an iterable, array, string, range or stream into the result. **Not yet:** last-expression bodies in a block,
  `for i:a, j:b` flat form, overriding `for` per type, a `for` value nested in a bigger expression.
* **Quantifiers as a means, not keywords** (TODO.md §3): mark any function `@quantifier` (or `@quantifier("forall")` to give it another word) and
  `name(i : domain [if cond] [, j : domain2 …]) -> body` becomes `name(domain, i -> cond, i -> body)`: the domain, an optional
  `Predicate` (overload taking the condition), and the body as a function of the binder; further binders nest left to right.
  `sum(i : 1..n if i % 2 == 0) -> i*i` works with your own `fun int sum(Iterable<Integer> d, Predicate<Integer> c, Function<Integer,Integer> f)`;
  `forall`, `exists`, `max`, `prod` are the same shape — the library defines them, the compiler knows none. `IntRange` is now `Iterable<Integer>`
  so a range is a domain; `by` ranges work as domains too. Call strategy only (lambdas), registry is the same text scan as constructs. **Not yet:** the `∑ ∏ ∫` glyph
  spellings (alias must be a plain word), `;` options, typed binders with generics, the domain/condition seeing earlier
  binders is by nesting only, expression-tree bodies.
  Also fixed on the way: a call such as `println(f(i : xs) -> …)` was mis-read as a tuple declaration and reported errors from that guess.
  `int += Integer` (a boxed right side of a compound assignment) now resolves; Java unboxes it.
* **Redefinable `while`**: `while cond body` with a non-boolean condition calls the user's `whileDo(Supplier<T> c, Runnable body)` for that type
  (the condition is a supplier because a loop re-evaluates it); the condition needs no parentheses (same split rule as `if`). Without `@inline` it
  is a call with lambdas; with `@inline` it is expanded in place, so `break`/`continue`/`return` in the body act on the definition's own loop.
  `fun void whileDo(Supplier<Budget> c, Runnable body){ Budget b=c.get(); while(b.spend()){ body.run(); } }` + `while b { … }`.
  **Inline expansions are hygienic now**: locals the definition declares are renamed (`b$3`), so they cannot capture or shadow the caller's.
  **Not yet:** `do … while`.
  Fixed on the way: `if(b>@0)` (an annotation without a name) looped forever and ran out of memory (found by the parser fuzz test once `while` shared the split path).
* **Redefinable `for(x : domain)`**: a domain that is not natively iterable (not an array, string, range, `Iterable`, `Iterator`, stream) is looped
  over with the user's `forEach(Domain d, Consumer<E> body)`; the loop variable's type is the Consumer's argument (a type variable is
  resolved against the domain's own type arguments). `fun void forEach(Countdown c, Consumer<Integer> body){ for(int i=c.from;i>0;i--){ body.accept(i); } }`
  then `for(x : cd) { … }`. Without `@inline` the body is a lambda; with `@inline` it is expanded at each `body.accept(e)` with `x` bound to
  `e`, so `break`/`continue`/`return` work. A `for` filter (`; cond`) wraps the body. **Not yet:** tuple loop variables, several loop
  variables, the C-style `for(;;)`, and a hook for the `for` expression.
* **`try` as an expression**: `int a = try Integer.parseInt(s) catch 0;`, several typed catches (`catch(NumberFormatException e) 7 catch(RuntimeException) 8`) and a
  `finally` work as a declaration initialiser or assignment right-hand side (a result variable set by the body or the catch that ran). A body
  that is a block stays the statement form. `0038` still fails because it is not a valid program (`int(str)` with no `str`, `y="one"` to an
  int, magic loggers); it is a design note, not a regression test.
* **Ranges and array selectors**: `int[] a=3..9;` (a range stands for its elements when the variable is an `int[]`), slices `arr[3..9]`, slice assignment
  `arr[3..5]=other` (the target slice starts at its own `from`; before, the copy always started at index 0 and a negative end was computed
  with the wrong sign) and predicate selectors `arr[(i)->i%2==0]=other` are covered by `rangesAsArraysAndArraySelectors`. `0019/0020` still
  fail only on `import package $"commons-lang:commons-lang#${commonVersion}"` (a dependency whose coordinate is computed from a variable of the
  package block: it needs the Nuts dependency resolver and the network, so it is out of scope for the offline compiler).
* **`var` inferred through a later function** (`var h=m(3); fun m(int x)-> x+1;`, former legacy `0008`): a name that resolves to a variable whose type is still
  being inferred is now retried instead of accepted untyped, so the statement using it is no longer stuck. Initialisers still run in
  textual order, as in Java (`var h0=h; var h=3;` gives `h0 == 0`).
* **First real project: `doc/examples/inventory/`** (`Item.hl`, `Store.hl`, `main.hl`; run by `TestExampleInventory`): classes, an interface, collections,
  `for` expressions with a filter, a user `@quantifier`, `try` as a value, tuple destructuring, `else if` chains, exceptions. Writing it found
  defects that no isolated test had, all fixed: `if(c) return x; else …` failed to parse (the `;` of a `return` body hid the `else`);
  an unqualified call of the class's own method (`total()`) was reported ambiguous (the same method found twice is one candidate);
  `return for(…) -> e` / `return try e catch x` (so a function written `fun List<T> f() -> for(…) -> …`) was not expanded; and
  `println(list)` printed `a,b]` without its opening bracket (`HDefaults.format`).
  What the project taught about the dialect itself: **`it` is a keyword** (do not name a loop variable `it`); **`package` declares the project (one
  per project, the Java package comes from it), so classes of one project cannot be put in different packages** — the example declares
  `package inv.shop:inventory;` once; a list literal `[1,2,3]` is an array, not a `List` (declare `List<Integer> xs=[1,2,3];`);
  a tuple declaration is `var (a,b)=…`, not `(var a, var b)=…`.
* **Second project: `doc/examples/pipeline/`** (`Result.hl`, `main.hl`; `TestExamplePipeline`): a generic class with a primary constructor and static generic
  factories, an abstract class with subclasses calling `super(...)`, a static counter, `@construct retry`. It found: `class Box<T>(T value)` failed
  (`type not found T`: the primary constructor's signature was resolved without the class's type variables); `super(...)`/`this(...)` in a
  constructor was never generated (the callee became `new T(args)` and the postfix was rejected) and, once generated, javac refused it inside the
  `try` that wraps every body (it is now hoisted out as the first statement); and a **field of a superclass was invisible by its simple name** in a
  subclass (`name` inside `Derived : Base`; methods were already inherited). All fixed.
  Dialect notes from it: there is **no `?:` ternary** (use `if c a else b` as an expression); **`Result<U>(v, null)` as an expression is read as comparisons**
  — write `Result(v, null)` and let the target type decide; a static generic factory is `static fun <U> Result<U> ok(U v)`.
* **Enums** (were not implemented at all; found by the third project, `doc/examples/ledger/`): `enum Kind { INCOME, EXPENSE, TRANSFER }`, with a constructor
  and members: `enum Level(String label, int weight) { LOW("low", 1), HIGH("high", 9); fun String show() -> label; }`. `Kind.valueOf("X")`, `Kind.values()`,
  `name()`, `ordinal()`, `==`, enums as map keys, and `switch(x) { case LOW: … }` (the case label is the constant of the subject's own type). How: the parser reads the
  constants back as `@enumconstant static final Kind A = Kind(args);` plus synthetic `valueOf`/`values` (resolved, never printed), the type extends `java.lang.Enum`
  for the resolver, and the Java generator prints a real Java `enum` (constants first, constructor without `public`, no `extends Enum`).
  **A `switch` case body** may now be followed by its own `;` and by a Java-style `break;` (cases do not fall through, the break is implicit), so
  `case A: return 1;` and `case A: f(); break;` both work. **An interface method with a body is a Java default method** (`fun double tax(double a) -> a * rate();`).
  A primary constructor parameter typed with another class of the project (`class Entry(String l, Kind k)`) kept resolving after the generic-constructor fix.
  Not yet: enum constants with their own bodies, `EnumMap`-style helpers, `case A, B:` with several labels on enums (untested).
* **Fourth project: `doc/examples/wordstat/`** (`Text.hl`, `main.hl`; `TestExampleWordstat`): `java.nio` file I/O, `Files.write(path, Arrays.asList(...))`, a user exception
  (`class UsageError : RuntimeException`), static utility classes, `try/catch/finally`, `main(String[] args)`. It found: a source class extending a JDK
  class by its simple name (`: RuntimeException`) did not count as a `Throwable` (so `throw`/`catch` of it was refused: the index resolved the
  parent without `java.lang`); `Arrays.asList("a","b")` as an argument or a receiver was a `List<Object>` (a reflective method does not list its
  own `<T>`, and a varargs/converted call hides the declaration: the type variables are now read from the signature and bound from each trailing argument);
  and the Java for a loop over `map.entrySet()` imported `java.util.Map.Map$Entry`.
  **Known gaps seen on the way:** `List.of(1,2,3).get(0) + 1` still types the list as `List<Object>` (the `of` overload chosen is the varargs
  one reached through an argument conversion; `Arrays.asList` and `List.of("a")` of references are fine). **Wildcards in a project's own signatures did not work** and now do (`fun int f(Iterable<? extends CharSequence> x)`, `List<?>`, `List<? super Integer>`):
  the textual type-name parser in Jeep stored `extends` as the *lower* bound and `super` as the upper one (and `JTypeNameBounded.toString` was swapped the same
  way, so round trips looked right), and a bare `?` came back as `null`. Both are fixed in Jeep. Beware: a local variable named `it` is a keyword clash
  (`Iterable<? extends X> it = …` fails for that reason, not for the wildcard). Fixed meanwhile: a `for` body that is an expression (`for(e : l) n++;`) lost its `;`.
* **Redefinable `switch`**: a `switch(subject)` on a type Java cannot switch on (not a primitive, boxed value, `String` or enum) asks the user's
  `caseOf(S subject, V value)` — a boolean overloaded by the case value's type — for each value (`case a | b:` is either): `fun boolean caseOf(Shape s, String kind) -> s.kind == kind;`,
  `fun boolean caseOf(Shape s, double min) -> s.size >= min;` then `switch(s){ case "circle": … case 100.0: … default: … }`. It is lowered to
  `{ S $s = subject; if(caseOf($s, v)) {…} else if … else {default} }`, so `return` and `continue` keep their meaning; a *`break`* inside a case body
  would leave the enclosing loop, not the switch (the trailing `break;` of a case is dropped as usual). With no `caseOf` at all a switch keeps its own meaning
  (`case List:` type cases). Statement form only.
* **Redefinable `try` resource**: `try (r = expr) { body }` with a resource that is not an `AutoCloseable` runs the user's `using(R r, Consumer<R> body)` (also named `tryWith`),
  as a call or, with `@inline`, expanded so `return`/`break`/`continue` in the body work; `catch`/`finally` clauses still apply around it. A real
  `AutoCloseable` is still a Java try-with-resources — which was generated wrongly before (`try((T x=…;))`) and now works, with `finally`.
  **Not yet:** the exception clauses themselves (`catch`) as a protocol, `try` as a value with a hooked resource, tuple/several resources.
* **Fifth project: `doc/examples/jobs/`** (`main.hl`; `TestExampleJobs`): streams (`mapToInt`, `filter/map/collect(Collectors.toList())`, `sorted`, `joining`, `max`), `Function`/`BiFunction`/`Supplier`
  with `andThen`, an `ExecutorService` with `Future`s, `AtomicInteger`, `ConcurrentHashMap`, `forEach`. Found and fixed: a Jeep crash on a parameterized type with fewer
  arguments than its raw type has parameters; **generic inference through a call chain** — `collect(Collectors.toList())` was `R`, `twice.andThen(x -> x + 1)` was
  `Function<Integer,V>` (instance methods' own `<R,A,V>` are now read from the signature too, arguments of an instance call are lined up with the receiver, and the
  variable in a functional interface's result position is bound to what the lambda returns; a call whose lambda body is not typed yet waits and is retried);
  a **block lambda that `return`s a value is a `Callable`**, not a `Runnable` (`pool.submit(() -> { …; return n; })`); a lambda parameter with a declared type
  (`(Job j) -> …`) kept its declared type instead of the interface's variable; and **top-level code and `main` may call anything that throws a checked
  exception** (`future.get()`; they are generated `throws Exception`).
  **Nested generic calls** (was the one gap left by this project, now closed): `stream.max(Comparator.comparingInt(j -> j.cost))`,
  `sorted(Comparator.comparing(j -> j.name))`, `Collections.sort(jobs, Comparator.comparing(j -> j.name))`. The lambda of an argument that is itself a generic
  call cannot know its parameter (`T`) alone; it waits (a free variable is not applied to the lambda), and the call it is an argument of supplies it:
  the parameter it is passed to (`Comparator<? super Job>`, with the outer call's own variables bound from its other arguments) pins the
  argument's result (`Comparator<T>`), so `T = Job`. A variable nothing pins stays free until the end, then its bound is used (as before). The same works the
  other way for results: `collect(Collectors.toList())` is a `List<Job>` (`Collector<? super Job,A,R>` pins the `T` of `toList()`), so
  `….collect(Collectors.toList()).get(0).name` resolves. `List.of(1,2,3)` of primitives is still `List<Object>`.
* **Sixth project: `doc/examples/calc/`** (`Stack.hl`, `Eval.hl`, `main.hl`; `TestExampleCalc`): a generic linked stack of generic nodes, an enum with behaviour and a static factory,
  a tokenizer, a shunting-yard evaluator with recursion through two stacks. It found three defects, fixed: a class referring to its own generic type in its primary
  constructor (`class Node<T>(T value, Node<T> next)`) failed with `type not found Node`; a **field of a generic type that mentions the class's variable**
  (`Node<T> head` in `Holder<T>`) was erased to `Node<Object>` in the Java (Jeep's `DefaultJField` kept only a bare `T`); and **a class of the project's own package lost to an
  on-demand import of the same simple name** (`class Stack` beside `import java.util.*` resolved to `java.util.Stack`, as the opposite of Java's rule).
* **`continue` was compiled to `break`** (every `continue` ended its loop): fixed, regression test `continueSkipsToTheNextIteration`.
* `switch`: only the `case n:` form; `case n ->` does not parse. Cases do not fall through (a `break` is added).
* Field modifiers: `static int K` works; `@static int K` is accepted too; `@(static) int K` does not parse.
* **The suite is green (the count at the time: 251 tests; 325 on 2026-12-27, 0 failures, the skipped ones each `@Disabled` with its reason), each `@Disabled` with its reason.** Skipped: `0019`/`0020` (plain, jar, and `TestSimple 0019`),
  which use `import package $"commons-lang:commons-lang#${commonVersion}"` and need the Nuts dependency resolver and the network; `0038`
  (`try int(str) catch 0`), which is not a valid program (undefined `str`, an int assigned a string, implicit loggers); and
  `TestGenerateJava 0047`, whose resource does not exist. `TestGenerateJava` now asks for `JAVA` + `COMPILE` (the generator is only enabled
  with both) and `0013` points at the real tuple file. The tuple file passes after: a parameterized `Tuple2<int,int>` is a tuple by its raw name
  (`var (f,g)=n()`, nested tuples); a global list `int d,e;` is `static`; two destructurings in one method no longer share a temporary;
  a class method may call a top-level function; and `int h,i=a;` repeats a plain name instead of reading `h`.
* Not tested at all: imports of third-party jars (multi-file source projects are covered, via `HL.setProjectRoot`; with several sources a project root is required), the `hl` command line, the IDE
  completion (`TestCompletion` passes but covers one case), anything concurrent.

## 4. Bugs fixed while measuring (all in `jeep` or `hadra-build-tool`)

Type model: exact matches were not exact when the same class came from two `JType` implementations; `boxed()` could
return an unregistered duplicate with no supertypes; type variables never accepted a bound-satisfying type, and
wildcards ignored their bounds; indexed classes had **no modifiers at all** (`classAccess` never assigned) and no
type parameters; reflective fields had no name; parameterized types dropped their arguments (`Function<Integer,Integer>`
became raw); `default`/`static`/`Object`-redeclared methods broke functional-interface detection; `T[]`,
`toArray(0)`, `getRawType()` null cases.
Compiler: implicit conversions recorded by the resolver were never applied by the Java generator; lambda parameters
were never inferred (assignment, call argument, wildcard target); `a op= b` on primitives had no operator; array
literals and `a[i]` had no/incorrect Java output; assignment to `a[i]`/`o.f` hit `JShouldNeverHappenException`;
`for(x : collection)` looked up `java.util.Iterable`; `throw` did not exist; primary constructors and `interface` were not generated (and `class A : SomeInterface` emitted `extends`); a javac note without a position crashed
the message printer; cast precedence (`(Number)7/2`); `static` lost on class fields; `switch` default without `;`.

## 5. How to work on it

```
cd jeep/jeep && JAVA_HOME=/usr/lib64/jvm/java-25-openjdk mvn -o install        # Jeep 1.2.9  (65 tests)
cd hadra-lang/lib/hadra-lang && mvn -o install                                   # library 1.2.0.0
cd hadra-lang/build/hadra-build-tool && mvn -o test                              # ~300 tests
mvn -o test -Dtest=TestEndToEnd                                                  # the behavioural suite
mvn -o test -Dtest=TestProbe -Dprobe.files=a.hl,b.hl -DargLine=-Dhl.debug=1      # error count of scratch files, with stack traces
```

* `-Dhl.debug` prints the stack of an internal compiler error (they are otherwise logged at FINE only).
* Jeep and hadra-lang are installed into `~/.m2` **over the same version numbers**; bump them before sharing.
* After editing the library or Jeep, reinstall before running the tool tests, or you test the old jar.
* A `NoClassDefFoundError` for the tool's own classes is a stale `target/`: `mvn -o clean test`.

## 6. Reading this as a risk assessment

Reasonable to start: small command-line programs, scripts, data processing over the JDK collections, with lambdas,
exceptions and plain classes — and to treat every new construct as untested until a `TestEndToEnd` case covers it.
Not yet reasonable: `\\for`/`\\if` templates or the v1 dialect.

## 7. Templates (implemented subset)

`HTemplateExpander` (`net.hl.compiler.parser`, 10 unit tests) expands templates on the **source text before parsing**:

```
class Window<T, \G, int N> { T last; fun int capacity() -> N; fun G example()-> null; }
Window<String, Long, 5> w();           // -> class Window__Long__5<T> {...}  and  Window__Long__5<String> w();
class Finder<\G> { fun String find\{G}() -> "found"; }     // Finder<Customer> has findCustomer()
```

* static type parameter: `\G` or `@static G`; static value parameter: a typed name `int N` (or `@static int N`);
  any other parameter stays an ordinary Java generic on the instance.
* one class per distinct static-argument list, named `Name__arg1__arg2`, appended to the template's source (same package);
  the template itself is blanked, so the line numbers of the rest of the file do not move.
* `\{G}` splices the argument into names (made identifier-safe); static parameters are replaced as whole words, never in
  strings or comments; instances may instantiate other templates (fixpoint, at most 16 rounds, then an error).

Not implemented from DECISIONS §8: `\for` / `\if` member generation, lexicon functions inside `\{...}` (`plural(E)`), `@concept`,
parameter packs, templates other than classes, and *expression* uses `Vec<Long,5>(...)` (they parse as comparisons; use
`Vec<Long,5> v(...)` or `Vec<Long,5> v=Vec<Long,5>()` is not supported either). Errors inside an instance are reported at
the end of the file, where the instance was appended.

## 8. Snippet batch 2 (2026-12-27)

`TestSnippets` runs ~48 frozen programs (`src/test/resources/net/hl/test/snippets/*.hl` + `.out`). Full suite:
350 run, 0 fail, 0 err, 7 skipped, 0 compilation errors (reports deleted before the run).

Added by this batch: hex and binary literals, `\uXXXX`/`\r`/`\b` escapes, `x!` non-null assertion, `for (x in xs)`,
range `in` fix, `yield` as last statement of a switch-expression block arm, **v1 colon-form `case x:` runs
statements to the next `case`/`default` and falls through unless `break`** (legacy dialect keeps auto-break;
guarded by `HDialectV1.currentProjectIsV1()`), `T[]` of a type variable, source-declared type variables in
for-each, constructor type inference.

Known limits, unchanged: `Comparator.comparing(String::length).reversed()` (method ref without target type: use a
typed lambda), `PriorityQueue<Int>.addAll(List)`, `"x".formatted()` with zero varargs, a position inside a syntax
expansion maps to the form start, pack-by-coordinate fetch through Nuts is untested (tests use `hl.skipDeps`).

Also fixed: a nested library type written with dots (`Map.Entry<K,V>`) was "type not found"; `HLJTypes.createHostType0`
(and jeep's `DefaultJTypes`) now retry with `$` for the last dotted segment. New snippets: `inherit2`, `exc2`,
`genstack`, `mapentry`, `fallthrough`. Not verified: the `hl` CLI wrapper and jar packaging (needs an installed Nuts workspace).

2026-12-27 (later): inherited methods of a *parametrized* library type (`ArrayList<Integer>.toString()`, `stream()`, `isEmpty()` on a
`PriorityQueue`) were not found because `DefaultJType.getSuperType()` of the parametrized type was captured before the raw type's class
file was read; it is now resolved lazily. `"x".formatted()` with zero varargs fixed. Java array creation `new int[5]`, `new int[2][3]`,
`new T[]{a, b}` is rewritten by the front end (`javaArrayCreation`). `Type::method` of a non-generic type gives the lambda a typed receiver
(`Comparator.comparingInt(String::length).reversed()`). `Type.class` is generated. Suite: 355 run, 0 fail, 7 skipped.
2026-12-27 (batch 3): fully qualified class names anywhere (`new java.io.StringWriter()`, `java.util.List<Int> k`, `java.math.BigDecimal.ONE`)
are imported and used by their simple name (a second class of the same simple name stays qualified); Java spellings `x instanceof T v`
and `case T v when g ->` / colon-form `case T v: … break;` read as `is` patterns (a pattern clause's trailing `break;` is dropped);
`Outer.Nested(args)`, `new Outer.Nested(args)` and `Outer.Nested n` resolve a class nested in a project class. Suite: 358 run, 0 fail, 7 skipped.
2026-12-27 (batch 4): map literals `[k: v]` / `[:]` (`HDefaults.mapOf`), `x !in xs` (was a generator crash), `"%d" % (a, b)` string formatting, `a <=> b;` swap
statement, `new A(new B(…))` (a nested `new` in the arguments was left unrewritten), try-with-resources over nested constructors. Suite: 361 run, 0 fail, 7 skipped.
`@const`, `@readonly`, `@val` on a field or a local of a function/class body are `@final` (javac reports a reassignment); at the top level of a file, on a
type/function and `@immutable` they are accepted and not checked. The deep `@const` and the `@immutable` field check are still **not done**.

### 2026-12-27: arrays (`in`, declarators, mixed literals)
- `x in arr` / `x !in arr` for every primitive array and object arrays (`HJavaDefaultOperators.in`, printed as a call by stages 08/09; no new keyword).
- Array declarators of decisions row 3: `int[] a(1,2,3);` (elements), `int[3] z(7);` (fill), `int[4] z;` (allocate) — `HDialectV1.arrayDeclarators`.
- Array literals: mixed numeric primitives widen (`[1.5, 2]` is `double[]`), and a declared wider primitive array type applies to the literal (`long[] q = [1, 2]`).
- Snippet `arrin`; suite: 363 run, 0 fail, 0 err, 7 skipped.

### 2026-12-27: generic class construction without type arguments
- `Box(21)` for `type class Box<T>(T v)` is a `Box<Integer>` (was raw/Object, so `Box(21).map(x -> x * 2)` failed). Cause: the index stored the primary constructor's parameter type as `java.lang.Object`; `HIndexedConstructor` now uses the generic signature, `JConstructorFromIndex` rebuilds its signature once the class variables exist, and `inferConstructedType` boxes primitive arguments.
- Snippets `shapes2`, `genbox`, `enumexc`, `basics5`, `textfreq`; suite: 368 run, 0 fail, 0 err, 7 skipped.

### 2026-12-27: HL type names, `T?` and `T!`
- Snippets use `Int`/`Double`/`Long`/`Char` (lowercase Java names stay accepted as legacy aliases, spec 7.4).
- `Int?` is the box (was dropped: `Int? m = null` emitted `int m = null`); `Int!` and plain `Int` are the primitive; `T!` is parsed for any type (`String! s`). `Int[] a(1,2,3)` / `Int[3] z(7)` map to `int[]`.
- Snippet `primnull`; suite: 369 run, 0 fail, 0 err, 7 skipped.

## 2026-12-27: generic interface arguments, switch as first statement

- A generic script class now converts to its generic interface (`MR<String>` → `Repo<String>`, as argument and in `Repo<String> q = r`).
  Cause: the supertype was listed twice, once as `Repo` with arguments `T` and once as `pkg.Repo<T>` with none, and the second resolved to
  `Repo<Object>`; `JTypeFromHIndex.resolveParents` now reads the arguments from the name and prefers an own type variable.
- A `switch` that is the first statement of a function body used to be read as a map-object key (`parseMapObject`), i.e. as an expression
  with no statement runs, and the errors stayed behind after the rollback (`expect case or default keywords`). `parseMapObject` now skips it.
- Snippets `genrepo`, `fsm2`.

## 2026-12-27: arrays of reference types

- `new String[2]`, `String[2] xs;` and `Int?[]` used to fail (`failed to match method [](void,int)`): the V1 rewrite turned them into
  `String[2]()`, which reads as an index of the name `String`. A reference element type is now created through
  `java.lang.reflect.Array.newInstance` under a cast (any dimension up to 3); primitives keep `int[5]()`.
- A literal mixing a primitive and a reference (`[1, "a"]`) takes the common super type of the boxes instead of the second operand's type.
- Known limit: `val f = (Int a, Int b) -> a * b;` (a lambda with no target type) is still refused, with a poor message (`Not a Type`).
- Snippets `refarrays`, `nullarr`.

## 2026-12-27: enum constants with arguments and a body, array literals of sibling classes

- `ADD("+") { fun … }, MUL("*") { fun … }` no longer gets `new` prepended (the call-style anonymous class rule took the second constant for one);
  the rule now skips a `,` that sits directly in an enum body.
- `[En(), Fr()]` (two classes sharing only an interface) is an array of that interface, not of `Object`.
- Snippets `enumargs`, `ifacelit`, `stack2`.

## 2026-12-27: matrix literal

- `[1, 2 ; 3, 4]` is the array of rows `[[1, 2], [3, 4]]` (`HDialectV1.matrixLiterals`): a `;` directly inside a list literal ends a row; a
  `[` after an operand is an index, and a `;` nested in parentheses, braces or inner brackets is left alone. Rows widen like any list literal
  (`Double[][] d = [1.5, 2 ; 3, 4.5]`). Snippet `matrix`. Decisions row 13 now says it is built.

## 2026-12-27: lambda without a target type

- `val f = (Int a, Int b) -> a * b;` is still refused (a lambda has no type of its own, so there is nothing to infer a functional interface
  from), but now with one message that says what to write (`Function<Int,Int> f = x -> x + 1;`) instead of a second `Not a Type` crash.

## 2026-12-27: `@immutable` / `@value` are checked

- On a class, `@immutable` (and `@value`, which implies it) now fails the compile with `HL-E-IMMUTABLE` when a body field is not
  `@final`/`@val`/`@const`/`@readonly`, when a method assigns a field (`x = …`, `x += …`, `x++`, `this.x = …`; a local of the same name
  declared with a type is left alone) or when a field or constructor parameter has a mutable library type (arrays, `List`, `Map`, `Set`,
  `StringBuilder`, `Date`…). Textual like the null checks (`HDialectV1.immutableTypes`): a safety net over the source as written, not a
  proof (a field of a user class that is itself mutable is not followed). The deep `@const` is still the shallow `@final` alias.
- Snippet `immutok`; the failing forms are exercised in `TestBatchRun` scratch runs only (the compile error stops the run).

## 2026-12-27: `@const` is deep for declared types

- `@const List<Int> xs`, `@const Int[] a`, `@const StringBuilder b`… fail with `HL-E-CONST` (same mutable-type list as `@immutable`);
  `@const Int k = 3` stays the final alias it was and `@const var x = …` (no written type) is not judged. Textual (`HDialectV1.deepConst`).
  Snippet `constok`.

## 2026-12-27: `if (x == null)` guards only when something leaves

- Under `@nullsafety on`, `if (x == null) { log(); }` (the whole condition, no return/throw/break/continue in the body, no `else`) no longer
  counts as a test of `x`: a later `x.length()` is `HL-E-NULL`. Before, any mention of the name ended the check for the rest of the file.
  Still textual and conservative (a name declared twice, or tested in a compound condition, is not judged). Snippet `nullflow`.

## 2026-12-27: the command line runs a program (first-project path)

- `HLMain` read a plain file argument with `stringValue()`, which asks for `key=value`: `hl hello.hl` failed with `missing value for : hello.hl`
  before compiling anything. It reads `image()` now.
- `--run` executed the produced jar as a program (`Permission denied`) when no Nuts workspace resolves it. `HStage11JavaRun` falls back to running the
  jar's single `main` class in the tool's JVM (an error names a missing or ambiguous entry point); a crash prints the program's own frames.
- Several source files without `--root` failed with the misleading `missing source`; the project root is now the folder they share.
- Measured: one file, three files (`model.hl store.hl main.hl`) and a folder run and print the right output; a type error exits `201`, a thrown
  exception exits `201` with the program's trace. Guide: `doc/FIRST-PROJECT.md`.

## 2026-12-27: `--run` rebuilds its output folder

- An explicit `--run`/`--compile` did not include `CLEAN` (only the no-flag default did), so `target/hl/classes` kept the classes of earlier builds and
  the jar carried them: a deleted or renamed class survived into the next run, and the in-JVM run failed with `IncompatibleClassChangeError` when an old
  `A` collided with a new interface of the same name. `HL.compile` now adds `CLEAN` unless `--incremental` is set.
- `TestCommandLineRun` drives the same `HL` calls as the command line (several files with no root, a type error, a throwing program): the first-project
  path is covered by the suite now, not only by manual runs.

## 2026-12-27: `System.in`

- `new Scanner(System.in)` failed to parse (`invalid right operand for in`: `in` is a binary operator word and the parser takes only `this`/`super`/`class` as a
  keyword member name). The dialect rewrites `System.in` to `net.hl.lang.HDefaults.stdin()` (new in the runtime library). Measured through the command
  line: `echo "1 2 3" | … --run stdin.hl` prints `sum=6`. Other `x.in` members are not rewritten. Snippet `stdin`.
- Also measured: `fun void main(String[] args)` runs (args empty: the command line does not forward program arguments yet), `System.exit(3)` exits 3.

## 2026-12-27: a typo can no longer hang the parser

- Measured: an unclosed `(` (`if (e.f(x); }`) in front of call-heavy code made the backtracking parser retry nested constructs exponentially: the
  fuzz corpus produced an input that ran past 60 s (found because new snippets changed which mutations the fuzz test draws, not because of a new
  parser change). The tokenizer now counts speculative attempts (`snapshot()`) and throws `JParseBudgetException` after 1,000,000 (override with
  `-Djeep.parse.snapshotLimit=N`); `HStage01Parser` reports `X404 … look for an unclosed parenthesis, bracket or brace`. That input now fails in
  about 2 s. A full suite run at a limit of 300,000 passed (390 tests), so no valid source in the corpus needs a third of the production limit.
- Snippet `stdin` no longer calls `hasNext()` (the suite's standard input has data and the call blocks).

## 2026-12-27: program arguments

- `hl --run app.hl -- alpha "b c"`: what follows `--` reaches `main(String[] args)` (`HOptions.programArgs`, `HLMain` cuts the command line at `--`;
  the in-JVM run passes them to `main`, the `NExec` path appends them to the command). `TestCommandLineRun.programArgumentsReachMain`.

## 2026-12-27: a module folder as a project

- Measured: `module.hl` (`def module "com.example:shop#1.0.0" { }`) + `src/main/hl/<pkg>/…` with `package` statements, an import across packages and a
  `main` builds `target/hl/com.example-shop-1.0.0.jar`, runs through `hl --run <folder> -- args`, and the jar runs with
  `java -cp jar:runtime com.example.Shop`. Not done: `Main-Class` in the manifest and a runnable (`java -jar`) jar that carries the runtime.
  `TestCommandLineRun.aModuleFolderWithPackagesRuns`.

## 2026-12-27: `scripts/hl`

- `scripts/hl <files|folder> [-- args]` compiles and runs without an installed Nuts workspace (hides the compiler's INFO progress lines, keeps errors,
  returns the tool's exit code). Measured: `hello.hl` exits 0, an unresolved symbol and an exception in the program exit 201.
- Measured and recorded as a limit: `Int x = "text";` compiles (implicit String → Int by parsing) and fails at run time; `TestCommandLineRun` now uses an
  unresolved symbol for its compile-error case.
