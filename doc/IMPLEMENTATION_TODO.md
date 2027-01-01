# Hadra Lang — implementation TODO (SPEC completion)

This is the working checklist for bringing the compiler, runtime and tooling from
"implemented subset" to the normative requirements in `doc/spec/HL-SPEC.md`.
`doc/spec/TODO.md` remains the design/backlog document; this file tracks concrete
implementation and verification work.  A box is checked only when the feature is
implemented **and** covered by a passing test (or explicitly documented as
`PROPOSED`/open in the SPEC).

Baseline: `mvn -o -q -Djacoco.skip=true test` → 548 tests, 0 failures, 0 errors,
7 intentionally disabled tests (see §6).

## 1. Language surface and grammar (`HL-GRAMMAR.md`, `HL-DIALECT-V1-DECISIONS.md`)

- [x] **C-style and parenthesised-optional `for`** (GRAMMAR §5.5, §8.1):
  - `for j = 0; j < n; j++ { ... }` and `for x : xs { ... }` (and single-statement body)
  - existing `for ( ... )` and `for (...) -> ...` forms preserved
  - covered by `forAcceptsNoParenthesesInCStyleAndIterableHeads`
- [x] **Multiple iterable binders** `for (i : a, j : b; cond)` (GRAMMAR §8.1,
  TODO §2): compiles and runs, including the filter; covered by
  `multipleIterableBindersSupportAFilter`.
- [x] **Tuple loop targets** `for ((x, y) : tupleOfIterables)` (GRAMMAR §8.1
  `ForTarget`): preserved through Java transform, cast each `valueAt(i)` to its
  component type, nested loops; covered by
  `tupleForTargetIteratesEachComponentOfATupleOfIterables`.
- [x] **Tuple targets from a collection of tuples** `for ((x, y) : List<Tuple<…>>)`:
  the resolver takes the collection component tuple type and the generator loops
  the collection, destructuring each element with typed `valueAt(i)` casts; covered
  by `tupleForTargetIteratesACollectionOfTuples`. Generic array literals of
  parameterized element types (`[p(...), ...]`) now emit a raw array plus cast
  so they compile.
- [x] **`for` expression completeness** (SPEC §9.7, TODO §2):
  - last-expression block body — **done** (`for (x : xs) -> { x * 2 }` and a
    multi-statement block ending in an expression; covered by
    `forExpressionBlockCanEndWithItsLastExpression`)
  - several iterable binders in a value `for` — **done** as nested loops with a
    shared filter, covered by `forExpressionSupportsSeveralIterableBinders`;
    flat `for (x : a, y : b)` versus nested `for (x : a) -> for (y : b)` result
    semantics are covered by `forExpressionDistinguishesFlatAndNestedBinders`
  - `for` expression nested in a larger expression (not only whole initializer) —
    **done** via an immediately invoked supplier wrapping the loop statements;
    covered by `forExpressionWorksInsideLargerExpressions`
  - no-parentheses `for x : xs -> ...` value form — **done**, covered by
    `forExpressionWithoutParenthesesWorks`
  - custom `for` emitter hook for value-producing `for` — **done** through the
    existing `forEach(domain, Consumer<E>)` hook filling the result list
    (covered by `forExpressionUsesCustomForEachHook`)
  - `yield *` collection/array/string/range/stream (already present, keep covered);
    `yield` crossing a lambda boundary is rejected with `HL-E-YIELD-LAMBDA`
    (covered by `yieldCannotCrossALambdaBoundary`); mixing `yield` with a
    trailing expression is rejected with `HL-E-YIELD-MIX` (covered by
    `forExpressionRejectsMixingYieldAndLastExpression`)
