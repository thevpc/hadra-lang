# HL Grammar and Syntax Specification — Standard Dialect v1

**Status:** Draft, normative for the *standard dialect* only. It encodes the decisions of
`HL-DIALECT-V1-DECISIONS.md` (items marked PROPOSED there are encoded as proposed here and
flagged `[open]`). Kernel-level questions (OD-01, OD-02, OD-04) are untouched: this grammar is what
the **standard prelude** contributes on top of the kernel, and an extension may add, overload,
replace or undefine any production (SPEC §8.3).

## 0. Notation

```
A ::= B C        sequence                 A ::= B | C      choice
[ X ]            optional                 { X }            zero or more
{ X }+           one or more              X // sep         one or more X separated by sep
'tok'            literal token            <Name>           lexical class
(* … *)          comment                  ⟨ … ⟩            semantic rule, not syntax
```

Every production keeps trivia and tokens in the CST (INV-1). Semantic rules in ⟨ ⟩ are applied by
binding, not by the parser.

---

## 1. Lexical structure

### 1.1 Trivia

```
Trivia     ::= Whitespace | LineComment | BlockComment
LineComment::= '//' { any char except line terminator }
BlockComment::= '/*' … '*/'          (* not nested, as Java *)
DocComment ::= '/**' … '*/'          (* a BlockComment with a doc role *)
```

### 1.2 Identifiers and keywords

```
Identifier ::= IdStart { IdPart }          (* Unicode ID_Start/ID_Continue, plus '_' and '$' inside a name;
                                              a lone '$' token is the index placeholder, §6.8 *)
TemplatedIdent ::= { IdFragment | Splice }+                 (* at least one Splice, no trivia between parts *)
IdFragment ::= IdStart { IdPart } | IdPart { IdPart }
Splice     ::= '\{' ConstExpr '}'                           (* name splice, templates only: create\{T}, \{T}Repo *)
```

The kernel has **no** keywords. The standard dialect has two groups of words:

```
reserved     : import return break continue
               true false null this super
heads (soft) : var fun type def
```

Everything else is a **construct or contextual word** registered by the prelude (SPEC D3): the
control forms `if elseif else while do for switch case default try catch finally throw`, the kind
words `package op lexicon precedence` and registered extension kinds (after `def`), and the operator
words `is in as step count`. Contextual rules (decided):

- The four heads `var fun type def` are heads **only at statement or member start**, and only when
  followed by an identifier, a kind word, `(` (a tuple target after `var`) or `<` (type parameters
  after `fun`). Everywhere else they are ordinary identifiers: `input(type = "text")`, `x.type`,
  `var String type = "t";`, `type = 3;`.
- Kind words (`package`, `op`, `lexicon`, …) are meaningful only directly after `def`, so `op` and
  `package` stay legal names (a method called `op`, a variable named `package` are unaffected).
  `yield`, `new`, `throw` and the other control words are constructs/soft words, not reserved (SPEC D3). `type` has no kind word: `type X` declares a class and every other
  kind is an annotation before the head (`@interface type`, `@enum type`, `@record type`, …); `class`,
  `interface`, `enum`, `alias` are ordinary identifiers.
- `is`, `!is`, `in`, `!in`, `as`, `step`, `count` are operators only in infix position, i.e. right
  after a complete operand; elsewhere they are identifiers (`var in = 3;` is legal).
- `val` does not exist; only `var`. `val`-like meaning (`@final`, alias `@val`), `const`, `readonly` and every Java modifier are annotations (§3).
- `extends`, `implements`, `instanceof`, `class`, `interface`, `enum`, `record`, `struct` as declaration keywords are not syntax (`type` + kind annotation).
  `new` appears only in the anonymous-class form and as a legacy alias (§6.5).

### 1.3 Literals

```
IntLit     ::= Digits [IntSuffix] | '0x' HexDigits | '0b' BinDigits      (* '_' allowed between digits *)
FloatLit   ::= Digits '.' Digits [Exp] [FloatSuffix] | Digits Exp
Digits     ::= digit { digit | '_' }
CharLit    ::= "'" ( EscapeSeq | any char except "'" and "\" ) "'"
StringLit  ::= '"' { StringChar | EscapeSeq } '"'
TextBlock  ::= '"""' … '"""'
PrefixedLit::= Identifier<adjacent> StringLit | Identifier<adjacent> TextBlock      (* p"…" t"…" d"…" $"…" *)
NumSuffixLit ::= (IntLit | FloatLit)<adjacent> Identifier                          (* 1î, 3.5f *)
BoolLit    ::= 'true' | 'false'
NullLit    ::= 'null'
```

- `<adjacent>`: no trivia between the two tokens. A prefix or suffix is meaningful only if an active
  extension registered it; otherwise the compiler reports "unknown literal prefix/suffix" (not a
  silent identifier + string).
- Single quotes are **chars only**; `'hello'` is a lexical error in the dialect.
- `$"…"` is the interpolating prefix. Inside the string: `$ident` (identifier characters only, no
  member access — `$user.name` is `$user` followed by the text `.name`), `${ Expr }`, `\$` for a
  literal dollar, and the usual escapes; a `$` followed by neither an identifier start nor `{` is
  literal. Inside `${ … }` the lexer switches to expression mode with a **mode stack**: braces are
  balanced and nested string / `$"` literals need no escaping
  (`$"a ${ ok ? "y" : "n" } b"`). `$"""…"""` behaves the same. Parts are `InterpolationPart`
  nodes kept raw in the CST. No format specifier in v1 (call a formatting function in `${ }`).

### 1.4 Operators and delimiters

Delimiters (closed set): `( ) [ ] { } , ; . @ :` plus the tokens below.

Operator tokens (longest match among declared operators, SPEC §6.4):

```
. ?. .# ..  ..< <.. <..< ... :: ->
?[                                   (* null-safe index, one token *)
+ - * / % ** ++ -- ! ~
<< >> >>>  & | ^  && ||  ??
== != < <= > >=  === !==             (* == is Object.equals, === is strict substitutability, same rule for primitives and references *)
= += -= *= /= %= **= <<= >>= >>>= &= |= ^= ??= ?=
? :                                  (* ternary *)
```

Lexing rules:

1. `?.` is a single token **unless** the next character is a digit (`c ?.5 : 1` is `c ? .5 : 1`).
2. `?[` is a single token; `? [` (with trivia) is a ternary `?` followed by a list literal.
3. `..<`, `<..`, `<..<`, `...` win over `..` by longest match; `a<..b` as a generic is impossible
   because `<` followed by `.` cannot start type arguments.
