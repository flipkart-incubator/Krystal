<!--TODO Keka->Rust compiler memory allocation readme -->
<!--TODO Are Arena needed in generated Rust code? -->
<!--TODO User-declared operator vajrams (`operator(add), `operator(eq) with `operator(hash), ...): not implemented in the compiler yet; until then `eq is always the derived equality -->
<!--TODO Errors, follow-ups: `err` as the any-error type (`cause: err`); raise delegation errors at runtime (deadlines, Unavailable, ...); value arms naming a union's variants in `if (x? isa ...)`; a nonlocal error no arm names panics instead of failing the element; flow checks into inputs and model fields only trace values passed by name -->
<!--TODO Revisit `skipIf on dependencies and delegated outputs: its syntax and semantics under the new vj syntax -->
<!--TODO Provider resolver blocks (`provider { ... }`) still use `yield` to provide several values; decide their form now that `yield` is gone -->
<!--TODO Annotation parameters and arguments still use `,`; decide whether they follow the `;` (named) / `,` (positional) rule -->
<!--TODO Explicit end, follow-ups: the runtime does not run default ends yet (on failure paths, and at end of life for May values); a model's `permit` usage is parsed but not enforced; an implementation is not a subtype in expressions, and calling a method without a body needs dispatch; using a value after it was moved within output logic is not caught; a method cannot read an errable field as `x?` -->
<!--TODO Methods borrow the whole of `this`; allow borrowing only part of it (`this.x`, `this.y.z`), so that calls borrowing disjoint parts (one of them mutably) can run concurrently -->
<!--TODO Static methods: vajrams declared in a model's body that are not called on a value (no `this`), e.g. parsers, makers and constants called as `Account.parse(text = s)`. Today every vajram in a model's body has an implicit `this` -->
<!--TODO Collection methods: `List` system methods taking function values (proposed: map, filter, fold, forEach, any, all; in list order, one at a time, so `*vj` is accepted; pure apart from the function). Parked until language fundamentals are done; until then the spec examples using them are illustrative -->