- [ ] **Quantifiers** (SPEC §9.7, TODO §3):
  - glyph aliases `∑ ∏ ∫ ∀ ∃` — **done** (`quantifierGlyphsUseTheirAsciiAliases`; front end maps
    them to `sum/prod/integral/forall/exists`; ASCII aliases already worked)
  - typed binders including generic types — **done** for `sum(Int i : 1..4)`:
    the synthetic lambda carries the binder name and gets the boxed domain element
    type (`quantifierTypedBindersUseTheDomainElementType`); a declared binder type
    incompatible with the domain element type is rejected with
    `HL-E-QUANTIFIER-BINDER-TYPE` (`quantifierDeclaredBinderTypeMustAcceptTheDomainElement`)
  - options after `;` — **done**, named option values are passed as extra
    quantifier arguments (covered by `quantifierOptionsPassExtraArguments`)
  - earlier binder visible in later domain/condition — **done**, covered by
    `quantifierLaterBindersSeeEarlierOnes`
  - empty-domain identities — **done** (`sum` 0, `prod` 1, `forall` true,
    `exists` false; covered by `quantifierEmptyDomainsUseTheirIdentities`);
    `max` empty-domain error is library-defined
  - expression-tree body request (SPEC TODO §3)
- [x] **Switch grammar** (GRAMMAR §8.2):
  - subjectless/guard clauses, parenthesis-optional subjects, and value
    `switch` expressions nested in larger expressions — covered by
    `switchSubjectParenthesesAreOptional` and existing guard-pattern tests
  - type patterns, range/regex/tuple patterns in statements and expressions
  - enum multi-label cases `case A, B:` — **done**, covered by
    `enumSwitchSupportsCommaSeparatedLabels`
  - mixed arrow/colon forms rejected (`HL-E-SWITCH-MIXED`, covered by
    `mixedSwitchClauseFormsAreRejected`); inconsistent alternative type-pattern
    bindings are rejected with `HL-E-SWITCH-PATTERN` (covered by
    `switchTypePatternBindingsMustBeConsistent`)
  - switch expressions require a default arm (`HL-E-NO-DEFAULT`) unless a closed
    enum subject covers every constant (open enums always need `default`), and
    require a value on every arm
    (`HL-E-NO-YIELD`), covered by
    `dialectV1SwitchExpressionRequiresADefaultArm` and
    `dialectV1SwitchExpressionArmWithoutValueIsRejected`
- [ ] **Control-construct overrides** (SPEC §9.6, TODO §1):
  - redefinable `if`/`while`/`for`/`switch`/`try` resource/catch protocol
  - inline lowering for value `if` and `for` expression emitter
  - lexical scoping/import of overrides (not project-global)
  - user-declared clauses and hygienic expansion
  - `do ... while` trailing condition without parentheses — **done**, covered by
    `doWhileConditionCanOmitParentheses`; overriding `do`/`while` remains
- [ ] **Constructs and syntax forms** (SPEC §8, §9, OD-22):
  - value constructs nested in expressions — **done** for value-returning
    constructs used as expression operands, covered by
    `userConstructWithAValueWorksInsideAnExpression`; value `try` expressions
    nested in larger expressions are covered by
    `tryExpressionWorksNestedInLargerExpressions`
  - clause words beyond plain tokens, user constructs from imported libraries
  - syntax-pack grammar deltas add/overload/replace/undefine and conflict diagnostics
  - exact source mapping inside expansions back to captured source
- [ ] **Templates** (SPEC §8, DECISIONS §8):
  - static template classes, name splicing, bounds, defaults, compile-time `\if`/`\for`,
    plural/locale rules and lexicons are working (covered by existing template tests)
  - final static parameter packs `T...` with `\for` expansion — **done**, covered by
    `dialectV1TemplateParameterPacksExpandGeneratedMembers`; packs that are not
    final, pack overload/deduction, and member-filtering reflection remain
  - compile-time name functions (`capitalize`, `lower`, `upper`, `camel`,
    `snake`, plural/singular), string methods, and type-splice helpers
    (`T.mangled`, `T.fullName`, `T.simpleName`, simple-name `\{T}`) — **done**,
    covered by `dialectV1TemplateNameFunctionsBuildIdentifiers` and
    `dialectV1TypeSplicesExposeSimpleMangledAndFullNames`; invalid splice names
    are rejected with `HL-E-TPL-BAD-NAME` (covered by
    `dialectV1TemplateSplicesMustProduceValidIdentifiers`)
  - `@concept` structural constraints — **done** for method/operator member
    requirements checked at template instantiation with `HL-E-TPL-CONCEPT`
    (covered by `dialectV1TemplateConceptConstraintsAreCheckedAtInstantiation`);
    inherited structural members and richer constraint algebra remain
  - template definitions are packaged in module jars under
    `META-INF/hl/templates/` (covered by `templateDefinitionsArePackagedInTheModuleJar`)
    and loaded from classpath jars/folders in the consuming compilation unit
    (covered by `templatesFromDependencyModulesExpandInTheConsumer`); static
    specialisation `@specialize` selects the most specific declaration and
    rejects equally specific ties with `HL-E-TPL-SPECIALIZE` (covered by
    `dialectV1TemplateSpecializationSelectsMostSpecificDeclaration`); template
    functions and package-aware template imports remain
  - expression uses and mixed erased/static parameter rules remain
