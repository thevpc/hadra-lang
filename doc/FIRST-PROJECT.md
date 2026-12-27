# Your first HL project (Standard Dialect v1)

Measured 2026-12-27 against the compiler in this repository. It states what works, how to run it, and what you should not rely on yet.

## Run a program: the short way

```shell
scripts/hl hello.hl                 # compile and run one file
scripts/hl model.hl store.hl main.hl   # several files = one project
scripts/hl myproject                # a folder (module.hl + src/main/hl/…)
scripts/hl app.hl -- alpha "b c"    # what follows -- is main(String[] args)
scripts/hl --java app.hl            # compile only
```

Prerequisites: Java 25 (`JAVA_HOME` or `/usr/lib64/jvm/java-25-openjdk`) and `mvn -o install -DskipTests` run once at the repository root
(jeep first, then `lib/hadra-lang`, `build/hadra-build-tool`, `build/hl`). Exit code `0` is success, `201` a compilation error or an exception in
the program. The rest of this section is what the script does.

## Run a program: by hand

Without an installed Nuts workspace, run the tool from the build output:

```shell
export JAVA_HOME=/usr/lib64/jvm/java-25-openjdk       # the build and the generated classes are Java 25
H=<this repo>/build
RT=~/.m2/repository/net/thevpc/hl/hadra-lang/1.2.0.0/hadra-lang-1.2.0.0.jar   # the runtime library you just installed (mvn install in lib/hadra-lang)
JP=~/.m2/repository/net/thevpc/jeep/jeep/1.2.9/jeep-1.2.9.jar
CP="$RT:$JP:$H/hadra-build-tool/target/classes:$H/hl/target/classes:$H/hl/target/dependency/*"
java -cp "$CP" net.thevpc.hl.build.HLMain --run hello.hl            # one file
java -cp "$CP" net.thevpc.hl.build.HLMain --run model.hl store.hl main.hl   # several files: the root is the folder they share
java -cp "$CP" net.thevpc.hl.build.HLMain --run .                    # a folder
java -cp "$CP" net.thevpc.hl.build.HLMain --run app.hl -- alpha "b c"   # what follows -- is main(String[] args)
```

The `target/dependency` folder of `build/hl` holds copies of the runtime and jeep jars that go stale after a rebuild: that is why `$RT` and `$JP` (from `mvn install`) come first.

With a Nuts workspace that has `hl` installed this is `nuts hl --run …` (untested here: the workspace of this machine has no `hl`).
Standard input works (`new Scanner(System.in)`; the dialect spells `System.in` as `HDefaults.stdin()` because `in` is an operator word) and `System.exit(n)` exits with `n`. Exit code `0` is success, `201` a compilation error or a program that threw. A crash prints the program's own stack frames and `RJ03`.

## A module folder

```
shop/
  module.hl                       def module "com.example:shop#1.0.0" { }
  src/main/hl/shop/model/Item.hl  package shop.model; ...
  src/main/hl/shop/app/Main.hl    package shop.app; import shop.model.*; fun void main(String[] args) { ... }
```

`hl --run shop` builds `shop/target/hl/com.example-shop-1.0.0.jar` (checked: packages, an `import` across packages, `main`, `--` arguments).
The top-level functions of a module belong to the module class named after the artifact (`com.example.Shop`), so the jar runs on its own:

```shell
java -cp shop/target/hl/com.example-shop-1.0.0.jar:$RT com.example.Shop a b
```

The jar has no `Main-Class` and does not carry the runtime library: `java -jar` does not work yet.

## A file

Start with `@dialect prelude;` (or a `def module` header). Types are `Int Long Double Bool Char String`; `Int?` may be null, `Int!` and plain
`Int` are the primitive. Functions put the return type first:

```hl
@dialect prelude;
import java.util.*;

@immutable type class Item(String name, Int qty, Double price) {
  fun Double total() -> qty * price;
}
fun Double grandTotal(List<Item> l) { Double t = 0; for (Item i : l) t += i.total(); return t; }

var items = new ArrayList<Item>();
items.add(Item("pen", 3, 1.5));
println($"total: ${grandTotal(items)}");      // interpolation is $name and ${expr}
```

## What is checked at compile time

| You write | The compiler refuses |
|---|---|
| `@immutable` / `@value` class | a non-`@final` field, an assignment to a field in a method, a `List`/`Map`/array field (`HL-E-IMMUTABLE`) |
| `@const List<Int> xs` | a mutable declared type (`HL-E-CONST`) |
| `@nullsafety on;` and `String? s` | `s.length()` before a test of `s`, `String s = null` (`HL-E-NULL`) |

All three are **textual** checks over the source as written: they catch the common mistakes, they are not proofs. A field of a mutable user class,
or a name declared twice, is not followed.

## Not available yet (so you do not build on it)

- A lambda with no target type: `val f = (Int a) -> a;` is refused; declare `Function<Int,Int> f = a -> a;`.
- `Int x = "12";` compiles: a `String` converts to `Int` implicitly by parsing it at run time, so `Int x = "text"` throws `NumberFormatException` when it runs
  instead of failing to compile. Declare what you mean, and do not rely on the compiler to catch a string/number mix-up.
- Flow-sensitive null safety beyond the textual rules above.
- Program arguments are forwarded (`-- a b`), but only on the in-JVM run path and through `NExec` when a Nuts workspace resolves the jar (the latter is untested here).
- Running a project that has Maven/Nuts dependencies through the plain `java -cp` path: the in-JVM run only has this tool's class path.
- `hl` as an installed command, jar packaging for distribution and fetching a syntax pack by Nuts coordinate were not exercised (no `hl` in the
  Nuts workspace of this machine).
- Positions inside a `def syntax` expansion map to the start of the form, not the exact column.
- Lowercase Java type names (`int`, `double`) are still accepted as legacy aliases of `Int`, `Double`.

## If something looks wrong

Run the generated Java: the compiler keeps it under `target/hl/generated-java`. A compile error that points at generated text, or a program
that behaves differently from the source, is a compiler bug worth reporting with the smallest file that shows it.
