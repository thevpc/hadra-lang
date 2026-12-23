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

The kernel has **no** keywords. The standard prelude reserves, in *contextual* positions only:

```
declarations : package import class interface enum fun var init static
control      : if elseif else while do for switch case default try catch finally
               return break continue throw
operators    : is in as
literals     : true false null this super
```

Contextual rules (decided):

- `is`, `!is`, `in`, `!in`, `as`, `step`, `count` are **operator words**, not keywords: an
  identifier with one of these spellings is an operator only in infix position, i.e. right after a
  complete operand; elsewhere it is an ordinary identifier (`var in = 3;` is legal).
- `type` is a **construct head**, not a keyword: `type Name = …;` declares an alias; where the
  shape `type Identifier =` does not match, `type` is an ordinary identifier.
- `var` is a keyword **only** when followed by an identifier or by a tuple target `( … ) =`
  (`var x = 3`, `var (a, b) = f()`); anywhere else it is an identifier.
- `val` does not exist. `final`, `const`, `readonly` are annotations (§3).
- `extends`, `implements`, `instanceof` are not keywords. `new` only appears in the
  anonymous-class form and as a legacy alias (§6.5).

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
= += -= *= /= %= **= <<= >>= >>>= &= |= ^= ??=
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
CompilationUnit ::= { Directive } [ PackageDecl ] { ImportDecl } { Member | Statement }
```

A file may mix members and top-level statements (script mode); initialisation order is textual
for statements and fields, declaration order is irrelevant for names (SPEC §5.4; OD-08 open).

### 2.1 Directives (kernel header, loaded **before** extensions)

```
Directive   ::= '@project' Coordinate ';'
              | '@deps' '{' { Coordinate [ForScope] ';' } '}'
              | '@use' 'syntax' Coordinate ';'
              | '@dialect' ( 'prelude' | 'none' | Coordinate ) ';'
              | '@locale' '(' StringLit ')' ';'                 (* BCP 47 tag; selects the rule table for plural/singular, DECISIONS §8.8 *)
              | '@nullsafety' ( 'off' | 'warn' | 'on' ) ';'     (* default: warn; file scope, or module scope in a project directive *)