4. `>` is always a single token in the lexer; `>>`, `>>>`, `>=`, `>>=` are recognised by the parser
   when not closing type arguments (Java technique).
5. `!` after an expression with **no** trivia and **not** followed by `=` is the postfix non-null
   assertion `[open]`.
6. Unicode math operators/superscripts/subscripts (`√ ∛ ² ⁴ ₂`) exist only when declared by an
   extension (D5) and are tokenised with that extension's operator set.

---

## 2. Compilation unit

```
CompilationUnit ::= { DepsDecl } { SyntaxDecl | Directive } [ PackageDecl ] { ImportDecl | ImportDef } { Member | Statement }
```

A file may mix members and top-level statements (script mode); initialisation order is textual
for statements and fields, declaration order is irrelevant for names (SPEC §5.4; OD-08 open).

### 2.1 Directives (kernel header, loaded **before** extensions)

Project coordinates and dependencies are no longer directives: `@project` and `@deps` are
replaced by the module block (§2.3), which precedes the directives.
`def syntax` (syntax extensions) is a header construct, not a directive (`SyntaxDecl`, §2.2).

```
Directive   ::= '@dialect' ( 'prelude' | 'none' | Coordinate ) ';'
              | '@locale' '(' StringLit ')' ';'                 (* BCP 47 tag; selects the rule table for plural/singular, DECISIONS §8.8; module-wide default via the reserved prop hl.locale *)
              | '@nullsafety' ( 'off' | 'warn' | 'on' ) ';'     (* default: warn; file scope; module-wide default via the reserved prop hl.nullsafety, DESIGN §6 *)
Coordinate  ::= StringLit            (* "group:artifact#version" — string, so it is never parsed as syntax *)
ForScope    ::= 'for' Identifier { Identifier }        (* compile | test | optional ... [open] *)
```

### 2.2 Package and imports

```
PackageDecl ::= 'def' 'package' QualifiedName ';'          (* `package` is a kind word after `def`, not a keyword; optional: without it a file takes the package of its folder under `src/main/hl` or `src/test/hl` (HL-MODULES-DESIGN.md, Packages) *)
ImportDecl  ::= 'import' ImportTarget [ 'as' Identifier ] ';'
ImportTarget ::= QualifiedName '.' '*'                              (* everything a package exposes, own members and exports *)
              | QualifiedName '.' '@' ( Identifier | '(' Identifier { Identifier } ')' )   (* the listed kinds of a package: `types`, `factory`, `implicit`, …, §13.6 *)
              | QualifiedName                                        (* one name *)
ImportDef   ::= 'def' 'import' ImportTarget ';'     ⟨ in a package or module file: applied to whoever imports the package, or opts in with `@auto def deps` (SPEC §13.6) ⟩
SyntaxDecl  ::= { Annotation } 'def' 'syntax' ( QualifiedName | StringLit | 'path' StringLit ) ( ';' | '{' … '}' )   ⟨ activation has no body ⟩
QualifiedName ::= Identifier { '.' Identifier }
```

`import a.b.Math.*;` imports static members when `a.b.Math` resolves to a class, types when it
resolves to a package. There is no `static` and no `**`.

### 2.3 Module header (replaces the former `@project` / `@deps` directives)

See HL-MODULES-DESIGN.md for the semantics. The module block is a **header construct**: the
kernel parses it before extensions are loaded (like the directives of §2.1), so it must come
first in the file; a `def module` anywhere else is an error.

```
CompilationUnit ::= [ ModuleDef ] { DepsDecl } { SyntaxDecl | Directive } [ PackageDecl ] { ImportDecl | ImportDef } { Member | Statement }
                    (* header constructs come first, in this order; `def deps` may appear in any file (merged) *)

ModuleDef     ::= 'def' 'module' [ Coordinate ] '{' { ModuleSection } '}'
                                     (* identity optional: dependency-only fragment or anonymous aggregator *)
ModuleSection ::= DepsSec | ModulesSec | PropsSec | VersionsSec | ReposSec | InfoSec | MavenSec
                                     (* each section at most once per block *)
Sep           ::= ';' | ','          (* optional between entries; every entry starts with a string or a name *)

DepsSec       ::= 'deps' '{' { Coordinate [ ForScope ] { 'without' StringLit } [ Sep ] } '}'
                                     (* ForScope as in §2.1: `for test`, `for runtime`, `for optional`, `for test optional` *)
ModulesSec    ::= 'modules' '{' { [ '!' ] StringLit [ Sep ] } '}'      (* path or glob; '!' excludes *)
PropsSec      ::= 'props' '{' { PropName ( '=' | '?=' ) StringLit [ Sep ] } '}'
PropName      ::= Identifier { '.' Identifier }
VersionsSec   ::= 'versions' '{' { StringLit [ ( '=' | '?=' ) StringLit ] [ Sep ] } '}'
                                     (* no '=': BOM import, the string must carry #version;
                                        with '=': managed version of group:artifact[:classifier] *)
ReposSec      ::= 'repositories' '{' { ( { Annotation } StringLit | '!' StringLit ) [ Sep ] } '}'
InfoSec       ::= 'info' '{' { InfoKey '=' StringLit [ Sep ] } '}'
InfoKey       ::= 'description' | 'url' | 'organization' | 'license' | 'scm' | 'developer'
MavenSec      ::= 'maven' '{' TextBlock '}'
```

- `DepsDecl` is sugar for a module fragment `def module { deps { … } }` (DESIGN D20: per-file, unioned,
  conflicts are errors); it is a header construct like `ModuleDef`, any number per file, before the body.
  `@auto` on it also applies the dependency module's `def import`/`def syntax` (SPEC §13.6) ⟨ proposed ⟩:
  ```
  DepsDecl ::= { Annotation } 'def' 'deps' ( Coordinate [ ForScope ] { 'without' StringLit } | '{' DepsEntries '}' ) [ ';' ]
  ```
- `Coordinate` is a `StringLit` (§2.1): `"group:artifact[:classifier]#version[?packaging=pom]"`,
  never parsed as syntax. Unquoted coordinates are not in v1.
- `${name}` inside the strings of a module block is expanded by the module processor, not by the
  language (plain strings have no interpolation); `\${` writes a literal `${`.
- `=` assigns an own value, `?=` assigns a default that applies only if nothing else sets the
  value (DESIGN §6). `?=` is also declared as an assignment operator in §1.4. Edge case: an
  unnamed parameter with a default written without a space, `fun f(Int?= 3)`, now lexes as
  `?=`; write `Int? = 3`.
- The header lexer recognizes `=`, `?=` and `!` itself, since it runs before the dialect's
  operator declarations are loaded.