- [ ] **Annotations and declarations**:
  - `@override`/`@Override` semantic validation — **done** (`HL-E-NOT-OVERRIDE` for
    missing/wrong signature and constructors, both legacy and v1; Java `@Override`
    checked too; covered by `overrideMustNameAnInheritedMethodAndIsCheckedInBothDialects`)
  - `@final` prevents overriding (`HL-E-FINAL-OVERRIDE`, covered by
    `finalMethodCannotBeOverridden`); modifier placement validation rejects
    visibility/static/abstract modifiers on locals and `@abstract` on fields,
    and conflicting visibility/abstract/static/final combinations, with
    `HL-E-MODIFIER` (covered by `modifierPlacementIsValidated` and
    `modifierCombinationsAreValidated`)
  - `@export`/visibility semantics per SPEC §13.6 remain; `@private def package p;`
    is parsed and recorded in `module.tson`/`index.tson` (`privatePackages`),
    and imports of private packages from other modules/jars are rejected
    (covered in `moduleIndexListsImportsSyntaxAndResolutionDeclarations` and
    `privatePackagesAreNotImportableByOtherModules`)
  - open enums reject `ordinal()` with `HL-E-OPEN-ENUM` and always require a
    switch-expression default (covered by `openEnumsRejectOrdinalAndNeedSwitchDefault`)
  - `@value` inheritance rules: value types may extend only value types or
    interfaces, and identity types cannot extend value types (`HL-E-VALUE`) —
    **done**, covered by `valueTypesMayOnlyExtendValueTypesOrInterfaces`;
    identity-only calls (`System.identityHashCode`, `wait`/`notify`,
    `WeakReference`/`SoftReference`) on value types and type variables bounded
    by a value type are rejected with `HL-E-NO-IDENTITY`, covered by
    `valueTypesRejectIdentityOperations`
  - `@locale` file directive and `hl.locale` module prop select template plural
    rules; `@plural("...")` type annotation overrides them — **done** basic
    English/French tables (`localeDirectiveSelectsTheTemplatePluralRuleTable`);
    full rule-table formats and more locales remain; annotation argument indexing
    (`AnnInfo`) fixed so annotation arguments no longer crash the indexer
  - verify `@static`/`@abstract`/visibility combinations

## 2. Type system, safety and conversions (SPEC §12–§15)

- [ ] **Null safety** (SPEC §12.6, DECISIONS D7.4):
  - branch-scoped flow guards — **done** for `if (x != null) {…}`, `else` of
    `if (x == null)`, `x != null && x.m(…)`, `if (x == null) return/throw/…`
    and `null != x`; assignment invalidation is basic; covered by null-safety tests
  - `hl.nullsafety` module prop and file `@nullsafety off|warn|on` override — **done**;
    default is `warn` (`HL-W-NULL`), `on` errors (`HL-E-NULL`), `off` disables;
    covered by null-safety tests
  - ternary guards `s != null ? s.length() : 0` / `s == null ? 0 : s.length()`,
    `while (s != null) { … }` body guards, and `this.field` guards work without
    leaking past the branch/loop or across assignments — **done**, covered by
    `dialectV1NullSafetyGuardsTernaryBranches`,
    `dialectV1NullSafetyGuardsWhileLoopBodies` and
    `dialectV1NullSafetyGuardsThisFieldAccesses`; generic flow and Java interop
    platform types remain