Coordinate  ::= StringLit            (* "group:artifact#version" — string, so it is never parsed as syntax *)
ForScope    ::= 'for' Identifier { Identifier }        (* compile | test | optional ... [open] *)
```

### 2.2 Package and imports

```
PackageDecl ::= 'package' QualifiedName ';'
ImportDecl  ::= 'import' QualifiedName [ '.' '*' ] [ 'as' Identifier ] ';'
QualifiedName ::= Identifier { '.' Identifier }
```

`import a.b.Math.*;` imports static members when `a.b.Math` resolves to a class, types when it
resolves to a package. There is no `static` and no `**`.

---

## 3. Declarations

```
Member      ::= { Annotation } MemberBody
MemberBody  ::= TypeDecl | FunDecl | CtorDecl | VarDecl | InitBlock | TypeAlias
CtorDecl    ::= { Modifier } 'init' '(' [ Param // ',' ] ')'
                ( '->' 'this' '(' [ Argument // ',' ] ')' ';' | Block )
InitBlock   ::= { Modifier } Block
              ⟨ with 'static' it is a static initializer, otherwise an instance initializer.
                `static -> stmt` is dropped; bare statements in a class body are an error ⟩

Annotation  ::= '@' QualifiedName [ '(' [ AnnArg // ',' ] ')' ]
              | '@' '(' Identifier { Identifier } ')'      (* grouped: @(private static final) *)
AnnArg      ::= [ Identifier '=' ] Expr
Modifier    ::= (* prelude aliases of annotations *)
                'public' | 'private' | 'protected' | 'static' | 'final' | 'abstract'
              | 'synchronized' | 'volatile' | 'transient' | 'native' | 'const' | 'implicit' | 'override'
```

`override` (alias `@override`; Java's `@Override` is accepted as the same annotation) is optional and, when present, makes it an error if nothing is overridden (`HL-E-NOT-OVERRIDE`).

`Modifier` words may appear wherever an `Annotation` may, in any order, and have the same meaning
as `@word`.

Immutability is a family of annotations; `val` does not exist:

| Annotation | Meaning |
|---|---|
| `@final` (alias `@val`) | the variable/field cannot be re-assigned (Java `final`) |
| `@readonly` | nothing may be mutated **through this reference**; the object may change elsewhere |
| `@const` | deeply immutable: the type must be `@immutable` (or an immutable array/collection view), else `HL-E-NOT-CONST` |
| `@immutable` (on a type) | every instance is deeply immutable |

`@const var x = 3;`, `@final var list = ArrayList();`. The JVM cannot make an array immutable at
run time, so `@const int[]` is enforced statically (no element write through the reference, no
escape to a non-const parameter) and passing it to Java code requires a defensive copy.

**Value classes.** `@value` on a class declares a type without identity; primitives are the
built-in value types, and the language draws no primitive/reference line (§DECISIONS 7.12).

```hl
@value class Point(int x, int y);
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

### 3.1 Types declarations

```
TypeDecl    ::= ClassDecl | InterfaceDecl | EnumDecl | EnumExt
ClassDecl   ::= { Modifier } 'class' QualifiedName [ TypeParams ] [ PrimaryCtor ]
                [ ':' SuperList ] ClassBody
InterfaceDecl::= { Modifier } 'interface' QualifiedName [ TypeParams ] [ ':' SuperList ] ClassBody
EnumDecl    ::= { Modifier } 'enum' Identifier [ PrimaryCtor ] [ ':' SuperList ]
                '{' [ EnumConst // ',' ] [ ',' ] [ ';' { Member } ] '}'
EnumConst   ::= { Annotation } Identifier [ '(' [ Expr // ',' ] ')' ] [ ClassBody ]
EnumExt     ::= { Modifier } 'enum' QualifiedName '+=' '{' [ EnumConst // ',' ] [ ',' ] '}'     (* adds constants to an @open enum, DECISIONS §9.1 *)
SuperList   ::= SuperRef // ','
SuperRef    ::= Type [ '(' [ Expr // ',' ] ')' ]
              ⟨ elements with '(' …')' are the superclass call; a bare Type is resolved by type
                at binding: class ⇒ superclass with no-arg constructor, interface ⇒ interface;
                at most one superclass ⟩
PrimaryCtor ::= '(' [ CtorParam // ',' ] ')'
CtorParam   ::= { Annotation | Modifier } Type Identifier [ '=' Expr ]
ClassBody   ::= '{' { Member } '}' | ';'
TypeParams  ::= '<' TypeParam // ',' '>'
TypeParam   ::= { Annotation } [ '\' ] Identifier [ ':' Type { '&' Type } ] [ '=' Type ]          (* type parameter *)
              | Type Identifier [ '=' ConstExpr ]                           (* value parameter, templates only: Int N *)
TypeAlias   ::= 'type' Identifier [ TypeParams ] '=' Type { '|' Type } ';'      (* `type` is a construct head *)
```

- A class declaration name may be qualified. `class a.b.C` declares `C` in package `a.b`
  whatever the file's `package` (single-file projects). If `a.b` resolves at binding to a type
  declared in the same compilation unit, it declares a nested member instead. A lint warns on
  qualified names in multi-file projects.
- A primary-constructor parameter with a modifier or `val`/`var` becomes a field; otherwise it is a
  constructor-only parameter.
- `class A : B` where `A` has a primary constructor and `B` has none-arg constructor only: the
  call `B()` is implicit.

### 3.2 Functions

```
FunDecl     ::= { Modifier } 'fun' [ TypeParams ] [ Type ] [ Receiver '.' ] FunName
                [ '(' [ Param // ',' ] ')' ] [ ThrowsClause ] FunBody
Receiver    ::= Type                                     (* extension function: fun void String.isBlank() *)
FunName     ::= Identifier | 'operator' OperatorPattern
Param       ::= { Annotation | Modifier } Type [ '...' ] [ Identifier ] [ '=' Expr ]
              ⟨ unnamed parameter binds the implicit name 'value' (single-parameter operators and
                conversions only) ⟩
ThrowsClause::= 'throws' Type // ','
FunBody     ::= '->' Expr ';' | Block | ';'              (* ';' = abstract / interface member *)
OperatorPattern ::= (* e.g.  this '+' Type | Type '*' this | '-' this | this '!' *)
```

- Return type is omitted only with `->` (inferred) or with a block body (⇒ `void`).
- A function without `( … )` is a *property-like* function [open; DECISIONS §1.15 says no, kept
  only for operator patterns].
- `fun` is mandatory: it is what separates a function from a constructor-call variable (§5.1).

### 3.3 Variables

```
VarDecl     ::= { Modifier } ( 'var' | Type ) Declarator // ',' ( ';' | ⟨ omitted when the last declarator's initializer ends in a Block ⟩ )
Declarator  ::= DeclName [ ArrayDims ] [ VarInit ]
              | TupleDeclarator
DeclName    ::= Identifier
ArrayDims   ::= { '[' [ Expr ] ']' }+                      ⟨ only on a declarator, see §3.4 ⟩
VarInit     ::= '=' Initializer
              | '(' [ Argument // ',' ] ')' [ Block ]      (* constructor-call or array-ctor form;
                                                              the block is an initializer block, §6.5 *)
Initializer ::= Expr | ArrayLit
TupleDeclarator ::= '(' TupleTarget // ',' ')' [ '=' Expr ]
TupleTarget ::= Identifier | '(' TupleTarget // ',' ')'
```

Examples (all valid):

```hl
int a, b = 4;
var (f, g) = n();
param p();                       // declaration-site factory (SPEC §9.5)
StringBuilder s("hello");        // single quotes are chars only
```

### 3.4 Arrays at the declarator

```
ArrayVarDecl ::= ElemType '[' [ Expr ] ']' { '[' [ Expr ] ']' } Identifier [ '(' [ Argument // ',' ] ')' ]
```

Rules:

1. `T[n] x;` ⇒ allocation of length `n`, default-filled.
2. `T[n][m] x;` ⇒ rectangular; `T[n][] x;` ⇒ jagged (outer only).
3. With a dimension present, the parenthesised list must have **at most one** argument: a fill
   value of type `T`, or a generator `(int… idx) -> T` (arity = number of dimensions). More than
   one argument is an error.
4. With no dimension (`T[] x(1,2,3)`), the parenthesised list is the **elements**.
5. A dimension is only legal on a declarator (variable, field, global); in a parameter, return
   type, type argument, cast or `instanceof` it is an error `HL-E-ARRAY-DIM-NOT-HERE`.
6. `T x[]` (C-style) is not part of the dialect.

---

## 4. Types

```
Type        ::= PrimaryType { TypeSuffix }
PrimaryType ::= QualifiedName [ TypeArgs ] | TupleType | FunType | 'var'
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

`Tuple<int,int>` is the library spelling of the same type as `(int,int)`.

---

## 5. Disambiguation rules

### 5.1 Declaration versus call (normative)

At a statement or member start:

1. The tokens `Type Identifier` (a type followed by an identifier) always start a declaration.
   A lone `Identifier (` is a call.
2. After `Type Identifier ( … )` the next token decides:
   `;` `,` `=` ⇒ variable with constructor-call initializer; `->` or `{` ⇒ **error** unless the
   declaration began with `fun` (functions need `fun`).
3. `Type name(args) { … }` (no `fun`) is a variable declaration whose block is an **initializer
   block** (§6.5); it is never a function.

### 5.2 Generics versus comparison

After an identifier, `<` is parsed speculatively as type arguments. The attempt succeeds only if
the matching `>` is followed by `( ) ] } : ; , . ?` or by an identifier at a declaration position.
Otherwise `<` is a relational operator. A chain `a < b > c` is therefore a comparison unless it sits
at statement start in a declaration position.

### 5.3 Block versus map literal

`{` begins a **block** everywhere; map literals use `[ k : v ]` (§6.7). A lambda body is a block.

### 5.4 Cast versus parenthesised expression

`( Type ) expr` is a cast when `Type` is a primitive, array type, or the token after `)` begins a
unary expression that is not `+` or `-`. Otherwise parentheses group.

### 5.5 Conditions with and without parentheses

`if`, `elseif`, `while`, `switch` take `Cond ::= '(' Expr ')' | Expr`.

1. After the head word parse a greedy `Expr`. If the next token is `{`, that expression is the
   condition and the block is the body: `if (c) {`, `if c {`, `if a < b {`.
2. The unparenthesised form requires a **block** body. For a statement body (`if (c) x++;`) the
   parentheses are the condition when the matching `)` is followed by a statement start
   (identifier, literal, `++`, `--`, `return`, …) rather than a binary operator, `.`, `[` or `(`.
   `if (c) -x;` therefore reads as `(c) - x` and is rejected with the hint "add braces".
3. A trailing block (§6.3) or initializer block (§6.5) cannot occur at depth 0 of an
   unparenthesised condition: `if f(x) { … }` is `if (f(x)) { … }`, never a call with a trailing
   lambda. Write `if (f(x) { … }) {` to force it.
4. `do … while c;` keeps its trailing condition; C-style `for` accepts both `for (i = 0; …) ` and
   `for i = 0; i < n; i++ {`; `for x : xs {` is accepted.

---

## 6. Expressions

### 6.1 Precedence and associativity (high → low)

| Level | Operators | Assoc. |
|---|---|---|
| 1 | postfix: `x.y` `x?.y` `x[i]` `x?[i]` `f(a)` `x++` `x--` `x!` | left |
| 2 | prefix: `+ - ! ~ ++ --` , cast `(T) x` | right |
| 3 | `**` power | right |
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
| 17 | assignment `= += -= … ??=` , swap `<=>` [stdlib operator, open] | right |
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
              ⟨ shorthand for new Type(…); binding decides call vs construction; the block is an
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
```

- `new T(args)` without a body is a legacy alias of `T(args)`.
- `new T(args) { members }` is the **anonymous-subclass** form, exactly as in Java.
- `T(args) { statements }` (no `new`) is an **initializer block**: construct, then run the block
  with the new object as implicit receiver (`Employee e("x") { name = "John"; start = now(); }`),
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
              | ThrowStmt | LabeledStmt | LocalFun | LocalType | ';'
Block       ::= '{' { Statement } '}'
CompileTimeStmt ::= '\' ( IfStmt | ForStmt )             ⟨ templates only, evaluated at instantiation, DECISIONS §8.5/§8.8; also legal as a class member to generate members ⟩
ExprStmt    ::= Expr ';'                                   ⟨ must be call, assignment, ++/--, construct ⟩
```

### 8.1 Conditionals and loops

```
Cond        ::= '(' Expr ')' | Expr                         ⟨ §5.5 ⟩
IfStmt      ::= 'if' Cond Body { 'elseif' Cond Body } [ 'else' Body ]
              | 'if' Cond Body 'else' 'if' …                (* the Java chain, same meaning *)
IfExpr      ::= 'if' '(' Expr ')' Expr 'else' Expr          (* value-producing form *)
Body        ::= Block | Statement
WhileStmt   ::= 'while' Cond Body
DoStmt      ::= 'do' Body 'while' '(' Expr ')' ';'
ForStmt     ::= 'for' '(' ForHead ')' Body
ForHead     ::= [ ForInit ] ';' [ Expr ] ';' [ ForUpdate ]          (* C-style *)
              | ForTarget ':' Expr                                  (* for (x : xs) *)
              | IterSpec // ',' [ ';' Expr ]                        (* for (i:1..2, j:4..3; i<j) [open] *)
ForTarget   ::= [ Type | 'var' ] Identifier | '(' ForTarget // ',' ')'
IterSpec    ::= ForTarget ':' Expr
ForInit     ::= VarDeclNoSemi | Expr // ','
ForUpdate   ::= Expr // ','
```

Parentheses around a condition are optional when the body is a block (§5.5).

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
- `case X:` falls through (Java); `case X ->` never does. A switch may use only one of the two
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

`try expr` with no `catch` is the conversion form (`int x = try int(s)`) and has the semantics of an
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
| construct token | leading `if/while/for/switch/try/class/fun/var/val` |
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

1. Nullability: platform types for Java, per-file strictness pragma (`off`/`warn`/`on`), no primitives (`Int?` / `Int!`; lowercase Java names as legacy aliases) — decided, DECISIONS §7.4; pragma is `@nullsafety off|warn|on;` (§2.1), default `warn`.
2. ~~`==` semantics~~ — decided: `==` is null-safe `Object.equals`, `===` is strict (identity). Remaining detail: `===` on primitives (see DECISIONS §7.12).
3. Receiver lambdas `T.() -> R` and the implicit name `it`: confirm.
4. Dynamic `.#` spelling and the `dynamic` type: confirm.
5. Surface syntax of precedence groups (§6.9 is a sketch).
6. Subject-less switch with guard clauses (DECISIONS §4.6).
7. `@const` on arrays: static-only enforcement (§3) acceptable?
8. Format specifiers in interpolation (none in v1).
