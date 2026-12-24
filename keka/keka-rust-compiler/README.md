---
title: "Keka Rust Compiler"
---

# Keka Rust Compiler

This module compiles `.keka` sources into Rust modules, producing one `.rs` file per source file. It is intentionally a structural compiler: it validates Vajram references and caller access, and translates Vajram-specific operators, while application method calls and application types remain Rust API contracts.

## Completion And Blocking

Vajram code is non-blocking. A normal output block is a **now** Vajram and becomes a synchronous `pub fn` unless an asynchronous dependency requires an async entry point. An output block marked `~` is a **soon** Vajram and becomes `pub async fn`; one marked `~~` is a **later** Vajram and also becomes `pub async fn`.

Completion markers do not restrict invocation: every Vajram may invoke now, soon, or later Vajrams. The compiler infers an async Rust entry point for a caller that invokes an async dependency, even when its own output block is unmarked.

## Deferred Facet Graph

Dependency invocation is eager but dependency consumption is deferred. When a dependency facet is declared, generated code starts its invocation without awaiting it. A field, resolver, or output block awaits that facet only when its expression consumes the facet value.

The compiler must lower computed facets as a dependency graph, not as a linear sequence of blocking statements. Every facet task captures and awaits only the source facets it uses. This lets independent work progress concurrently: if `c1` consumes `d1` and `c2` consumes `d2`, both `d1` and `d2` start immediately, and either `c1` or `c2` may complete first. Source declaration order must not cause `c2` to wait for `d1` merely because `c1` appears first.

Independent computed facets are lowered into unspawned `async { ... }` blocks, one per facet, grouped by dependency level (a topological sort over facet-to-facet references). Each level's facets are resolved together with `futures::join!`/`futures::try_join!` before the next level's blocks run. This keeps facets that don't depend on each other from blocking on one another purely due to declaration order, without ever detaching a task from the current stack frame — the current thread is never blocked, but nothing is spawned either, so borrowed (`&'a T`) facet values can flow into the joined futures. WASM and native targets share this same `join!`-based lowering.

## Ownership And Resolver Lifetimes

Each Vajram call is given a caller-supplied bump arena (`&'a keka_rt::Arena`, backed by the `bumpalo` crate) instead of reference counting:

- Input fields and injection fields are `&'a T`, borrowed from the caller's arena.
- A Vajram returns `&'a T` or `Result<&'a T, VajramError>` for an errable output — the returned value lives in the caller's arena and outlives the call.
- Passing an existing Vajram value to a dependency passes the borrow through unchanged; no cloning or reference-count bump occurs.
- A resolver expression which computes a new value is allocated with `arena.alloc(...)` inside the dependency call, unless the facet is marked `` `local ``.
- A facet annotated `` `local `` is a plain owned Rust value (no arena allocation, no `&'a` wrapper): it is scoped to that Vajram's execution and freed by ordinary Rust `drop` at the end of the call. Passing a `` `local `` value into a nested Vajram call allocates a throwaway scratch `Arena::new()` for that nested call so the callee still receives an `&'a T`.

Because nothing survives a Vajram's own execution except what's written into the arena the caller passed in, memory allocated within a Vajram (other than its output) is reclaimed once that arena — or the throwaway scratch arena backing a `` `local `` value — goes out of scope. Dependency-injection singletons (`AppContext`, `Injector`, `Provider`) are the one deliberate exception: they are still `Rc`-based internally and threaded by plain reference (`&AppContext<I>`), since they are process-lifetime, not call-lifetime, state.

## Kinds, Borrows, Methods And Explicit Ends

The compiler checks the type-system and memory-model rules of the language spec (`KindValidator`, `MethodValidator`, `OwnershipValidator`):