- `deps`, `modules`, `props`, `versions`, `repositories`, `info`, `maven`, `without` are
  contextual words that exist only inside a module block; `for` keeps its §2.1 form.
- `@project` and `@deps` are removed in favor of `ModuleDef`; `@dialect`, `@locale`
  and `@nullsafety` remain file-level directives. Their module-wide defaults are the
  reserved props `hl.locale` and `hl.nullsafety` (DESIGN §6); a file directive wins for its file.

## 3. Declarations

After optional annotations, every declaration starts with one of four **heads**:

| Head | Introduces | Examples |
|---|---|---|
| `var` | values: locals, fields, top-level | `var x = 3;`, `var Customer ana("c1");`, `var (a, b) = f();` |
| `fun` | functions and constructors | `fun String f()`, `fun this(Int x) -> this(x, 0)` |
| `type` | types; plain `type` is a class, other kinds are annotations before the head | `type Money(Int c)`, `@interface type Shape`, `@enum type Color`, `@record type P(Int x)`, `type Id = A \| B` (alias), `@service type S` |
| `def` | any other definition, followed by a kind word | `def op` (operators), `def lexicon`, `def precedence`, `def role` / `def contract` / `def layers` (architecture rules), extension kinds |

```
Member      ::= { Annotation } MemberBody
MemberBody  ::= VarDecl | FunDecl | CtorDecl | TypeDecl | DefDecl | InitBlock
InitBlock   ::= Block                         ⟨ `@static { … }` is a static initializer, `{ … }` an instance
                                                initializer; bare statements in a class body are an error ⟩

Annotation  ::= '@' QualifiedName [ '(' [ AnnArg // ',' ] ')' ]
              | '@' '(' Identifier { Identifier } ')'      (* grouped: @(private final) *)
AnnArg      ::= [ Identifier '=' ] Expr
```

