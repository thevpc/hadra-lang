# Hadra Lang — status, measured (2026-12-24)

Read this before starting a project. It says what was *run*, not what the specs promise.

## 1. Which language is implemented

The compiler in `build/hadra-build-tool` implements the **legacy dialect** (the one in
`src/test/resources/net/hl/test/compiler/success`): `fun`, `init(...)` constructors,
`class A : B`, `$"…"` interpolation, `int[10] a(2)`, `@(private static)`, … .

The **Standard Dialect v1** decided in `spec/HL-DIALECT-V1-DECISIONS.md` and `spec/HL-GRAMMAR.md`
(`type class`, `def op`, templates, lexicons, `@value`, contracts, `fun this(...)`, …) is **not
implemented at all**: nothing parses it. `examples/shopkit/shopkit.hl` is a design probe in that
syntax and cannot be compiled. A first project written today is a legacy-dialect project.

## 2. What is verified: programs compiled, run, and their output compared

`TestEndToEnd` (43 programs, all passing) compiles HL to Java, compiles that with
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
* `switch`: only the `case n:` form; `case n ->` does not parse. Cases do not fall through (a `break` is added).
* Field modifiers: `static int K` works; `@static int K` is accepted too; `@(static) int K` does not parse.
* Legacy tests that still fail (12 of 131, none new): `0008` (inference cycle through `var`), `0013/0019/0020/0021`
  (tuple type syntax, null-safety operators, array selectors),
  `0038` (`try int(str) catch 0`), `TestGenerateJava 0047/0013`, `TestSimple 0019`, and the three `TestCompilerJarSuccess`
  runs of the same files. Several use syntax that was never finished; they need to be curated, not just fixed.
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
cd hadra-lang/build/hadra-build-tool && mvn -o test                              # 131 tests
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