- Every model declares `` `val `` (a value model) or `` `obj `` (an object model, which has identity); an object model may also be `` `explicitEnd(Must) ``. A value model cannot hold an object. An `` `outsideProcess `` vajram cannot take or return an object.
- A model's body declares its methods (`vj`), its ending vajrams (`end`, `*end`, only on an object model) and at most one default end (`end { ... }`). `MethodDesugarer` turns each method `op` of model `M` into an ordinary vajram `M.op` (`m__op` in Rust) whose first input is `this` - an immutable borrow, a mutable borrow for a method declared `vj *op`, or `` `own `` for an ending vajram - and rewrites `x.op(a = 1)` on a value of a model to `M.op(this = x; a = 1)`. So methods go through every other check and through code generation as plain vajrams. A facet that is a single method call is a dependency; output logic that is one delegates. On a value of a model, `.f(...)` is always a method.
- `*T` declares a mutable value; on an input it is a mutable borrow. A caller lends one with `x = *name`, or `x.*op(...)` for a method declared `vj *op`, only to an input declared `*T`, and only of a value declared `*T`. Nothing else may use that value concurrently with the call, in the facet graph.
- `` `own `` (only on object types) makes an input or local take a value over. Every `` `explicitEnd(Must) `` value a vajram owns must be ended (by an ending vajram) or moved (to an `` `own `` input, into a model, or returned) exactly once, after every other use of it, and the same way on every branch of an `if`. A value ended explicitly must be owned by the vajram that ends it.
- `impl Parent` is checked (same kind and `` `explicitEnd ``, repeated fields, methods without a body provided, the parent's `impl:` permission), but an implementation is not yet a subtype in expressions, and calling a method without a body (which needs dispatch) is a compile error.
- The default end is checked and emitted, but the runtime does not call it yet.

Objects are emitted without `Clone` and compared with `std::ptr::eq`. The Rust backend does not yet lower mutable borrows to `&mut` or ownership moves to by-value passing: every facet is still an arena borrow `&'a T`, so these rules are enforced by the Keka compiler, not by `rustc`.

## Operators

Operators are checked where Keka knows both operand types (`OperatorValidator`, using `ExprTypes`): the same type on both sides, no errable operand, operands the operator is defined for, and integer `+`/`sub`/`mul` only in an errable vajram. Operands whose types Keka cannot tell (results of native method calls) are transliterated and left to `rustc`.

- Typed operands are read through `keka_rt::v::<T, _>`, so values and references mix. Strings compare through `.as_str()`.
- Integer `+`, `sub` and `mul` lower to `keka_rt::add`/`sub`/`mul`; on overflow they `break '__item Err(...)`, failing just that element. A field computed this way holds a `Result` per input. They are not yet supported inside a dependency's resolver.
- Integer `div` and `rem` lower to `keka_rt::div`/`rem`, which return `Result` (errable `T?`), unless the divisor is a non-zero literal.
- Every binary operator is parenthesized in the output, so the Keka tree's grouping survives Rust's precedence.

## Tagged Unions And Conditionals

A `` `union `` model compiles to a Rust `enum` (`UnionValidator`, `ConditionalValidator`):

- The enum has one variant per concrete variant, with unions listed inside flattened, and each variant holds that model's value: `Payment::Card(Card)`. A model declared inside a union (`Payment.Cash`) is emitted first as a struct named `Payment_Cash`.
- `impl From<Variant> for Union`, and `impl From<Smaller> for Union` for every union whose variants are all variants of this one. A value used where a union is expected (a field, a local, a model field, a dependency input, the output) is converted with `Union::from(...)`; a read value is cloned first.
- A value union derives `Clone` and the equality traits all its variants support; an object union derives only `Debug`. A variant compared with its union is converted, and both sides compared as `&Union`.
- `if (subject isa a: A) {...} _: B) {...} rest) {...}` becomes `match &(subject) { ... }`: an arm binds a borrow of the variant's value (`_` binds nothing), and an arm naming a union listed inside matches each of its variants and rebuilds that union's value (by cloning) to bind it. A catch-all (`rest)` or `_)`) becomes the last `match` arm, binding the subject as `&Union`. Without `else` the `match` is exhaustive, as Keka has checked.
- `if (subject op x) {...} y) {...} else {...}` (a comparison, or `not isa`) becomes `{ let __ifN = subject; if __ifN op x {...} else if __ifN op y {...} else {...} }`, so the subject is evaluated once and only the chosen block runs. Each comparison is lowered like the operator itself; `not isa` uses `!matches!(...)`.
- `if (condition) {...} else {...}` becomes a Rust `if`, reading the condition through `keka_rt::v::<bool, _>`. `x isa A` as an expression becomes `matches!(&(x), U::A(_))`.
- An `err new E(...);` statement in a block fails the element (`break '__item Err(...)`), so a field holding such an `if` keeps a `Result` per input.
- An error model (`err NotFound(...)`, `` `union err ``) is emitted like a value model, plus `impl ErrModel`. `err new NotFound(...);` wraps the value in a `VajramError`, which holds the error model behind an `Rc<dyn ErrValue>`, or nothing for `nil`. Two errors are equal when they are the same model with equal fields. Integer overflow and division by zero raise the prelude's `Overflow` and `DivideByZero`; IO failures raise `Unknown { message }`.
- A binding is renamed to a name unique in the compilation (`c__3`), so that later passes can type it without tracking scopes.
- `if (r? isa err { n: NotFound) {...} e) {...} } s: T) {...} nil) {...}` becomes `match &(r) { ... }`: `Ok(s)` for the value arm, `Err(__e) if __e.is_nil()` for `nil`, then each error arm in order, guarded by `__e.downcast_ref::<NotFound>()` (an arm naming an error union matches any of its variants and rebuilds the union to bind it). An error catch-all binds the `&VajramError`, and `err e;` fails with a clone of it. Without `else`, the last arm is a nonlocal error that no arm names: it panics for now. The subject is a facet's name; a value arm names the value's type (match a union's variants in a nested `isa`).
- An error union converts into a `VajramError` holding the variant it holds. The language's error models are structs in the prelude's `lang_errors` module, which every generated module imports.
- `eq` is the model's derived `PartialEq` (field by field for a value, identity for an object). `same` calls the prelude's `Same` trait, which every model implements: field by field for a value, `std::ptr::eq` for an object, and bitwise for floats (`f64::to_bits`).

## Caller Permissions And Effects

- `permit private | package | module | public`, or a list of vajram names in parentheses (`permit (checkout, refund)`). Without a clause a vajram is `module`: callable from the whole compilation unit. `private` means its own file, `package` its own package. Checked for every dependency and delegate call. `impl:` (who may implement) is rejected on a vajram.
- `*vj` declares an external effect; `vj *op` (mutating a method's value) is independent of it. An effect is inferred from a mutable input, a consumed `` `own `` input, or a dependency with an effect outside the caller (a callee that only mutates what the caller lends it does not count). A `public` vajram whose effect comes from a dependency must write `*vj` (`EffectValidator`).
- `` `idempotent `` is allowed only on a vajram with an effect, never with a mutable input, and not when it depends on a non-idempotent effect. `` `pure `` vajrams have no effect, call only pure vajrams (of the system vajrams, `concatStrings`), and inject only value models.
- The Rust backend has no dedup, caching or retries yet, so effect levels are checked but do not change the generated code.