Annotations come **before** the head: `@value type Money`, `@override fun toString()`,
`@const var VAT = 19;`. Java's modifiers exist only as annotations (`@public @private @protected
@static @final @abstract @synchronized @volatile @transient @native @implicit @override`; Java's
`@Override` is the same annotation as `@override`). There are no bare modifier keywords.
`@override` is optional and, when present, makes it an error if nothing is overridden
(`HL-E-NOT-OVERRIDE`). The prelude also defines `@open @value @template @const @readonly
@immutable @static`.

Immutability is a family of annotations; `val` does not exist, and `var` means "variable
declaration" (Java's own `final var` is the precedent for `@final var`):

| Annotation | Meaning |
|---|---|
| `@final` (alias `@val`) | the variable/field cannot be re-assigned (Java `final`) |
| `@readonly` | nothing may be mutated **through this reference**; the object may change elsewhere |
| `@const` | deeply immutable: the type must be `@immutable` (or an immutable array/collection view), else `HL-E-NOT-CONST` |
| `@immutable` (on a type) | every instance is deeply immutable |

`@const var x = 3;`, `@final var list = ArrayList();`. The JVM cannot make an array immutable at
run time, so `@const Int[]` is enforced statically (no element write through the reference, no
escape to a non-const parameter) and passing it to Java code requires a defensive copy.

**Type extensions.** An annotation on a type can be backed by an extension (`net.hl.compiler.ext.HTypeExtension`): it reads the
declaration (its fields, including the implicit backing fields of properties, its declared methods, its annotations) and answers with
checks and members written in the language, which are inserted into the body before anything is resolved, so HL code calls them like
any other member. An extension of the prelude is always on; any other is wired into a file by an import of its package
(`import com.acme.ext.*;` or `import com.acme.ext.Data;`), it is found on the class path (`ServiceLoader`), and an annotation of an
extension that is not wired does nothing. The built-ins are the reference implementations:

| Annotation | Effect |
|---|---|
| `@data` | `toString` (`P(x=1, y=2)`), `equals` and `hashCode` over every field, backing fields of properties included, except fields marked `@exclude`; each only if the type does not declare it |
| `@builder` | nested `Builder` with one fluent method per field and `build()`; `T.builder()`, `Builder.from(t)`, `t.toBuilder()`; `HL-E-BUILDER` if the type is generic or has constructor-only (`@param`) parameters |
| `@immutable` | fields are `@final`; a setter (`setX(v)`) is `HL-E-IMMUTABLE`; a property of the type has no setter, whatever it declares |
| `@value` | implies `@immutable`; emitted as a **Java record** (`ValueObject`, `===` field-wise); every field must be a primary parameter (`HL-E-VALUE`) |

**Value classes.** `@value` on a class declares a type without identity; primitives are the
built-in value types, and the language draws no primitive/reference line (§DECISIONS 7.12).

```hl
@value type Point(Int x, Int y);
```

- Implies `@immutable`: every field is `@final` and of a value or `@immutable` type; otherwise
  `HL-E-VALUE-FIELD`.
- May extend only other value classes or interfaces, and cannot be extended by an identity class.
- `===` compares field by field (same exact type); `==` defaults to a generated field-wise
  `equals` unless overridden; `hashCode`/`toString` are generated likewise.
- Identity-only operations are rejected at compile time on a value type, a type variable bounded
  by one, and `Object`-typed expressions the compiler can prove are values:
  `synchronized`, `wait`/`notify`, `System.identityHashCode`, weak/soft references,
  `HL-E-NO-IDENTITY`. On other `Object`-typed expressions they remain legal and fail at run time
  as Java does.
- Until the JVM target has real value classes, the backend lowers `@value` to an ordinary final
  class with the generated members; the compile-time rules above are the same on every target,
  so source does not change when the backend does.

### 3.1 Variables — `var`

```
VarDecl     ::= 'var' ( TupleDeclarator | Declarator // ',' ) ( ';' | ⟨ omitted when the last declarator's initializer ends in a Block ⟩ )
Declarator  ::= [ VarType ] DeclName [ VarInit ]          ⟨ the type may be omitted only with '=' (inferred) ⟩
VarType     ::= Type | DimType
DeclName    ::= Identifier
VarInit     ::= '=' Initializer
              | '(' [ Argument // ',' ] ')' [ Block ]      (* constructor-call or array form;
                                                              the block is an initializer block, §6.5 *)
Initializer ::= Expr | ArrayLit
TupleDeclarator ::= '(' TupleTarget // ',' ')' [ '=' Expr ]
TupleTarget ::= Identifier | '(' TupleTarget // ',' ')'
```

After `var`, two name groups mean *type then name* (`var Customer ana`), one means *name* and needs
`=` (`var x = 3`). Examples (all valid):

```hl
var a = 3;
var Int b = 4, c = 5;
var (f, g) = n();
var param p();                   // declaration-site factory (SPEC §9.5)
var StringBuilder s("hello");    // single quotes are chars only
```

The Java form `Type name = …;` is not part of the dialect: a statement that starts with a type name
is an expression statement.

### 3.2 Functions and constructors — `fun`

```
FunDecl     ::= 'fun' [ TypeParams ] [ Type ] [ Receiver '.' ] Identifier
                '(' [ Param // ',' ] ')' [ ThrowsClause ] FunBody
Receiver    ::= Type                                     (* extension function: fun Bool String.isBlank() *)
CtorDecl    ::= 'fun' 'this' '(' [ Param // ',' ] ')'
                ( '->' 'this' '(' [ Argument // ',' ] ')' ';' | Block )
Param       ::= { Annotation } Type [ '...' ] [ Identifier ] [ '=' Expr ]
ThrowsClause::= 'throws' Type // ','
FunBody     ::= '->' Expr ';' | Block | ';'              (* ';' = abstract / interface member *)
```

- Return type is omitted only with `->` (inferred) or with a block body (⇒ `Void`).
- `fun this(…)` declares a secondary constructor; `this` can never be a method name, so no
  user method (`init`, `op`, …) is shadowed. The first statement of a block body may be a
  `this(…)` or `super(…)` call; the arrow form delegates to another constructor.
  `@implicit fun this(Long cents)` is a conversion constructor.
- Parameters keep the form `Type name`; only declarations use `var`.

### 3.3 Operators and other definitions — `def`

```
DefDecl     ::= OpDecl | LexiconDecl | PrecedenceDecl | ExtDef      (* role / contract / layers come from the contracts pack, §3.6 *)
OpDecl      ::= 'def' 'op' Type OpPattern FunBody
OpPattern   ::= '(' OpElem { OpElem } ')'
OpElem      ::= 'this' | Type [ Identifier ] | OpToken
OpToken     ::= (* an operator or delimiter token that is not part of a Type: + - * / ! ~ [ ] | : ? , … *)
LexiconDecl ::= 'def' 'lexicon' Identifier ( '=' | '+=' ) Expr ';'          ⟨ DECISIONS §8.9 ⟩
PrecedenceDecl ::= 'def' 'precedence' Identifier '{' { GroupRel | GroupAssoc } '}'   ⟨ §6.9 ⟩
ExtDef      ::= 'def' ExtKind … ⟨ kinds registered by extensions ⟩
```

`def op ReturnType (pattern) body` declares an operator by the **shape of its use**, so every
fixity is one syntax:

```hl
def op Money (this + Money)            { … }          // binary, left operand is the receiver
def op Money (Int * this)              -> this * value;   // left operand of another type
def op Money (-this)                   -> Money(-cents, currency);   // prefix
def op Long  (this !)                  -> factorial(this);           // postfix
def op Bool  (this < Money)      -> cents < value.cents;       // operand named
def op Matrix (this [ Int , Int ])     -> at(value, value2);         // mixfix: m[i, j]
def op Double (| this |)               -> abs(this);                 // around
```

- Operands are `this` or a type with an optional name. A single unnamed non-`this` operand is
  named `value`, a second `value2`; more than one unnamed operand beyond that is an error
  (`HL-E-OP-NAMES`) and must be named.
- An operator needs at least one operand; a pattern with no `this` is a free operator on its operand
  types.
- Precedence comes from the group of the pattern's first operator token (§6.9); `op` is only a kind
  word after `def`, so a method or variable called `op` is unaffected.

### 3.4 Types — `type`

```
TypeDecl    ::= ClassDecl | InterfaceDecl | EnumDecl | EnumExt | TypeAlias | ExtTypeDecl
ClassDecl   ::= 'type' 'class' QualifiedName [ TypeParams ] [ PrimaryCtor ] [ ':' SuperList ] ClassBody
InterfaceDecl::= 'type' 'interface' QualifiedName [ TypeParams ] [ ':' SuperList ] ClassBody
EnumDecl    ::= 'type' 'enum' Identifier [ PrimaryCtor ] [ ':' SuperList ]
                '{' [ EnumConst // ',' ] [ ',' ] [ ';' { Member } ] '}'
EnumConst   ::= { Annotation } Identifier [ '(' [ Expr // ',' ] ')' ] [ ClassBody ]
EnumExt     ::= 'type' 'enum' QualifiedName '+=' '{' [ EnumConst // ',' ] [ ',' ] '}'     (* adds constants to an @open enum, DECISIONS §9.1 *)
TypeAlias   ::= 'type' 'alias' Identifier [ TypeParams ] '=' Type { '|' Type } ';'
ExtTypeDecl ::= 'type' ExtKind QualifiedName …       ⟨ kinds registered by extensions: service, entity, concept, … ⟩
SuperList   ::= SuperRef // ','
SuperRef    ::= Type [ '(' [ Expr // ',' ] ')' ]
              ⟨ elements with '(' …')' are the superclass call; a bare Type is resolved by type
                at binding: class ⇒ superclass with no-arg constructor, interface ⇒ interface;
                at most one superclass ⟩
PrimaryCtor ::= '(' [ CtorParam // ',' ] ')'
CtorParam   ::= { Annotation } [ 'var' ] Type Identifier [ '=' Expr ]
ClassBody   ::= '{' { Member } '}' | ';'
TypeParams  ::= '<' TypeParam // ',' '>'
TypeParam   ::= { Annotation } [ '\' ] Identifier [ ':' Type { '&' Type } ] [ '=' Type ]          (* type parameter *)
              | Type Identifier [ '=' ConstExpr ]                           (* value parameter, templates only: Int N *)
```

- **Every primary-constructor parameter is a field** (`type Customer(String id, String name)` has
  two). `var` and annotations only refine it (`var String? email = null` is mutable with a default,
  `@final String name` is final). Two things make a parameter **constructor-only**, i.e. not a field:
  the marker `@param` (`type Window(@param Int w, @param Int h) { var Int area = w * h; }`:
  `w` and `h` exist only in the constructor and in the field initializers, which run there), and being
  **forwarded to the superclass constructor** (`type Savings(String id, Int balance, Int rate)
  : Account(id, balance)` has the one field `rate`: `id` and `balance` belong to `Account`, a second
  copy would shadow them). `@param` is the same marker a forwarded parameter gets implicitly.
- A class declaration name may be qualified. `type a.b.C` declares `C` in package `a.b`
  whatever the file's `package` (single-file projects). If `a.b` resolves at binding to a type
  declared in the same compilation unit, it declares a nested member instead. A lint warns on
  qualified names in multi-file projects.
- `type A : B` where `A` has a primary constructor and `B` has a no-arg constructor only: the
  call `B()` is implicit.

### 3.5 Arrays at the declarator

```
DimType     ::= ElemType '[' [ Expr ] ']' { '[' [ Expr ] ']' }
```

`var Long[12] monthly(f);` — a dimension is part of the *declarator's* type, not of a general type.
Rules:

1. `var T[n] x;` ⇒ allocation of length `n`, default-filled.
2. `var T[n][m] x;` ⇒ rectangular; `var T[n][] x;` ⇒ jagged (outer only).
3. With a dimension present, the parenthesised list must have **at most one** argument: a fill
   value of type `T`, or a generator `(Int… idx) -> T` (arity = number of dimensions). More than
   one argument is an error.
4. With no dimension (`var T[] x(1,2,3)`), the parenthesised list is the **elements**.
5. A dimension is only legal on a `var` declarator (variable, field, global); in a parameter, return
   type, type argument, cast or `is` it is an error `HL-E-ARRAY-DIM-NOT-HERE`.
6. `T x[]` (C-style) is not part of the dialect and is rejected with `HL-E-ARRAY-DECLARATOR`: it clashes with the initializer forms `Int[] x(1,2)` and `Int[3] x(0)`.
7. In a template, `var T[N] buf;` with a static `T` that has no default value (a non-null reference
   type) is `HL-E-NO-DEFAULT`; use a nullable `T` or a constructor-filled array.

### 3.6 Roles and contracts — `def role`, `def contract`, `def layers`

These productions are contributed by the **first-party pack `contracts`** and exist only where it is
activated with `def syntax "…hl-contracts#…";` (DECISIONS §12.6). The core grammar has only the
`def <ExtKind>` slot; without the pack `def role …` is an unknown kind and round-trips as a generic
declaration.

```
RoleDecl    ::= 'def' 'role' Identifier '=' RoleExpr ';'
RoleExpr    ::= RoleAnd { 'or' RoleAnd }
RoleAnd     ::= RoleTerm { 'and' RoleTerm }
RoleTerm    ::= 'not' RoleTerm | '(' RoleExpr ')' | RoleName | Selector
Selector    ::= Annotation                                  (* annotated with @name *)
              | 'in' StringLit                              (* package pattern; '..' any depth, '*' one segment *)
              | 'in' 'module' StringLit                     (* artifact coordinates, glob *)
              | 'extends' Type                              (* transitive subtype; '_' wildcard argument *)
              | 'named' StringLit                           (* simple-name glob *)
ContractDecl::= 'def' 'contract' Identifier '{' { Rule } '}'
Rule        ::= ( RoleExpr RuleBody | SliceRule ) [ 'because' StringLit ] ';'
RuleBody    ::= 'may' 'use' 'only' RoleList
              | 'must' 'not' 'use' ( RoleList | 'dynamic' )
              | 'must' 'be' 'in' StringLit
              | 'must' 'extend' Type
              | 'must' 'be' Annotation
RoleList    ::= RoleName | '(' RoleName // ',' ')'
SliceRule   ::= 'slices' StringLit 'must' 'be' 'acyclic'
LayersDecl  ::= 'def' 'layers' Identifier ( 'strict' | 'relaxed' ) '{' RoleName { '>' RoleName } '}'
```

`or`, `and`, `not`, `may`, `use`, `only`, `must`, `be`, `in`, `module`, `extends`, `named`,
`because`, `slices`, `acyclic`, `strict`, `relaxed` are words only inside these declarations. The
built-in role `Plain` is every class matching none of the contract's named roles. Semantics and
the waiver annotation `@allow(Contract, "reason", until = …)` are in DECISIONS §12.

---

## 4. Types

```
Type        ::= PrimaryType { TypeSuffix }
PrimaryType ::= QualifiedName [ TypeArgs ] | TupleType | FunType
TypeArgs    ::= '<' TypeArg // ',' '>'
TypeArg     ::= Type | WildcardArg | ConstArg
ConstArg    ::= Literal | '(' Expr ')'                      ⟨ compile-time constant for a value parameter; a bare
                                                              name is parsed as a Type and resolved at binding ⟩
WildcardArg ::= '?' [ ':' Type ]                         (* upper bound:  ? : Number *)
              | Type ':' '?'                             (* lower bound:  Number : ? *)
              | '?' ( 'extends' | 'super' ) Type         (* Java alias, only inside type arguments *)
              ⟨ `? extends T` ≡ `? : T`, `? super T` ≡ `T : ?`; DECISIONS §4.1 ⟩
TypeSuffix  ::= '[' ']' | '?' | '!'                       ⟨ T? nullable, T! explicit non-null, plain T per @nullsafety (DECISIONS §7.4); no primitive types ⟩
TupleType   ::= '(' Type // ',' ')'                       (* 2 or more *)
FunType     ::= [ Type '.' ] '(' [ Type // ',' ] ')' '->' Type      (* T.() -> R: lambda with receiver, §6.6 *)
```

`Tuple<Int,Int>` is the library spelling of the same type as `(Int,Int)`.

---

## 5. Disambiguation rules

### 5.1 Declarations are recognised by their head (normative)

At a statement or member start, after optional annotations:

1. `var`, `fun`, `type` or `def` followed by an identifier, a kind word, `(` (tuple target) or `<`
   starts a declaration (§1.2). Anything else is an expression or construct statement.
2. A statement that begins with a type name is an **expression statement**: `Customer(…)` is a
   call, `Customer ana;` is a syntax error with the hint "declare with `var Customer ana;`".
   There is no `Type name` declaration form, hence no speculation at statement start.
3. After `var`, one name group is the variable (`var x = 3`, `=` required); two groups are type then
   name (`var Customer ana(args)`); `var Type name(args) { … }` runs the block as an **initializer
   block** (§6.5).
4. `def` followed by a kind word `op`, `lexicon`, `precedence` or a registered extension kind is a
   definition; `type` followed by an identifier is a type (a class unless a kind annotation precedes it); `type X = T` is an alias.

### 5.2 Generics versus comparison

In expression position, after an identifier, `<` is parsed speculatively as type arguments (the
constructor shorthand `ArrayList<String>()`, casts, class literals). The attempt succeeds only if
the matching `>` is followed by `( ) ] } : ; , . ?`. Otherwise `<` is a relational operator, so a
chain `a < b > c` is a comparison. Declarations never need this: a type after `var`, `fun` or
`type` is always in type position.

### 5.3 Block versus map literal

`{` begins a **block** everywhere; map literals use `[ k : v ]` (§6.7). A lambda body is a block.

### 5.4 Cast versus parenthesised expression

`( Type ) expr` is a cast when `Type` is a primitive, array type, or the token after `)` begins a
unary expression that is not `+` or `-`. Otherwise parentheses group.

### 5.5 Conditions with and without parentheses

`if`, `elseif`, `while`, `switch` take `Cond ::= '(' Expr ')' | Expr`, for statements **and** for the
value-producing forms (`IfExpr`, `SwitchExpr`). *Decided: lenient (DECISIONS 7.7).*

1. **Split rule.** After the head word, the condition is the *longest* `Expr` such that what follows
   parses as the construct's body: a `Block`, a statement (`if a b;`), or, for `IfExpr`, `Expr 'else' Expr`.
   Candidates are tried from the longest condition to the shortest; the first that lets the whole
   construct parse wins. `if a b else c`, `x = if a > 0 10 else 20`, `if a < b {`, `if c {`.
2. **Body starting with an operator-capable token** (`-`, `+`, `(`, `[`, `++`, `--`, `<`): the operator
   is first read as continuing the condition; when that leaves no body (`if x -1 else 2`,
   `if b (3) else 4`) the shorter condition is used. No whitespace rule is involved.
3. **Several valid splits** (`if a - b - c else d`): the longest condition is chosen and warning
   `HL-W-COND-SPLIT` names the split (`cond = a - b`, `body = -c`); add parentheses to choose the other.
   A construct with no valid split reports the error at the longest candidate.
4. A `{` directly after the condition starts the body block: `if f(x) { … }` is `if (f(x)) { … }`, never a
   call with a trailing lambda (§6.3). Write `if (f(x) { … }) {` to force the lambda.
5. `if x if y 1 else 2 else 3` nests without ambiguity: in the value form every `if` needs its `else`.
6. `do … while c;` keeps its trailing condition; C-style `for` accepts `for (i = 0; …)` and
   `for i = 0; i < n; i++ {`; `for x : xs {` is accepted.

---

## 6. Expressions

### 6.1 Precedence and associativity (high → low)

| Level | Operators | Assoc. |
|---|---|---|
| 1 | postfix: `x.y` `x?.y` `x[i]` `x?[i]` `f(a)` `x++` `x--` `x!` | left |
| 2 | prefix: `+ - ! ~ ++ --` , cast `(T) x` | right |
| 3 | `^^` power (`**` is reserved for the scalar product) | right |
| 4 | `* / %` | left |
| 5 | `+ -` | left |
| 6 | `<< >> >>>` | left |
| 7 | range `.. ..< <.. <..<` | non-assoc |
| 8 | relational `< <= > >=` (**chained**), `is`, `!is`, `in`, `!in`, `as` | chain / left |
| 9 | `== != === !==` | left |
| 10 | `&` | left |
| 11 | `^` | left |
| 12 | `\|` | left |
| 13 | `&&` | left |
| 14 | `\|\|` | left |
| 15 | `??` | right |
| 16 | `c ? a : b` | right |
| 17 | assignment `= += -= … ??= ?=` , swap `<=>` [stdlib operator, open] | right |
| 18 | lambda `->` | right |

Consequences that are intentional: `3+1..6` is `(3+1)..6`; `x in 0.1..<0.2` is
`x in (0.1..<0.2)`; `a ?? b ?? c` is `a ?? (b ?? c)`; user-declared operators (D5) join a
**precedence group** (§6.9), and the levels above are the standard groups.

### 6.2 Core

```
Expr        ::= Assignment
Assignment  ::= Ternary [ AssignOp Assignment ]
              | TupleTarget '=' Assignment                 (* (a,b) = (b,a) *)
Ternary     ::= Coalesce [ '?' Expr ':' Ternary ]
Coalesce    ::= LogicalOr [ '??' Coalesce ]
(* levels 14…8 are the usual left-associative binary productions of §6.1 *)
Relational  ::= Range { RelOp Range }                      ⟨ chain: a<b<c ≡ a<b && b<c, middle operands evaluated once ⟩
              | Range ( 'is' | '!is' ) Pattern
              | Range ( 'in' | '!in' ) Range
              | Range 'as' Type
RelOp       ::= '<' | '<=' | '>' | '>='
Range       ::= Shift [ RangeOp [ Shift ] ] [ RangeMod ]
RangeOp     ::= '..' | '..<' | '<..' | '<..<'
RangeMod    ::= 'step' Shift | 'count' Shift                (* stdlib operator words, §1.2 *)
              ⟨ `1..9 step 2` is [1,3,5,7,9]; `1..9 count 3` is 3 evenly spaced values [1,5,9],
                both ends included. A missing end is allowed only inside `[ ]` (§6.8) ⟩
```

### 6.3 Postfix, primary

```
Postfix     ::= Primary { '.' Identifier [ CallArgs ] | '?.' Identifier [ CallArgs ]
                        | '.#' ( Identifier | '(' Expr ')' ) [ CallArgs ]      (* dynamic member, §12.3 *)
                        | '[' IndexExpr // ',' ']' | '?[' IndexExpr ']'
                        | CallArgs | '++' | '--' | '!' }
CallArgs    ::= '(' [ Argument // ',' ] ')' [ LambdaTail ]
Argument    ::= [ Identifier '=' ] Expr                     (* named argument *)
IndexExpr   ::= Expr | Slice | Predicate
Slice       ::= [ Expr ] RangeOp [ Expr ]                   ⟨ §6.8 ⟩
Predicate   ::= Lambda
Primary     ::= Literal | Identifier | 'this' | 'super' | QualifiedName '.class'
              | '(' Expr ')' | TupleLit | ListLit | MapLit | ArrayLit
              | Lambda | MethodRef | IfExpr | SwitchExpr | TryExpr | ConstructCall
ConstructCall ::= Type '(' [ Argument // ',' ] ')' [ '{' { Statement } '}' ]
              ⟨ call-style construction: constructors and imported factories, SPEC §12.8; the block is an
                initializer block, §6.5 ⟩
```

`a.b(c)` is `((a.b)(c))`; `a?.b.c` short-circuits the whole tail when `a` is null.

### 6.4 Collections and tuples

```
TupleLit    ::= '(' Expr ',' Expr // ',' ')'               (* at least two elements *)
ListLit     ::= '[' [ Expr // ',' ] [ ',' ] ']'
MapLit      ::= '[' MapEntry // ',' ']' | '[' ':' ']'
MapEntry    ::= Expr ':' Expr
MatrixLit   ::= '[' ListLit-elements { ';' ListLit-elements } ']'     (* TSON/matrix extension *)
ArrayLit    ::= ListLit  ⟨ typed by the declared array type ⟩
Generator   ::= '(' 'for' Pattern ':' Expr [ 'if' Expr ] ')' Expr … [open]
```

### 6.5 `new` and construction blocks

```
NewExpr     ::= 'new' Type '(' [ Argument // ',' ] ')' [ ClassBody ]
CtorCall    ::= Identifier [ TypeArgs ] '(' [ Argument // ',' ] ')' [ ClassBody ]   (* call-style construction; TypeArgs only for a generic class *)
```

`Repo<Customer>()` builds a generic class with explicit type arguments.
`var r = Repo<String>();` is `var Repo<String> r = Repo();`: the arguments are the declaration's
type, and in any other position (an argument, a field initializer) they are inferred from the
target. Template instances (`Repo<Cust>()` of an `@template` class, DECISIONS §8) are a different
mechanism, expanded before parsing.

- `new T(args)` without a body is a legacy alias of `T(args)` (implemented, type arguments included); it is to be removed: `new` is reserved for the anonymous-subclass form (SPEC §12.8). `T(args)` / `T name(args)` selects among constructors and imported `@factory` functions, the factory winning (SPEC §12.8).
- `new T(args) { members }` (anonymous class) is specified but **not implemented**: the compiler answers `HL-E-ANON-CLASS`.
- `new T(args) { members }` is the **anonymous-subclass** form, exactly as in Java.
- `T(args) { statements }` (no `new`) is an **initializer block**: construct, then run the block
  with the new object as implicit receiver (`var Employee e("x") { name = "John"; start = now(); }`),
  and the expression's value is the object. It is a trailing lambda `T.() -> void` applied to the
  construction (§6.3, §6.6), not a class body; on an interface it is an error ("use `new`").

### 6.6 Lambdas and method references

```
Lambda      ::= LambdaParams '->' LambdaBody
LambdaParams::= Identifier | '(' [ LambdaParam // ',' ] ')'
LambdaParam ::= [ Type ] Identifier
LambdaBody  ::= Expr | Block
MethodRef   ::= ( Type | Primary ) '::' ( Identifier | 'new' )
LambdaTail  ::= '{' [ LambdaParams '->' ] { Statement } '}'
              ⟨ trailing lambda, only after a call or construction, never in an unparenthesised
                condition (§5.5). With no declared parameters and a callee that expects exactly one,
                the parameter is the implicit name `it`. If the callee parameter has type
                `T.() -> R` the block runs with an implicit receiver `this : T` (builder/DSL form,
                `html { body { p("x") } }`) ⟩
```

### 6.7 Strings

`StringLit`, `TextBlock`, `PrefixedLit` as §1.3. `"a" * 3` is the stdlib `String.*(int)` operator.

### 6.8 Index placeholder and open ranges

- Inside `[ … ]` of an index or slice, a lone `$` is the length of the innermost indexed
  dimension: `s[0..<$]`, `s[$-1]`, `s[($/2+1)..$]`. Outside an index it is a lexical error.
  `$name` is still an ordinary identifier and `$"…"` still a prefixed literal.
- Open ranges: `a[2..]` (to the end), `a[..5]`, `a[..]`; there is **no** `?` placeholder (it
  collided with `?[` and the ternary). A negative literal index has no special meaning
  (`a[-1]` is out of bounds, as Java); write `a[$-1]`.
- A predicate selector is a lambda: `arr[(i) -> i % 2 == 0] = …`.

### 6.9 Operator declarations and precedence groups

Precedence is decided at **parse time by operator spelling and the active grammar** (INV-2),
never by operand types: a type-dependent tree shape would make parsing depend on type checking
and break lossless tooling. Operand types decide only *which overload* an operator selects and
which conversions it applies (SPEC §13: exact, subtype, declared conversion, with cost class), so
`2 * matrix` works through a declared `implicit` conversion without re-parsing.

```
PrecedenceGroup ::= 'precedence' Identifier '{' { GroupRel | GroupAssoc } '}'      (* sketch *)
GroupRel        ::= ( 'higherThan' | 'lowerThan' ) Identifier ';'
GroupAssoc      ::= 'assoc' ( 'left' | 'right' | 'none' ) ';'
OperatorDecl    ::= 'operator' OpSymbol 'in' Identifier ';'
```

An extension may define new groups relative to existing ones, assign operators to them, or
re-assign an existing operator for a file/module scope. Two packs that give the same symbol
different groups in the same scope are a diagnostic (SPEC §8.3). To let a symbol behave
differently per type domain, declare different symbols (`*` matrix product, `.*` element-wise).

---

## 7. Patterns (for `is`, `case`, destructuring)

```
Pattern     ::= TypePattern | ValuePattern | TuplePattern | RangePattern | RegexPattern | 'null' | '_'
TypePattern ::= 'is' Type [ Identifier ]                    (* case is String s ->  — the `is` makes it syntactic, no name resolution needed *)
              ⟨ a pattern without `is` is a value pattern (constant, enum constant, literal, range); `case Customer c ->` (Java style) is rejected with the hint "write `case is Customer c`" ⟩
ValuePattern::= Literal | QualifiedName                    (* constant or enum constant *)
TuplePattern::= '(' Pattern // ',' ')'
RangePattern::= Range
RegexPattern::= PrefixedLit                                (* p"[0-9]+" *)
```

After `is`/`!is` the type pattern may bind a variable that is in scope in the true branch
(`if (a is String s) …`); flow rules follow Java.

---

## 8. Statements

```
Statement   ::= Block | CompileTimeStmt | VarDecl | ExprStmt | IfStmt | WhileStmt | DoStmt | ForStmt
              | SwitchStmt | TryStmt | ReturnStmt | BreakStmt | ContinueStmt
              | ThrowStmt | LabeledStmt | FunDecl | TypeDecl | DefDecl | ';'
Block       ::= '{' { Statement } '}'
CompileTimeStmt ::= '\' ( IfStmt | ForStmt )             ⟨ templates only, evaluated at instantiation, DECISIONS §8.5/§8.8; also legal as a class member to generate members ⟩
ExprStmt    ::= Expr ';'                                   ⟨ must be call, assignment, ++/--, construct ⟩
```

### 8.1 Conditionals and loops

```
Cond        ::= '(' Expr ')' | Expr                         ⟨ §5.5 ⟩
IfStmt      ::= 'if' Cond Body { 'elseif' Cond Body } [ 'else' Body ]
              | 'if' Cond Body 'else' 'if' …                (* the Java chain, same meaning *)
IfExpr      ::= 'if' Cond Expr 'else' Expr                  (* value-producing form; §5.5 split rule *)
Body        ::= Block | Statement
WhileStmt   ::= 'while' Cond Body
DoStmt      ::= 'do' Body 'while' '(' Expr ')' ';'
ForStmt     ::= 'for' '(' ForHead ')' Body
ForHead     ::= [ ForInit ] ';' [ Expr ] ';' [ ForUpdate ]          (* C-style *)
              | ForTarget ':' Expr                                  (* for (x : xs) *)
              | IterSpec // ',' [ ';' Expr ]                        (* for (i:1..2, j:4..3; i<j) [open] *)
ForTarget   ::= [ Type | 'var' ] Identifier | '(' ForTarget // ',' ')'
IterSpec    ::= ForTarget ':' Expr
ForInit     ::= 'var' Declarator // ',' | Expr // ','
ForUpdate   ::= Expr // ','
```

Parentheses around a condition are optional (§5.5).

A parameter list may end with a variable-arity parameter, `Type... name` (`fun Int sum(Int... xs)`); inside the body it is an array, a call passes any number of arguments (zero included) or one array.

A typed `ForTarget` (`for (String p : items)`) declares the **element** type: the target takes
the declared type and the expression after `:` is the collection (or iterator, range, map). It is
the same loop as `for (p : items)` with the element type written out (and converted to when the
collection's own element type is wider).

### 8.2 Switch

```
SwitchStmt  ::= 'switch' [ '(' SwitchSubject ')' ] '{' { Clause } [ DefaultClause ] '}'
SwitchExpr  ::= SwitchStmt                                   ⟨ every path yields a value ⟩
SwitchSubject ::= Expr | Identifier '=' Expr                 (* switch (y = x*2) *)
Clause      ::= 'case' CaseLabel // ',' [ 'if' Expr ] ( ':' { Statement } | '->' ( Expr ';' | Block | ThrowStmt ) )
CaseLabel   ::= Pattern | Expr | Range
DefaultClause ::= 'default' ( ':' { Statement } | '->' ( Expr ';' | Block | ThrowStmt ) )
GuardClause ::= 'if' Expr ( ':' | '->' ) …                  (* only in a subject-less switch [open] *)
```

- `case 2, 3+1..6, 10:` lists alternatives. `|` is **not** a separator.
- **No clause falls through**, in either form (decided, differs from Java): `case X:` and `case X ->` both end at the end of their body. `break` is not required and stays allowed. Several values sharing a body are written `case A, B:`; a `case X:` with an empty body is `HL-E-FALLTHROUGH` (it would be a Java fall-through). A switch may use only one of the two
  forms.
- All alternatives of one clause must bind the same variables or none.

### 8.3 Exceptions

```
TryStmt     ::= 'try' [ '(' Resource // ';' ')' ] Block { CatchClause } [ 'finally' Block ]
TryExpr     ::= 'try' [ '(' Resource // ';' ')' ] Expr { CatchClause } [ 'finally' … ]   (* value-producing *)
Resource    ::= [ Type ] Identifier '=' Expr | Expr
CatchClause ::= 'catch' [ '(' CatchType Identifier ')' ] ( Block | Expr )
CatchType   ::= Type { '|' Type }                              (* multi-catch keeps Java's '|' *)
ThrowStmt   ::= 'throw' Expr ';'
```

`try expr` with no `catch` is the conversion form (`var Int x = try Int(s)`) and has the semantics of an
Optional-like failure that must be handled by an enclosing construct [open].

### 8.4 Jumps

```
ReturnStmt  ::= 'return' [ Expr ] ';'
BreakStmt   ::= 'break' [ Identifier ] ';'
ContinueStmt::= 'continue' [ Identifier ] ';'
LabeledStmt ::= Identifier ':' Statement          (* as Java: `break label` leaves any labeled statement *)
```

---

## 9. CST roles (SPEC §10.2) assigned by this grammar

| Role | Produced by |
|---|---|
| declaration-name | `Identifier` in `ClassDecl`, `FunName`, `Declarator`, `TypeParam`, `EnumConst`, `CtorParam`, `Param`, `ForTarget`, `TypePattern` |
| type-name | `QualifiedName` inside `Type` |
| reference | `Identifier` in `Primary` and `Postfix` |
| construct token | leading `if/while/for/switch/try/type/fun/var` |
| clause keyword | `elseif`, `else`, `case`, `default`, `catch`, `finally`, `throws` |
| operator | every token of §1.4 |
| delimiter | `( ) [ ] { } , ; :` |
| literal | §1.3 |
| opaque | anything the active grammar does not accept (kept byte-exact, INV-4) |

---

## 10. Lowering notes for the standard prelude

All of these lower to kernel IR forms, not to Java source patterns: chained comparison (single
evaluation temporaries), `?.`/`?[`/`??` (null-test branch), tuple assignment (simultaneous
evaluation), range and slice operators (calls on `Range` and `Sliceable`), `ConstructCall`
(factory plan, SPEC §14), array declarators (allocation + fill/generator loop).

---

## 11. Status of open items

Decided in round 2 (see `HL-DIALECT-V1-DECISIONS.md` §7): contextual words, `type` aliases,
`T?`/`T!` (model below), range `step`/`count`, `$` placeholder and open ranges, optional
condition parentheses, trailing and receiver lambdas, qualified class names and initializer
blocks, precedence groups, interpolation, labels on any statement, `===`/`!==`, dynamic `.#`,
initializer blocks.

Still open:

0. Constructs defined by libraries (SPEC §9.6–9.8, DECISIONS §13): `ForExpr`, `yield`, `by`, quantifier binders, clause declarations for user constructs; their conflicts with this grammar are listed in SPEC §9.8.
1. Nullability: platform types for Java, per-file strictness pragma (`off`/`warn`/`on`), no primitives (`Int?` / `Int!`; lowercase Java names are rejected with `HL-E-PRIMITIVE`) — decided, DECISIONS §7.4; pragma is `@nullsafety off|warn|on;` (§2.1), default `warn`.
2. ~~`==` semantics~~ — decided: `==` is null-safe `Object.equals`, `===` is strict (identity). Remaining detail: `===` on primitives (see DECISIONS §7.12).
3. Receiver lambdas `T.() -> R` and the implicit name `it`: confirm.
4. Dynamic `.#` spelling and the `dynamic` type: confirm.
5. Surface syntax of precedence groups (§6.9 is a sketch).
6. Subject-less switch with guard clauses (DECISIONS §4.6).
7. `@const` on arrays: static-only enforcement (§3) acceptable?
8. Format specifiers in interpolation (none in v1).
