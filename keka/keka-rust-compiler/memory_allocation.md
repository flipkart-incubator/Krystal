# How generated Rust allocates memory for models

This describes what `keka-rust-compiler` emits today. It is narrower than the memory model in
[`KEKA_LANGUAGE_SPEC.AI.md`](../KEKA_LANGUAGE_SPEC.AI.md); the differences are listed at the end.

## Models are plain Rust structs

Each `model` becomes a `struct` whose fields own their data:

| Keka field type        | Rust field type                        | Where its data lives                         |
|------------------------|----------------------------------------|----------------------------------------------|
| `int64`, `bool`, ...   | `i64`, `bool`, ...                     | Inline in the struct                         |
| `string`               | `String`                               | A heap buffer from the global allocator      |
| `List<T>`, `Set<T>`, `Map<K, V>` | `Vec<T>`, `HashSet<T>`, `HashMap<K, V>` | A heap buffer from the global allocator |
| Another model `M`      | `M`                                    | **Embedded by value** in the parent struct   |
| A union `U`            | `U` (an `enum`)                        | Embedded by value: the tag and room for the largest variant |
| `T?`                   | `Result<T, VajramError>`               | Inline (an omitted `T?` field is `nil`, an `Err`) |

```rust
pub struct Account {
    pub id: String,
    pub balance: Money,                          // embedded, not a pointer
    pub nickname: Result<String, VajramError>,
    pub history: Vec<Money>,
}
```

Derived traits follow the model's kind: a value model derives `Clone` and the equality traits it can
(an entity compares by its `` `idField `` fields only), and an object model (`` `obj ``) derives only
`Debug`, since it is never copied and is compared by identity (`std::ptr::eq`).

## One bump arena per top-level call

* The process entry point (`main.rs`, generated for `` `outsideProcess `` vajrams) creates one arena per
  call: `let _arena = crate::keka_rt::Arena::new();`. `Arena` is `bumpalo::Bump`.
* Every generated `call` receives that arena as `_arena: &'a Arena` and passes the same arena to its
  dependencies. A dependency allocates its output in the arena it was given, so the output already lives
  where the caller needs it: this is the spec's *destination passing*, with the whole call tree sharing
  one destination.
* Inputs arrive as references (`&'i T`), and outputs are returned as references into the arena
  (`Vec<&'a T>`, or `Vec<Result<&'a T, VajramError>>` for an errable vajram), one per element of the batch.
* When the arena is dropped at the end of the top-level call, all of its memory is released at once.

## Creating a model: `new Model(...)`

`new Model(field = value; ...)` becomes a Rust struct literal. Where it ends up depends on where it is
written:

| Written in                      | Generated code                                   | Allocation                                  |
|---------------------------------|--------------------------------------------------|---------------------------------------------|
| A facet (field)                 | `&*_arena.alloc(Model { ... })`, once per element | One arena allocation for the struct         |
| The output block                | `_arena.alloc(Model { ... })`                    | One arena allocation, returned to the caller |
| A `` `local `` facet            | `Model { ... }`, an owned value                  | On the stack of `call`; dropped normally when `call` returns |
| Nested inside another `new`     | `Money { ... }` inside `Account { ... }`         | None of its own: embedded in the parent     |

For example, `describeAccount` in `keka-samples` generates:

```rust
__v.push(&*_arena.alloc(Account {
    id: (*_inputs.id).clone(),          // copied from the borrowed input
    owner: "ram".to_string(),           // a new heap String
    balance: Money { amountMinor: 150, currency: "INR".to_string() },  // embedded
    nickname: crate::keka_rt::nil(),    // omitted `string?` field
    tier: 1,                            // constant default
    history: vec![],
}));
```

`alloc` returns `&mut T`; facets reborrow it as `&T` (`&*`) so that the per-element entries can be
shared with every logic that reads the facet.

### Field values are copied in

A model owns its fields, so every value put into one is copied into it:

* An input or a facet (held as `&T`): `(*x).clone()`.
* A field read through a value (`tx.id`): `(tx.id).clone()`.
* A `` `local `` facet (an owned value): `x.clone()`.
* A literal or constant default: constructed in place (`"INR".to_string()`, `150`).

For a `string` or a collection this is a deep copy into a new heap buffer.

### Results of calls from logic blocks

A vajram called from a logic block returns a reference into the arena; the caller clones the value out
(`(*result).clone()`, or `.map(|v| (*v).clone())` for an errable callee) and then uses it like any
other value.

## `` `local `` facets and scratch arenas

A facet annotated `` `local `` never enters the call's arena: it is an owned Rust value, freed by
ordinary `Drop` when `call` returns. When a `` `local `` facet comes from a dependency, the dependency
still needs an arena for its output, so the vajram creates one scratch arena for all of its `` `local ``
dependencies (`let __locals = Arena::new();`), which is dropped, with everything in it, when `call`
returns.

## Known issues

* **Heap buffers inside arena-allocated models are never freed.** `bumpalo` does not run destructors
  for values allocated in it. Dropping the arena releases the arena's own chunks, including the structs
  themselves, but not the heap buffers those structs own: the contents of `String`, `Vec`, `HashSet`
  and `HashMap` fields are leaked. For a process that runs one top-level call and exits (the CLI) this
  does not matter; for a long-running server it would. Possible fixes: allocate those buffers in the
  arena too (`bumpalo::collections::String`/`Vec`), or keep a drop list in the arena.
* **Creating a model copies the data it embeds.** The spec says a value is never copied implicitly; the
  generated code deep-copies strings and collections into every model that holds them.
* **Objects cannot be embedded from inputs or facets.** An object model has no `Clone`, so putting an
  object received as an input or held in a facet into another model's field does not compile in Rust.
  Moving it would require the ownership lowering below.
* **`*T` and `` `own `` are not lowered.** Mutable borrows and ownership transfers are checked by the
  Keka compiler, but every facet is still a shared `&'a T` in the arena.

## Compared with the spec's memory model

| Spec                                                   | Generated code today                                        |
|--------------------------------------------------------|-------------------------------------------------------------|
| Data is owned by scopes (vajram invocations)           | One arena for the whole top-level call; `` `local `` values are per call |
| Destination passing: escaping data is allocated where it escapes to | Yes for outputs (the caller's arena), trivially, since the arena is shared |
| Freeing at the latest when the owning scope ends, earlier when possible | Everything in the arena is freed when the top-level call ends; nothing earlier |
| Holders, youngest common scope, cycle collection       | Not implemented                                             |
| No implicit copies                                     | Model creation copies the values it embeds                  |