## Calling Vajrams From Logic Blocks

A bare `f(...)` in a field, resolver or output block always calls a vajram; code in Rust is reachable only as a method (`x.f(...)`). `InlineCallValidator` checks that the callee is `now`, has no effect, permits the caller, is not part of a cycle of such calls, and is called the way it binds its inputs: by name (`f(a = 1; b = x)`, for inputs declared with `;`) or by position (`f(1, x)`, for inputs declared with `,`; a single positional input is written `x: T,`). The output logic follows a vajram's facets, in a block of its own (`{ ... }`, `~{ ... }`, `~~{ ... }`) whose last expression is the output, or as a single expression written directly. Everything directly in the body is a facet, except the final output expression: an expression or `err` statement followed by `;` is an unnamed facet (a `void` field the output reads, so its failure fails the output), and declarations inside the output block are locals. Output logic that is a single vajram call, `f(a = 1)` or `{ f(a = 1) }`, delegates to that vajram instead (`(f(a = 1))` keeps it an inline call).

- A source vajram is called synchronously with a batch of one: `<module>::call(vec![Inputs { ... }], _arena, _context)`. Its result is cloned out of the arena; an errable callee gives a `Result` (`T?`).
- `max`, `min` and `round` (imported from `lang.math`) lower to native `max`/`min` and `f64::round`. `round` returns an `int64`.
- Dependency invocations and delegations bind by name, and are checked against the callee's inputs. A vajram that binds by position cannot be a dependency yet.

## Other Translation Rules

- Error domains (`T?<NotFound>`, `<>`, `<err>`, `<_>`) are checked at compile time and leave the generated Rust unchanged (`DomainValidator`). Each vajram's body errors are inferred to a fixed point across callees: its `err` statements, integer overflow and division by a value that may be zero, unhandled inline calls, plain dependencies and the vajram it delegates to. A soon or later vajram's domain also holds its delegation errors. A written domain, a bare `T?` on a public now vajram (`<>`), and the default `<>` of inputs and model fields must hold the errors that reach them; a public soon or later vajram must write its domain. The language's error models (`Overflow`, `DeadlineExceeded`, ...) are visible everywhere.
- `T?` maps to `Result<T, VajramError>` internally and `Result<&'a T, VajramError>` at a Vajram boundary.
- `string`, `int`, and `void` map to `String`, `i64`, and `()`.
- `new Foo(args)` maps to `Foo::new(args)`.
- `nil` maps to the bundled `keka_rt::nil()` helper.
- `?` errable method syntax is served by the bundled `Errable` trait.
- Method chains and lambda bodies are structurally transliterated; unsupported Java-library idioms are intentionally left for Rust type checking to diagnose.