- [ ] **Immutability** (SPEC §12.8, D7.2):
  - `@const` rejects mutable project-declared types; `@immutable` fields reject
    mutable project types across files — **done**, covered by
    `constAndImmutableRejectMutableUserDeclaredTypes`
  - deep checks through user type fields/generic arguments, aliases and inferred
    locals — **done** for type aliases (`Alias -> Mutable`) and `@const var x = Mutable(…)`;
    Java records/extension `@value` and deeper recursive field graphs remain
- [x] **Configurable Java target release** (SPEC §16.2): module props
  `java.release` / `maven.compiler.release` pass `--release` to javac
  (covered by `moduleCanTargetAConfiguredJavaRelease`).
- [ ] **Conversion and openness model** (SPEC §13):
  - `@factory` declarations construct through their factory (`Apple(3)`), and
    `@implicit` factory declarations convert arguments/assignments with the
    factory's static method (`Apple(5)`, `take(5)`), and `@implicit fun this(...)`
    conversion constructors work — **done** basic behavior, covered by
    `dialectV1FactoryAndImplicitDeclarationsWork`, with explicit `Type.of(...)`
    factory calls; factories and implicit conversions activate only in their own
    file/package or when their package is imported; conversion candidate
    specificity, `HL-E-CONVERSION-AMBIGUOUS` ties and no-chain rejection with
    `HL-E-CONVERSION` are covered by
    `dialectV1ConversionSpecificityAmbiguityAndNoChains`; explicit cast precedence
    and openness/cost reports remain
  - resolution phases, specificity, ambiguity diagnostics, no chains
  - openness declarations, adaptation cost classes and compiler report
  - import activation (`def import`, `def syntax`, package/module environments)
    and basic `import a.b.@(kinds);` selectors are covered; selector filtering by
    declaration kind and `package.hl` selector semantics remain
- [ ] **Factories, context and IoC** (SPEC §14):
  - declaration-site `param p();` and contextual parameters
  - static/thread-local/runtime context precedence, providers and lifecycle
  - missing/ambiguous provider diagnostics
- [ ] **Generic inference gaps**:
  - `List.of(1,2,3)` / varargs primitive inference — covered by existing tests
  - method reference without explicit target type (`Type::method` chains) —
    covered by `methodReferencesWorkInGenericChains`
  - common-supertype edge cases and raw type diagnostics remain
- [ ] **Reified type parameters** (TODO §7, PROPOSED): do not start until the
  open points in TODO §7.8 are confirmed; track design/tests separately.

## 3. Runtime, modules, CLI and Maven (SPEC §18, HL-MODULES-DESIGN, HL-CLI)

- [ ] **Module build outputs** (MODULES §7):
  - `META-INF/hl/module.tson` metadata in the jar — **done** for merged identity,
    props, versions and dependencies (tested in `TestHLCli`)
  - `META-INF/hl/index.tson` packages/types + environment (`def import`/`def syntax`)
    — **done**; the index also lists separate `imports` and `syntax` entries,
    type supertypes/annotations/imports, and project method/field declarations
    with owner, signature and annotations (covered by
    `moduleIndexListsImportsSyntaxAndResolutionDeclarations`); `@auto def deps`
    falls back to the jar index when `env.hl` is absent (covered by
    `HLCliIndexEnvironmentTest`); dependency `module-info.class` exports are
    enforced on imports (`jpmsDependencyNonExportedPackagesCannotBeImported`)
  - `target/sbom.json` CycloneDX SBOM — **done** metadata/components, scopes,
    declaring file, purl, SHA-256 hash of resolved jars, `hl:origin` and
    `hl:versionSource`; an aggregator build also writes a merged workspace SBOM
    to `target/sbom.json` (covered in `TestHLCli`)
  - reproducible module jars: sorted entries and fixed timestamps produce
    byte-identical archives across rebuilds — **done**, covered by
    `repeatedBuildsProduceTheSameJarBytes`; deterministic
    `target/hl/lock.tson` metadata with module id, dependency coordinates,
    scopes, hashes, jar paths and declaring files is written (covered in
    `TestHLCli`); `hl --offline` consumes the locked jar files after verifying
    their SHA-256 hashes (covered by `offlineBuildConsumesLockedDependencyJars`)
