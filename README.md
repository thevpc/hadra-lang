# Hadra Lang

**A small, extensible JVM language for building domain-specific languages.**

Hadra Lang (**HL**) is a statically typed, multi-paradigm language that compiles to Java source or bytecode and interoperates fully with the Java ecosystem. It keeps a small, stable kernel and builds the rest (operators, control constructs, even `if` and `for`) from the same extension mechanisms it hands to you.

> **Status: experimental.** HL is not production ready. [`doc/STATUS.md`](doc/STATUS.md) records what has been compiled, run and verified, and what has not. Read it before starting a project.

---

## Why HL

Java and Scala are powerful, but code gets verbose or complicated sooner or later. HL began as the scripting language of [Hadrumaths](https://github.com/thevpc/hadrumaths), a scientific library for algebraic calculus. That work showed that a language with open operators and extension functions suits any domain whose notation differs from a general-purpose language's.

HL asks one question: **what if the language bent to the domain, instead of the domain bending to the language?**

## Design principles

| | Principle | In practice |
|---|---|---|
| **D1** | **DSL first** | Building DSLs is a primary use case. |
| **D2** | **Syntax is extensible at compile time** | Extensions load through the preprocessing layer and are distributed and versioned with [Nuts](https://github.com/thevpc/nuts). |
| **D3** | **Constructs are not keywords** | `if`, `while`, `for`, `switch` and `try` are constructs that can be overloaded or replaced. |
| **D4** | **Minimal kernel** | The kernel only bootstraps, parses, binds, type-checks and lowers. Modifiers are annotations. |
| **D5** | **Open operators** | Operators are declarations, not a closed set, and may be Unicode or mathematical symbols. |
| **D6** | **Openness and adaptation** | Values and types adapt to other types explicitly, deterministically and at a known cost. |
| **D7** | **Predictable implementation** | Performance-relevant choices can be declared and verified by the compiler, not guessed. |

Beyond these: more precise semantics, better checking (the compiler does more work, you write no more), conciseness (write less, do more), and readability (meaningful statements).

The full design is in the [language specification](doc/spec/HL-SPEC.md).

## A taste of HL

Everything below is from the Standard Dialect v1, and what the current compiler reads of it is listed in [`doc/STATUS.md`](doc/STATUS.md).

**Hello world** is a one-line file, `hello.hl`:

```java
println("Hello world");
```

**Domain notation** comes from operator declarations and extension functions:

```java
@value type Money(Long cents, String currency) {
    def op Money (this + Money) { require(currency == value.currency, "currency mismatch"); }
    def op Money (this * Int)   -> Money(cents * value, currency);
    def op Money (Int * this)   -> this * value;
}

fun Bool String.isBlank() -> length() == 0;     // extension function
```

**Tuples, ranges, null safety and pattern switches** are part of the language:

```java
var (q, r) = divmod(17, 5);                     // destructuring
(a, b) = (b, a);                                // swap

var String s = user?.address?.city ?? "unknown";   // null-safe navigation

var Int kind = switch (x) {
    case 2, 3+1..6, 10 -> 1;                    // alternatives and ranges
    case is String v   -> v.length();           // type patterns
    default            -> 0;
};
```

**Your own control constructs** need no compiler change. Mark a function `@construct`:

```java
@construct fun void retry(Int times, Runnable body, Runnable else_) {
    for (var Int k = 0; k < times; k++) { body.run(); }
    else_.run();
}

retry 3 { work(); } else { giveUp(); }
```

**Architecture rules are code.** Roles, contracts and layers are checked at compile time:

```java
def layers App strict { Web > Service > Repository }
```

**A project fits in one file.** Coordinates and dependencies are declared in a module header:

```java
def module "org.example:shopkit#1.0" {
    deps {
        "net.thevpc.nuts:nuts#1.2.0";
        "org.junit.jupiter:junit-jupiter#5.10.2" for test;
    }
}
```

More programs live in [`doc/examples`](doc/examples): `shopkit`, `calc`, `inventory`, `jobs`, `ledger`, `pipeline`, `wordstat` and `workspace`.

## Features

**Language**
- Multi-paradigm and statically typed, with Java-compatible generics, classes, interfaces and enums
- Open operators with Unicode support, including prefix, postfix, around and mixfix forms (`n!`, `|x|`, `m[i, j]`)
- Extension functions and open enums
- Overridable `if`, `while` and `for`, plus user-defined constructs and quantifiers
- Compile-time templates (`@template`)
- `for` and `try` as expressions, with `yield`
- Tuples, ranges (`a..b step n`), chained comparisons (`0 < r <= 10`) and null-safety operators
- `@value` classes with structural equality

**Project and tooling**
- Dependencies and versions declared in the language itself, with Maven POM synchronization
- A preprocessing step that can run HL scripts, so dependencies can be dynamic
- Output as Java source or bytecode
- Editor support: the standalone HadraLang LSP server ([`lsp-hadra`](ide-support/lsp-hadra)) speaks LSP over stdio and is used by the NetBeans plugin ([`hl4nb`](ide-support/hl4nb)) and the IntelliJ plugin ([`hl4idea`](ide-support/intellij)), alongside a VS Code grammar under [`ide-support`](ide-support)

## Direction

The goal is a **Standard Dialect v1** built with the same extension mechanisms it exposes, so the language you use and the language you extend are one.

Today the compiler implements the legacy dialect, and v1 is read by a front end that rewrites v1 source into it before parsing. The examples in `doc/examples` compile and run through that path and are checked by the test suite.

The remaining work is tracked, with the checks and features that are accepted but not yet enforced, in the *Known gaps* of [`doc/STATUS.md`](doc/STATUS.md) and in [`doc/spec/TODO.md`](doc/spec/TODO.md). Both are the authority on what is missing.

## Getting started

HL is distributed through the [Nuts](https://github.com/thevpc/nuts) package manager:

```shell
echo 'println("hello world");' > hello.hl
nuts install hl
hl run hello.hl

hl new "com.example:hello#1.0"     # a module: module.hl, src/main/hl, src/test/hl
cd hello && hl run                 # also: hl build, hl test, hl clean, hl deps, hl sync-maven
```

The sources are a Maven multi-module project (see the root `pom.xml`).

The best way to see what works is to run the unit tests of [`build/hadra-build-tool`](build/hadra-build-tool): `TestEndToEnd` compiles HL programs, runs them and compares their output.

## Repository layout

| Path | Contents |
|---|---|
| [`lib/hadra-lang`](lib/hadra-lang) | Runtime library (`net.hl.lang`) |
| [`build/hadra-build-api`](build/hadra-build-api) | The extension API (`HTypeExtension`): the only dependency an external extension needs |
| [`build/hadra-build-ext`](build/hadra-build-ext) | The built-in extensions (`@data`, `@builder`, `@immutable`, `@value`), registered through `ServiceLoader` like any external one |
| [`build/hadra-build-core`](build/hadra-build-core) | The compiler (parser, resolver, generators, extension engine) |
| [`build/hadra-build-tool`](build/hadra-build-tool) | The effective tool: core + built-in extensions, and the end-to-end test suite |
| [`build/hl`](build/hl) | The `hl` command-line tool |
| [`build/hadra-maven-plugin`](build/hadra-maven-plugin) | Maven integration |
| [`ide-support`](ide-support) | Compiler-backed IDE model (`lsp-core`), standalone HadraLang LSP server (`lsp-hadra`), NetBeans plugin (`hl4nb`), IntelliJ plugin (`hl4idea`) and editor grammars |
| [`doc`](doc) | Specification, grammar, status, examples and the [open ebook](doc/ebook/hadra-lang-book.md) |

## Documentation

- [Status, measured](doc/STATUS.md): what is implemented and verified today
- [Language specification](doc/spec/HL-SPEC.md): architecture, kernel and extension model
- [Standard Dialect v1 decisions](doc/spec/HL-DIALECT-V1-DECISIONS.md) and [grammar](doc/spec/HL-GRAMMAR.md)
- [Modules design](doc/spec/HL-MODULES-DESIGN.md) and [CLI](doc/spec/HL-CLI.md)
- [Compiler examples](build/hadra-build-tool/src/test/resources/net/hl/test/compiler/examples/README.md)

## Contributing

HL is early and its design is open. Issues, experiments and DSL use cases are welcome, and a DSL you could not express cleanly is the most useful report.