The compiler copies `keka_rt` into the generated crate. Every generated crate needs the `bumpalo` crate, since `keka_rt::Arena` is a `bumpalo::Bump` alias used by every Vajram call regardless of sync/async. Native crates with async Vajrams need Tokio with the `rt` feature. WASM crates with async Vajrams need `futures`, `wasm-bindgen`, and `wasm-bindgen-futures`; Tokio is not used by the WASM prelude.

## Annotation Processors

Compiler extensions implement `VajramAnnotationProcessor` and register through Java's `ServiceLoader`. A processor declares the `permit` annotations it supports and whether it runs once for each matching Vajram (`ISOLATED`) or once for every matching Vajram (`AGGREGATING`). Processors receive matching and complete-compilation AST views, diagnostics, symbol resolution, and a confined output writer.

The bundled aggregating `outsideProcess` processor is selected by:

```vajram
vj hello(): string permit `outsideProcess public {
  "Hello"
}
```

It writes `main.rs`, which accepts a Vajram name as its first argument, dispatches to a matching public annotated Vajram, and prints the output. External-process dispatch accepts `string` and `int` inputs as named flags after the Vajram name, such as `hello --name Alice --count 3`. It blocks at the process boundary with a current-thread runtime while awaiting a soon or later Vajram; Vajram execution itself remains non-blocking.

## System Vajrams

`readFileAsString(path = filePath)` is a built-in soon Vajram for the native target. It is available without a source definition, reads the supplied path asynchronously with Tokio, decodes UTF-8, and returns a `string`. File I/O failures terminate the non-errable invocation with an error. Generated Cargo crates using it require Tokio's `fs` feature. WASM compilation rejects it with a source-positioned diagnostic until the browser File Picker SDK capability is bundled; it never lowers to Tokio filesystem I/O on WASM.

`concatStrings(strings = values, separator = separator)` is a built-in now Vajram imported from `lang.Strings`. It joins an ordered array of strings into one `string`, inserting `separator` between adjacent values.

`callHttp(url = requestUrl)` is a built-in soon Vajram imported from `lang.net`, supported on both targets. On the native target it issues a non-blocking HTTP GET using `reqwest`; generated Cargo crates need the `reqwest` crate (default features, which pull in Tokio). On the wasm target it lowers to the bundled `keka_rt::fetch_text` helper, which drives the browser's `fetch` API through `wasm-bindgen`/`web-sys` instead of Tokio; generated wasm crates need the `web-sys` crate with the `Request`, `RequestInit`, `RequestMode`, `Response`, and `Window` features enabled. Either way it returns the response body decoded as a `string`, and request or decoding failures terminate the non-errable invocation with an error.

## Vajram Injection
1. For every vajram which has injections defined, a struct called <Vajram>_Injections is generated where each injectable value has one corresponding field in the struct - the field type is `Provider<T>` where T is the type of the injection facet.
2. All rust functions compiled from vajrams accept a Context object. This Context object has an "Injector" instance which can retrieved by calling `injector()` method on the Context object.
3. The first time that a vajram is invoked, a single instance of the <Vajram>_Injections struct is created - the new function of the struct accepts the context.
4. The constructor of the struct invokes the `getProvider(injectionKey, context)` method passing an injection key as parameter.
5. The injection key is of the struct type `InjectionKey` which is a system type. It contains a type and a list of selector annotations. The `getProvider` method returns a `Provider` that returns the value of the instance. The `<Vajram>_Injections` instance is a singleton and stores this provider for the lifetime of the application and is used by the vajram for every invocation
6. The Injector exposes a `getProvider(injectionKey, context)` method which returns a re-usable threadsafe `Provider<T>` instance on which vajrams call `get()` to get the injected instance. The Injector works in this way:
   1. It has mappings from injector keys to a provider which invokes the `provider vajram corresponding to that injector key declared by the developer. This map is populated by code generated by the compiler which has discovered all providers at compile time.
   2. When the `getProvider` method is called, the injector creates a new `Provider` that decorates the developer written provider - it creates a new instance of the appropriate scope from the Context and looks up a map if an instance already exists for that scope instance. If it does, it returns that, else it calls the developer written provider
7. The vajram accesses the injection values by calling get() on the providers in the `_Injections` struct