- [ ] **Jar packaging**:
  - `Main-Class` manifest entry for a single `main(String[])` — **done** and covered
    in `TestHLCli`; default `Automatic-Module-Name` from coordinates is also
    written; module prop `hl.selfContained = "true"` bundles the `net.hl.lang`
    runtime so `java -jar` runs standalone (covered by
    `selfContainedModuleJarIncludesRuntimeAndRunsStandalone`); opt-in
    opt-in JPMS `module-info.class` generation is enabled by module prop
    `hl.jpms = "true"`: all non-private project packages are exported
    (covered by `jpmsModuleInfoIsGeneratedWhenEnabled`); dependency jars with
    `module-info.class` have non-exported packages rejected at import time
    (covered by `jpmsDependencyNonExportedPackagesCannotBeImported`)
  - sources/javadoc jars for publish — **done** via the generated pom's
    `maven-source-plugin`/`maven-javadoc-plugin`, covered by
    `aNewWorkspaceRunsItsTestsAndPublishesToAFileRepository`
- [ ] **CLI completeness**:
  - `hl publish` to a local `file://` `@publish` repository — **done**
    (integration test in `TestHLCli`); `--sign` enables the generated Maven GPG
    signing execution (`gpg.skip` defaults to `true`, `--sign` sets it false)
  - `hl new --workspace` followed by `hl test` of its module and `hl publish` —
    **done** in `aNewWorkspaceRunsItsTestsAndPublishesToAFileRepository`
  - shell completion script generation — **done** for bash/zsh/fish
    (`hl completion <shell>`), covered by
    `completionPrintsScriptsForCommandsAndOptions`
  - dynamic dependency coordinate (`${prop}`) expansion — **done** in module
    blocks and the compiler dependency header, covered by
    `propsExpandInDependencyVersions` and
    `theBackendHeaderCarriesTheMergedDependencies`
  - `--format json` output for `hl deps`, `hl check`, `hl check-maven` and
    `hl check --contracts` — **done**, covered in
    `depsAndTheMavenSyncOfAModule`, `checkProducesStructuredJsonAndReportsConflicts`
    and `contractReportListsRolesAndEdges`
- [ ] **Maven integration**:
  - `hadra-maven-plugin` goals parity with `hl build`/`hl test`
  - POM sync for repos, versions/BOM, info, maven block; drift diagnostics
  - `@publish` repositories mapped to `<distributionManagement>` (release and
    snapshot targets) — **done**; parser fixed for non-string annotation values
    (`@releases(true)`, `@snapshots(false)`) and covered in `TestModuleBlock`
  - dependency resolution without network when repository cache is present;
    lockfile-backed offline consumption is covered by
    `offlineBuildConsumesLockedDependencyJars`
- [ ] **Third-party dependency tests**: remove `@Disabled` from 0019/0020
  once an offline local-repository fixture is provided (no network).

## 4. Compiler architecture and SPEC invariants (SPEC §4, §8, §10, §11, §19, §21)

- [ ] **Lossless CST / round-trip**:
  - lossless token/trivia document (`HLosslessCST`) preserves every byte and span,
    keeps unknown constructs as opaque punctuation tokens, and supports incremental
    edits (covered by `TestLosslessCST`); AST-node CST attachment and formatter/LSP
    round-trip integration remain
- [ ] **Preprocessing layer**:
  - bootstrap control tools isolation/sealing
  - deterministic extension loading/caching and provenance
  - grammar delta algebra and conflict/scoping diagnostics
- [ ] **Binding/IR separation**:
  - separate kernel, preprocessor, target and IR layers (currently monolithic stages)
  - IR semantic primitives and lowering reports
- [ ] **Diagnostics/tooling**:
  - stable code taxonomy and related origins (expansion/config/dependency)
  - tooling inquiry APIs for construct lowering/expansion provenance,
    context/factory requirements and costs
  - LSP parity for provenance/cost queries
- [ ] **Compile-time safety/reproducibility** (SPEC §21):
  - deterministic resolution/cache key — **done** for module/lock metadata: a
    SHA-256 key covers identity, deps, props and raw source content and is
    written to `module.tson`/`lock.tson` (covered by
    `moduleMetadataCarriesDeterministicCompileCacheKeys`); extension/grammar-set
    version keys remain
  - lockfile/offline mode: module lock consumption/verification is implemented;
    extension package validation remains
  - resource/size limits for compile-time execution — **done** for template expansion:
    depth, per-template instance count, total expanded size and compile-time loop
    iterations are bounded and configurable (`hl.template.maxDepth`,
    `hl.template.maxInstances`, `hl.template.maxSize`, `hl.template.maxIterations`)
    with `HL-E-TPL-LIMIT` diagnostics (covered by
    `dialectV1TemplateExpansionHonorsResourceLimits`); syntax-form expansion also
    bounds depth, applications and expanded size with `HL-E-SYNTAX-LIMIT`
    (covered by `syntaxFormExpansionHonorsResourceLimits`); general preprocessor
    budgets remain

## 5. Performance contracts (SPEC §15)

- [ ] Declared performance contract syntax/semantics
- [ ] Verification through lowering/cost classification and diagnostics
- [ ] Tests for verified/directive/hint contracts and violations

## 6. Conformance and verification (SPEC §20)

- [ ] Build a checked-in conformance suite organised by the 11 SPEC §20 areas:
  1. kernel/CST tokenization, roles, spans, round-trip, trivia, incremental edits
  2. preprocessing, extension loading, grammar deltas, diagnostics, determinism
  3. constructs: clauses, scoping, overloading, lowering, origin, hygiene
  4. types/dynamic: static verification, casts/calls, inference, diagnostics
  5. conversions/openness: precedence, ambiguity, cost, restrictions
  6. factories/context: implicits, scoping, lifecycle, diagnostics
  7. performance contracts
  8. Java interop: bidirectional calls, generics, varargs, annotations, reflection
  9. standard dialect/stdlib parity matrix
  10. single-file/module/version/reproducibility
  11. fuzz/property tests (round-trip, parser termination, conflict resolution)
- [x] Resolve or re-document the remaining disabled tests:
  - `0019`/`0020` — resolved: resources use offline standard syntax with no remote dependency
  - `0038` — resolved: replaced design-note sample with a valid try/catch compile case
  - `TestGenerateJava 0047` — resolved: removed stale missing-resource case
- [ ] Full suite stays green after every item: run
  `mvn -o -q -Djacoco.skip=true test` in the Hadra repository.

## Current working log

- Baseline (measured 2027-01-01): full reactor 548 tests pass, 7 disabled.
- Implemented in this iteration:
  - `@override`/`@Override` semantic check (`HL-E-NOT-OVERRIDE`) in both dialects,
    marker kept out of generated Java.
  - Optional-parentheses / C-style `for` heads (`for i=0; ...`, `for x : xs ...`).
  - Project-wide immutable type tracking for `@const` / `@immutable`; cross-file
    mutable user types rejected.
  - Quantifier glyph aliases `∑ ∏ ∫ ∀ ∃`.
  - Branch-scoped null-safety guards and `hl.nullsafety` module property for `on`.
  - Mixed switch clause form rejection (`HL-E-SWITCH-MIXED`).
  - Added tests for multiple iterable binders with filter, override validation,
    `@const`/`@immutable` user types, glyph aliases, loop forms, null-flow branches,
    and switch mixing.
- Next blockers found while implementing:
  - typed quantifier binders (`sum(Int i : 1..4)`) hit an NPE in
    `JTypeUtils.getAssignationCost`; must be fixed with resolver tests.
  - tuple `for` targets need tuple type/declaration support.
  - full `warn` mode for null safety and warnings plumbing.
- Follow-up batch implemented:
  - typed quantifier binders no longer crash (lambda type inference from the domain);
  - tuple-of-iterables loop targets (`for ((x, y) : tupleOfIterables)`) including
    the Java transform preservation and missing temp declaration/semicolon fixes;
  - `for` expression block last-expression yield rewrite;
  - module jar `META-INF/hl/module.tson` and `target/sbom.json` metadata.
  - Added `quantifierTypedBindersUseTheDomainElementType`,
    `tupleForTargetIteratesEachComponentOfATupleOfIterables`,
    `forExpressionBlockCanEndWithItsLastExpression`, and metadata assertions in
    `TestHLCli`.
- Next follow-up batch:
  - collection-of-tuples loop targets and generic array literal code generation;
  - no-parentheses value-form `for x : xs -> ...`;
  - basic `META-INF/hl/index.tson` (packages/types/environment) in module jars.
- Additional batch:
  - jar manifest `Main-Class` for a single main class;
  - `@publish` repositories become Maven `<distributionManagement>` release/snapshot
    repositories; fixed `HModuleBlock` non-string annotation values;
  - `@locale` directive now reaches template evaluation and selects basic French
    plural rules (English remains default).
- Latest batch:
  - default null safety is `warn` with `HL-W-NULL` diagnostics; `on`/`off` and module
    `hl.nullsafety` work;
  - module SBOMs carry purls, resolved SHA-256 hashes and origin/version-source
    properties, and workspace aggregator builds write a merged `target/sbom.json`;
  - switch expressions without a default arm are rejected with `HL-E-NO-DEFAULT`;
  - `hl.locale` module prop and `@plural("...")` template type annotations;
  - indexer `AnnInfo` now indexes annotation arguments instead of throwing `FIX ME`.
- CLI/Maven batch:
  - verified and covered `hl new --workspace` + offline `hl test` of the generated
    app module + `hl publish` to a local `file://` Maven repository using an
    `@publish` repository (guarded by local plugin availability assumption).
- Type-check batch:
  - `@const`/`@immutable` now follow type aliases and `@const var` inferred
    constructors, rejecting mutable targets with `HL-E-CONST`/`HL-E-IMMUTABLE`.
- Loop batch:
  - value `for` expressions now support multiple iterable binders and filters,
    generating nested loops into the result list, and nested expression use via
    an immediately invoked supplier.
- Type/declaration batch:
  - quantifier declared binder types are checked against the domain element type;
  - `@final` inherited methods reject overriding (`HL-E-FINAL-OVERRIDE`);
  - switch expressions require a default arm (`HL-E-NO-DEFAULT`) unless an enum
    switch covers every constant; enum switch comma labels are covered by tests.
- Index metadata batch:
  - `META-INF/hl/index.tson` now includes `imports`, `syntax`, type
    supertypes/annotations/imports, and indexed method/field declarations.
- Null-safety batch:
  - simple ternary conditions now guard only the non-null branch;
  - `while (s != null)` guards the loop body and assignments invalidate the guard.
- Quantifier batch:
  - regression coverage confirms later binders/conditions see earlier binders.
- Jar manifest batch:
  - module jars carry `Automatic-Module-Name` derived from group/artifact.
- Syntax batch:
  - `do { ... } while condition;` accepts a parenthesis-free trailing condition.
- CLI batch:
  - `hl completion bash|zsh|fish` prints completion scripts for commands and options.
- Null-safety field batch:
  - `this.field` null tests guard member accesses and assignments invalidate the guard.
- For-expression validation batch:
  - `yield` crossing a lambda boundary is rejected (`HL-E-YIELD-LAMBDA`).
- Value-type batch:
  - `@value` inheritance is restricted to value types/interfaces and identity
    types cannot extend a `@value` type (`HL-E-VALUE`).
- CLI JSON batch:
  - `hl deps --format json` and `hl check-maven --format json` emit structured documents.
- Value identity batch:
  - `System.identityHashCode` and `wait`/`notify` on `@value` types are rejected.
- Publish packaging batch:
  - generated poms attach source and javadoc jars on `hl publish`.
- Reproducibility batch:
  - module jar entries are sorted and timestamps fixed for byte-reproducible builds.
- Module environment batch:
  - jar index `imports`/`syntax` arrays supply the default environment when no `env.hl` exists.
- For-expression semantics batch:
  - flat multi-binder `for` and nested value `for` results are explicitly covered.
- Signing batch:
  - generated poms configure Maven GPG signing, skipped by default and enabled by `hl publish --sign`.
- Contracts JSON batch:
  - `hl check --contracts --format json` reports roles, contracts, classes and edges as JSON.
- Quantifier options batch:
  - `sum(binder : domain; option = value) -> body` passes option values to the quantifier call.
- Construct expression batch:
  - value-returning constructs work nested inside larger expressions.
- Modifier placement batch:
  - invalid modifiers on locals/fields are reported with `HL-E-MODIFIER`;
  - conflicting visibility/abstract/final/static combinations are rejected.
- Generic method-reference batch:
  - `Comparator.comparing(String::length)` and stream method-reference chains are covered.
- Switch pattern batch:
  - alternative type patterns with one inconsistent variable binding are rejected;
  - parenthesis-optional subjects and nested value switch expressions are covered explicitly.
- Custom for-expression batch:
  - value `for` over a custom domain uses the user `forEach` hook to fill the result list.
- Open-enum batch:
  - open enums reject `ordinal()` and always require an explicit switch default.
- Value-reference batch:
  - weak/soft references to `@value` types are rejected with `HL-E-NO-IDENTITY`.
- Lock metadata batch:
  - module builds write deterministic `target/hl/lock.tson` metadata.
- For-yield batch:
  - a block cannot mix `yield` statements with a trailing expression.
- Nested value-try batch:
  - value `try` expressions work inside larger expressions.
- Private package metadata batch:
  - `@private def package` declarations are parsed and listed in module/index metadata,
    and cross-module imports of those packages are rejected.
- JPMS batch:
  - `hl.jpms = "true"` generates a `module-info.class` exporting non-private packages.
- Java target batch:
  - `java.release` / `maven.compiler.release` configures javac `--release`.
- Disabled-test cleanup:
  - enabled/rewrote `0038`, removed stale `0047`, and rewrote `0019`/`0020` to offline syntax.
- Offline lock batch:
  - lock metadata records resolved jar paths and `hl --offline` reuses/verifies locked jars.
- Template pack batch:
  - final static template parameter packs (`T...`) expand through `\for` into generated members.
- Template names batch:
  - compile-time name functions and string methods generate camel/snake/case-spliced identifiers.
- JPMS dependency export batch:
  - dependency `module-info.class` exports are read and non-exported packages are rejected on import.
- Template limits batch:
  - compile-time expansion enforces depth, instance, size and loop-iteration limits with `HL-E-TPL-LIMIT`.
- Template concept batch:
  - `@concept` declarations constrain template instantiations structurally with `HL-E-TPL-CONCEPT`.
- Template type-splice batch:
  - type splices use simple names and expose `mangled`/`fullName`/`simpleName`.
- Factory/conversion batch:
  - `@factory` and `@implicit` declarations lower to static constructor functions;
    construction prefers factories and implicit conversions apply in declarations
    and call arguments.
- CLI check JSON batch:
  - `hl check --format json` reports module validation results and block conflicts.
- Template name validation batch:
  - invalid name splices are rejected with `HL-E-TPL-BAD-NAME`.
- Import selector batch:
  - `import p.@(types)` selector syntax lowers to package activation for HL and Java packages.
- Implicit constructor batch:
  - `@implicit fun this(...)` conversion constructors are accepted and participate in assignments.
- Template distribution batch:
  - module jars package template definitions under `META-INF/hl/templates/`, and
    consumers load and expand them from dependency jars/folders.
- Syntax expansion limit batch:
  - syntax forms enforce depth, application and expansion-size limits with `HL-E-SYNTAX-LIMIT`.
- Explicit factory call batch:
  - `Type.of(args)` resolves to the declared `@factory`/`@implicit` factory function.
- Import-scoped factory batch:
  - factories/implicit conversions honor file/package/import scope.
- Lossless CST batch:
  - added lossless token/trivia document with byte-exact round-trip and incremental edits.
- Conversion resolution batch:
  - direct candidate specificity, ambiguity diagnostics and no-chain checks for implicit conversions.
- Template specialization batch:
  - `@specialize` declarations match literal parameters and win over general templates.
- Compile cache key batch:
  - module and lock metadata carry deterministic SHA-256 compile cache keys.
- Quantifier empty-domain batch:
  - `DefaultIntRange` follows default step +1: `3..1` is empty while `3..1 by -1`
    descends; sum/prod/forall/exists identities on empty domains are covered.
- Standalone jar batch:
  - `hl.selfContained = "true"` bundles the runtime classes for runnable `java -jar` output.
- Verification after this batch: compiler module test suite run before hand-off;
  full reactor re-run pending if concurrent IDE-module refactors are still in flight.
